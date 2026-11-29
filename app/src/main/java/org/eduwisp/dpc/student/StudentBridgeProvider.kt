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
import org.eduwisp.dpc.store.PrefsAgentStore
import org.eduwisp.dpc.sync.AppRequestWorker
import org.eduwisp.dpc.sync.Sync
import org.eduwisp.dpc.ui.AppRequests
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
 * dello studente maggiorenne, già confermata con il blocco schermo dall'app) e [SYNC].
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
