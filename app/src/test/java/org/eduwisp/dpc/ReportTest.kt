// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.dpc

import org.eduwisp.dpc.protocol.ProtocolClient
import org.eduwisp.dpc.protocol.ReportMessage
import org.eduwisp.dpc.protocol.Result
import org.eduwisp.dpc.protocol.Transport
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportTest {
    @Test
    fun `la segnalazione di bullismo non porta il docente e taglia il testo`() {
        val json = ReportMessage("bullismo", "  " + "a".repeat(5000), "scuola", " da settembre ", null).toJson()
        assertEquals("0", json.getString("protocol_version"))
        assertEquals("bullismo", json.getString("kind"))
        assertEquals(4000, json.getString("text").length)
        assertEquals("da settembre", json.getString("since"))
        assertFalse(json.has("teacher"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `tipo sconosciuto rifiutato`() {
        ReportMessage("altro", null, null, null, null)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `docente solo nelle segnalazioni sui docenti`() {
        ReportMessage("bullismo", null, null, null, 3)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `luogo sconosciuto rifiutato`() {
        ReportMessage("bullismo", null, "casa", null, null)
    }

    @Test
    fun `elenco dei docenti e invio`() {
        val calls = mutableListOf<String>()
        val transport = Transport { method, url, bearer, body ->
            calls += "$method $url $bearer"
            if (method == "GET") {
                200 to """{"protocol_version":"0","teachers":[{"id":4,"name":"Rossi"}]}"""
            } else {
                assertEquals(4, JSONObject(body!!).getInt("teacher"))
                201 to """{"protocol_version":"0","id":"abc"}"""
            }
        }
        val client = ProtocolClient("https://scuola.example/", transport)
        val teachers = client.reportTeachers("t") as Result.Ok
        assertEquals(listOf(4 to "Rossi"), teachers.value)
        val sent = client.report("t", ReportMessage("docente", "testo", null, null, 4)) as Result.Ok
        assertEquals("abc", sent.value)
        assertTrue(calls[0].endsWith("/api/protocol/v0/reports/teachers t"))
        assertTrue(calls[1].endsWith("/api/protocol/v0/reports t"))
    }

    @Test
    fun `tablet condiviso rifiutato dal server`() {
        val client = ProtocolClient("https://scuola.example") { _, _, _, _ ->
            409 to """{"error":{"code":"not_personal_device","message":"x"}}"""
        }
        val r = client.reportTeachers("t") as Result.Rejected
        assertEquals("not_personal_device", r.error.code)
    }

    @Test
    fun chiRiguarda() {
        assertEquals("me", ReportMessage("bullismo", null, null, null, null).toJson().getString("about"))
        assertEquals("compagni", ReportMessage("docente", null, null, null, 4, "compagni").toJson().getString("about"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun chiRiguardaNonValido() {
        ReportMessage("bullismo", null, null, null, null, "tutti")
    }
}
