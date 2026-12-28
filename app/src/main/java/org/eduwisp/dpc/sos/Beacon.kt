// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.dpc.sos

import org.json.JSONArray
import org.json.JSONObject

/** Una lettura di un beacon iBeacon: identificativo e potenza ricevuta (ADR-0045). */
data class LetturaBeacon(val uuid: String, val major: Int, val minor: Int, val rssi: Int)

object Beacon {
    /**
     * Interpreta i dati del produttore Apple (0x004C) di un annuncio Bluetooth: iBeacon è
     * 0x02 0x15, poi UUID (16 byte), major (2), minor (2), potenza (1). Altrimenti null.
     */
    fun daApple(dati: ByteArray?, rssi: Int): LetturaBeacon? {
        if (dati == null || dati.size < 23 || dati[0] != 0x02.toByte() || dati[1] != 0x15.toByte()) return null
        val hex = (2 until 18).joinToString("") { "%02x".format(dati[it].toInt() and 0xFF) }
        val uuid = "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
        val major = ((dati[18].toInt() and 0xFF) shl 8) or (dati[19].toInt() and 0xFF)
        val minor = ((dati[20].toInt() and 0xFF) shl 8) or (dati[21].toInt() and 0xFF)
        return LetturaBeacon(uuid, major, minor, rssi.coerceIn(-127, 0))
    }

    /** Per ogni beacon la lettura più forte, al massimo 30 (limite del protocollo). */
    fun migliori(letture: List<LetturaBeacon>): List<LetturaBeacon> =
        letture.groupBy { Triple(it.uuid, it.major, it.minor) }
            .map { (_, l) -> l.maxBy { it.rssi } }
            .sortedByDescending { it.rssi }
            .take(30)

    fun messaggio(letture: List<LetturaBeacon>): JSONObject = JSONObject()
        .put("protocol_version", "0")
        .put(
            "beacons",
            JSONArray(
                migliori(letture).map {
                    JSONObject().put("uuid", it.uuid).put("major", it.major).put("minor", it.minor).put("rssi", it.rssi)
                },
            ),
        )
}
