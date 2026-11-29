// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.dpc.student

import org.eduwisp.dpc.ui.AppRequests
import org.eduwisp.dpc.ui.BlockedAppRow
import org.eduwisp.dpc.ui.requestStatus
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * Vista per l'app dello studente (ADR-0023), letta con il canale locale [StudentBridgeProvider].
 *
 * Contiene solo ciò che il tablet ha già: la policy ricevuta, le app sospese e lo stato locale
 * delle richieste. Delle richieste arrivano stato, date, motivazione del docente e se la
 * famiglia è favorevole: mai il testo dei pareri (lo garantisce già il server).
 */
data class StudentViewInput(
    /** `not_configured`, `waiting`, `ok` o `retired`. */
    val state: String,
    val lastSyncMillis: Long?,
    val policyJson: String?,
    /** App con icona sospese dalla scuola: identificativo → nome. */
    val suspended: Map<String, String>,
    /** App installate tra quelle della policy: identificativo → nome. */
    val installed: Map<String, String>,
    /** Stato locale delle richieste ([AppRequests]). */
    val localStatuses: Map<String, String>,
    val familyRequested: Boolean,
    val familyGranted: Boolean?,
    val familyPending: Boolean,
    val nowMillis: Long,
)

const val BRIDGE_VERSION = 1

/** App della piattaforma (il DPC e l'app dello studente): lo studente non le vede nell'elenco. */
private val PLATFORM_APPS = setOf("org.eduwisp.dpc", "org.eduwisp.studente")

fun studentView(input: StudentViewInput): JSONObject {
    val policy = parse(input.policyJson)
    val apps = policy?.optJSONObject("apps")
    val serverRequests = requests(apps)
    val serverStatus = serverRequests.associate { it.getString("id") to it.getString("status") }
    val forbidden = strings(apps?.optJSONArray("blocked"))

    val view = JSONObject()
        .put("bridge_version", BRIDGE_VERSION)
        .put("state", input.state)
        .put("last_sync", input.lastSyncMillis ?: JSONObject.NULL)
        .put("settings", settings(policy?.optJSONObject("settings")))

    val allowed = JSONArray()
    allowedApps(apps, input.nowMillis).filter { it.getString("id") !in PLATFORM_APPS }.forEach { a ->
        val id = a.getString("id")
        allowed.put(
            JSONObject()
                .put("id", id)
                .put("name", a.optString("name").ifBlank { input.installed[id] ?: id })
                .put("required", a.optBoolean("required", false))
                .put("until", untilMillis(a) ?: JSONObject.NULL)
                .put("installed", id in input.installed),
        )
    }
    val suspended = JSONArray()
    input.suspended.entries.sortedBy { it.value.lowercase() }.forEach { (id, label) ->
        val row = BlockedAppRow(id, label, id in forbidden, requestStatus(input.localStatuses[id], serverStatus[id]))
        suspended.put(
            JSONObject()
                .put("id", id)
                .put("name", label)
                .put("forbidden", row.forbidden)
                .put("status", row.status ?: JSONObject.NULL)
                .put("can_ask", row.canAsk),
        )
    }
    view.put(
        "apps",
        JSONObject()
            .put("mode", apps?.optString("mode")?.ifBlank { null } ?: "none")
            .put("allowed", allowed)
            .put("suspended", suspended),
    )
    view.put("requests", mergedRequests(serverRequests, input.localStatuses, input.suspended))
    view.put(
        "family",
        if (!input.familyRequested) {
            JSONObject.NULL
        } else {
            JSONObject().put("granted", input.familyGranted ?: JSONObject.NULL).put("pending", input.familyPending)
        },
    )
    return view
}

/** Richieste del server con l'esito, più quelle che il tablet non ha ancora spedito o che non sono partite. */
private fun mergedRequests(
    server: List<JSONObject>,
    local: Map<String, String>,
    suspended: Map<String, String>,
): JSONArray {
    val out = JSONArray()
    val seen = mutableSetOf<String>()
    for (r in server) {
        val id = r.getString("id")
        seen += id
        val item = JSONObject().put("id", id).put("name", r.optString("name").ifBlank { suspended[id] ?: id })
        item.put("status", requestStatus(local[id], r.getString("status")))
        for (key in listOf("requested_at", "decided_at", "reason")) {
            r.optString(key).takeIf { it.isNotBlank() }?.let { item.put(key, it) }
        }
        if (r.has("family_support")) item.put("family_support", r.optBoolean("family_support"))
        out.put(item)
    }
    // Anche «pending»: il server l'ha accettata ma la policy non la riporta ancora.
    val localOnly = setOf(AppRequests.SENDING, AppRequests.PENDING, AppRequests.NOT_PERSONAL, AppRequests.ERROR)
    for ((id, status) in local.toSortedMap()) {
        if (id in seen || status !in localOnly) continue
        out.put(JSONObject().put("id", id).put("name", suspended[id] ?: id).put("status", status))
    }
    return out
}

/** Solo impostazioni sì/no: bastano a spiegare allo studente cosa è attivo. */
private fun settings(json: JSONObject?): JSONObject {
    val out = JSONObject()
    json?.keys()?.forEach { key ->
        val value = json.opt(key)
        if (value is Boolean) out.put(key, value)
    }
    return out
}

private fun allowedApps(apps: JSONObject?, now: Long): List<JSONObject> {
    val list = apps?.optJSONArray("allowed") ?: return emptyList()
    return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
        .filter { it.optString("id").isNotBlank() }
        .filter { untilMillis(it)?.let { until -> until > now } ?: true }
}

private fun requests(apps: JSONObject?): List<JSONObject> {
    val list = apps?.optJSONArray("requests") ?: return emptyList()
    return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
        .filter { it.optString("id").isNotBlank() && it.optString("status").isNotBlank() }
}

private fun untilMillis(app: JSONObject): Long? = app.optString("until").takeIf { it.isNotBlank() }?.let {
    try {
        OffsetDateTime.parse(it).toInstant().toEpochMilli()
    } catch (e: DateTimeParseException) {
        null
    }
}

private fun strings(array: JSONArray?): Set<String> =
    if (array == null) emptySet() else (0 until array.length()).map { array.optString(it) }.toSet()

private fun parse(json: String?): JSONObject? = try {
    json?.let { JSONObject(it) }
} catch (e: JSONException) {
    null
}
