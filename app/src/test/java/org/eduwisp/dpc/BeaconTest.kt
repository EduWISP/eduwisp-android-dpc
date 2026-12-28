// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.dpc

import org.eduwisp.dpc.sos.Beacon
import org.eduwisp.dpc.sos.LetturaBeacon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BeaconTest {
    private fun ibeacon(major: Int, minor: Int): ByteArray {
        val uuid = "e2c56db5dffb48d2b060d0f5a71096e0".chunked(2).map { it.toInt(16).toByte() }
        return (listOf(0x02, 0x15).map { it.toByte() } + uuid + listOf(major shr 8, major and 0xFF, minor shr 8, minor and 0xFF, 0xC5).map { it.toByte() }).toByteArray()
    }

    @Test
    fun `legge un iBeacon`() {
        val l = Beacon.daApple(ibeacon(1, 300), -61)!!
        assertEquals(LetturaBeacon("e2c56db5-dffb-48d2-b060-d0f5a71096e0", 1, 300, -61), l)
    }

    @Test
    fun `ignora gli altri annunci`() {
        assertNull(Beacon.daApple(byteArrayOf(0x10, 0x05, 0x01), -50))
        assertNull(Beacon.daApple(null, -50))
    }

    @Test
    fun `per ogni beacon la lettura più forte, al massimo 30`() {
        val tante = (0 until 40).map { LetturaBeacon("u", 1, it, -40 - it) } + LetturaBeacon("u", 1, 0, -90)
        val m = Beacon.migliori(tante)
        assertEquals(30, m.size)
        assertEquals(-40, m.first().rssi)
        val j = Beacon.messaggio(listOf(LetturaBeacon("u", 1, 2, -70)))
        assertEquals("0", j.getString("protocol_version"))
        assertEquals(2, j.getJSONArray("beacons").getJSONObject(0).getInt("minor"))
    }
}
