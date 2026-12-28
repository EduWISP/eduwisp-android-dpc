// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.dpc.student

import android.app.admin.DevicePolicyManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import org.eduwisp.dpc.EduWispAdminReceiver
import org.eduwisp.dpc.protocol.FamilyAccessChoice
import org.eduwisp.dpc.protocol.ProtocolClient
import org.eduwisp.dpc.protocol.ReportMessage
import org.eduwisp.dpc.protocol.Result as ProtocolResult
import org.eduwisp.dpc.sos.Ascolto
import org.eduwisp.dpc.sos.Beacon
import org.eduwisp.dpc.store.PrefsAgentStore
import org.eduwisp.dpc.sync.AppRequestWorker
import org.eduwisp.dpc.sync.Sync
import org.eduwisp.dpc.ui.AppRequests
import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime

/**
 * Canale locale per l'app dello studente (ADR-0023), con [ContentResolver.call].
 *
 * Lo può usare solo un'app firmata con la stessa chiave del DPC: il permesso
 * [PERMISSION] è di livello `signature` e [call] lo controlla a ogni chiamata, perché
 * Android non applica da solo i permessi del provider a `call`.
 *
 * Metodi: [VIEW] (vista in JSON), [REQUEST] (chiedi un'app sospesa), [FAMILY_CHOICE] (scelta
 * dello studente maggiorenne, già confermata con il blocco schermo dall'app), [SYNC],
 * [REPORT_TEACHERS] e [REPORT] (segnalazioni, ADR-0043).
 */
class StudentBridgeProvider : ContentProvider() {
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    override fun onCreate(): Boolean {
        val context = context ?: return false
        // Avvisa l'app dello studente quando cambiano policy, stato o richieste.
        val notify = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            context.contentResolver.notifyChange(URI, null)
        }
        PrefsAgentStore(context).prefs.registerOnSharedPreferenceChangeListener(notify)
        AppRequests(context).prefs.registerOnSharedPreferenceChangeListener(notify)
        listener = notify
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context = context ?: return null
        if (context.checkCallingPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("Serve il permesso $PERMISSION")
        }
        return when (method) {
            VIEW -> Bundle().apply { putString(KEY_JSON, view(context).toString()) }
            REQUEST -> result(request(context, extras?.getString(KEY_ID), extras?.getString(KEY_NOTE)))
            FAMILY_CHOICE -> result(familyChoice(context, extras))
            REPORT_TEACHERS -> reportTeachers(context)
            REPORT -> report(context, extras)
            SOS -> sos(context)
            SOS_CANCEL -> sosCancel(context, extras?.getString(KEY_ID))
            SYNC -> {
                Sync.runNow(context)
                result(true)
            }
            else -> throw IllegalArgumentException("Metodo sconosciuto: $method")
        }
    }

    private fun view(context: Context): JSONObject {
        val store = PrefsAgentStore(context)
        val state = when {
            store.retired -> "retired"
            store.serverUrl == null -> "not_configured"
            store.deviceId == null -> "waiting"
            else -> "ok"
        }
        val requests = AppRequests(context)
        val local = requests.prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
        return studentView(
            StudentViewInput(
                state = state,
                lastSyncMillis = store.lastSyncMillis.takeIf { it > 0 },
                policyJson = store.lastPolicyJson,
                suspended = suspendedApps(context),
                installed = installedApps(context, policyAppIds(store.lastPolicyJson)),
                localStatuses = local,
                familyRequested = store.familyAccessRequested,
                familyGranted = store.familyAccessGranted,
                familyPending = store.pendingFamilyChoice != null,
                nowMillis = System.currentTimeMillis(),
            ),
        )
    }

    /** Parte solo per un'app davvero sospesa che lo studente può chiedere (ADR-0021). */
    private fun request(context: Context, id: String?, note: String?): Boolean {
        if (id.isNullOrBlank()) return false
        val view = view(context)
        val suspended = view.getJSONObject("apps").getJSONArray("suspended")
        val row = (0 until suspended.length()).map { suspended.getJSONObject(it) }
            .firstOrNull { it.getString("id") == id } ?: return false
        if (!row.getBoolean("can_ask")) return false
        AppRequests(context).setStatus(id, AppRequests.SENDING)
        AppRequestWorker.enqueue(context, id, row.getString("name"), note?.take(300))
        return true
    }

    /** ADR-0018: l'app dello studente ha già chiesto la conferma con il blocco schermo. */
    private fun familyChoice(context: Context, extras: Bundle?): Boolean {
        val store = PrefsAgentStore(context)
        if (!store.familyAccessRequested || extras == null || !extras.containsKey(KEY_GRANTED)) return false
        store.pendingFamilyChoice =
            FamilyAccessChoice(extras.getBoolean(KEY_GRANTED), OffsetDateTime.now().withNano(0).toString())
        Sync.runNow(context)
        return true
    }

    /**
     * ADR-0043: elenco dei docenti della classe. Il provider risponde su un thread binder,
     * quindi la richiesta di rete qui è ammessa; il testo non passa mai dal disco.
     */
    private fun reportTeachers(context: Context): Bundle {
        val (server, token) = credentials(context) ?: return error(ERR_NOT_READY)
        return when (val r = ProtocolClient(server).reportTeachers(token)) {
            is ProtocolResult.Ok -> Bundle().apply {
                putBoolean(KEY_OK, true)
                putString(
                    KEY_JSON,
                    JSONArray(r.value.map { (id, name) -> JSONObject().put("id", id).put("name", name) }).toString(),
                )
            }
            is ProtocolResult.Rejected -> error(r.error.code)
            is ProtocolResult.Unreachable -> error(ERR_OFFLINE)
        }
    }

    /** ADR-0043: invia subito la segnalazione; senza rete non la conserva e lo dice all'app. */
    private fun report(context: Context, extras: Bundle?): Bundle {
        val (server, token) = credentials(context) ?: return error(ERR_NOT_READY)
        val message = try {
            ReportMessage(
                kind = extras?.getString(KEY_KIND) ?: "",
                text = extras?.getString(KEY_TEXT),
                place = extras?.getString(KEY_PLACE)?.takeIf { it.isNotEmpty() },
                since = extras?.getString(KEY_SINCE),
                teacher = extras?.getInt(KEY_TEACHER, 0)?.takeIf { it > 0 },
                about = extras?.getString(KEY_ABOUT) ?: "me",
            )
        } catch (e: IllegalArgumentException) {
            return error(ERR_INVALID)
        }
        return when (val r = ProtocolClient(server).report(token, message)) {
            is ProtocolResult.Ok -> result(true)
            is ProtocolResult.Rejected -> error(r.error.code)
            is ProtocolResult.Unreachable -> error(ERR_OFFLINE)
        }
    }

    /** ADR-0045: ascolta i beacon per pochi secondi e manda subito l'SOS; niente si salva. */
    private fun sos(context: Context): Bundle {
        val (server, token) = credentials(context) ?: return error(ERR_NOT_READY)
        val letture = Ascolto.ascolta(context)
        return when (val r = ProtocolClient(server).sos(token, Beacon.messaggio(letture))) {
            is ProtocolResult.Ok -> Bundle().apply {
                putBoolean(KEY_OK, true)
                putString(KEY_ID, r.value.first)
                putString(KEY_ZONE, r.value.second)
                putInt(KEY_UNDO, r.value.third)
            }
            is ProtocolResult.Rejected -> error(r.error.code)
            is ProtocolResult.Unreachable -> error(ERR_OFFLINE)
        }
    }

    private fun sosCancel(context: Context, id: String?): Bundle {
        val (server, token) = credentials(context) ?: return error(ERR_NOT_READY)
        if (id.isNullOrBlank() || !Regex("[0-9a-f-]{36}").matches(id)) return error(ERR_INVALID)
        return when (val r = ProtocolClient(server).sosCancel(token, id)) {
            is ProtocolResult.Ok -> result(true)
            is ProtocolResult.Rejected -> error(r.error.code)
            is ProtocolResult.Unreachable -> error(ERR_OFFLINE)
        }
    }

    private fun credentials(context: Context): Pair<String, String>? {
        val store = PrefsAgentStore(context)
        if (store.retired) return null
        val server = store.serverUrl ?: return null
        val token = store.deviceToken ?: return null
        return server to token
    }

    private fun error(code: String) = Bundle().apply {
        putBoolean(KEY_OK, false)
        putString(KEY_ERROR, code)
    }

    private fun result(ok: Boolean) = Bundle().apply { putBoolean(KEY_OK, ok) }

    // Il canale non espone tabelle: solo call().
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0

    companion object {
        const val AUTHORITY = "org.eduwisp.dpc.studente"
        val URI: Uri = Uri.parse("content://$AUTHORITY")
        const val PERMISSION = "org.eduwisp.permission.STUDENT_BRIDGE"
        const val VIEW = "view"
        const val REQUEST = "request"
        const val FAMILY_CHOICE = "family_choice"
        const val SYNC = "sync"
        const val REPORT_TEACHERS = "report_teachers"
        const val REPORT = "report"
        const val SOS = "sos"
        const val SOS_CANCEL = "sos_cancel"
        const val KEY_ZONE = "zone"
        const val KEY_UNDO = "undo_seconds"
        const val KEY_KIND = "kind"
        const val KEY_TEXT = "text"
        const val KEY_PLACE = "place"
        const val KEY_SINCE = "since"
        const val KEY_TEACHER = "teacher"
        const val KEY_ABOUT = "about"
        const val KEY_ERROR = "error"
        const val ERR_NOT_READY = "not_ready"
        const val ERR_OFFLINE = "offline"
        const val ERR_INVALID = "invalid"
        const val KEY_JSON = "json"
        const val KEY_ID = "id"
        const val KEY_NOTE = "note"
        const val KEY_GRANTED = "granted"
        const val KEY_OK = "ok"
    }
}

/** App con icona sospese dalla scuola: identificativo → nome. */
fun suspendedApps(context: Context): Map<String, String> {
    val dpm = context.getSystemService(DevicePolicyManager::class.java)
    if (!dpm.isDeviceOwnerApp(context.packageName)) return emptyMap()
    val admin = EduWispAdminReceiver.component(context)
    val pm = context.packageManager
    return pm.queryIntentActivities(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
        PackageManager.MATCH_ALL,
    ).map { it.activityInfo.applicationInfo }
        .distinctBy { it.packageName }
        .filter {
            try {
                dpm.isPackageSuspended(admin, it.packageName)
            } catch (e: PackageManager.NameNotFoundException) {
                false
            }
        }
        .associate { it.packageName to pm.getApplicationLabel(it).toString() }
}

/** Nome delle app installate tra [ids]. */
private fun installedApps(context: Context, ids: Set<String>): Map<String, String> {
    val pm = context.packageManager
    return ids.mapNotNull { id ->
        try {
            id to pm.getApplicationLabel(pm.getApplicationInfo(id, 0)).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }.toMap()
}

private fun policyAppIds(policyJson: String?): Set<String> = try {
    val allowed = policyJson?.let { JSONObject(it).optJSONObject("apps")?.optJSONArray("allowed") }
    if (allowed == null) emptySet() else (0 until allowed.length()).mapNotNull { allowed.optJSONObject(it)?.optString("id") }.toSet()
} catch (e: org.json.JSONException) {
    emptySet()
}
