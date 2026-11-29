// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.dpc

import org.eduwisp.dpc.student.StudentViewInput
import org.eduwisp.dpc.student.studentView
import org.eduwisp.dpc.ui.AppRequests
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

class StudentViewTest {
    private val now = OffsetDateTime.parse("2027-03-02T10:00:00+01:00").toInstant().toEpochMilli()

    private val policy = """
        {"protocol_version":"0","policy_version":7,"poll_interval_seconds":900,
         "settings":{"camera_disabled":false,"screen_capture_disabled":true,"note":"x"},
         "apps":{"mode":"allowlist",
           "allowed":[
             {"id":"org.example.atlante","name":"Atlante","required":true},
             {"id":"org.eduwisp.dpc","name":"EduWISP DPC","required":true},
             {"id":"org.eduwisp.studente","name":"EduWISP Studente","required":true},
             {"id":"org.wikipedia","until":"2027-03-02T11:00:00+01:00"},
             {"id":"org.example.scaduta","until":"2027-03-02T09:00:00+01:00"}],
           "blocked":["com.snapchat.android"],
           "requests":[
             {"id":"org.example.dizionario","status":"pending","name":"Dizionario","family_support":true},
             {"id":"org.example.scacchi","status":"rejected","decided_at":"2027-02-21T12:30:00+01:00",
              "reason":"Non serve per le lezioni.","family_support":false}]}}
    """.trimIndent()

    private fun view(
        local: Map<String, String> = emptyMap(),
        suspended: Map<String, String> = mapOf(
            "com.snapchat.android" to "Snapchat",
            "org.example.scacchi" to "Scacchi",
            "org.example.dizionario" to "Dizionario",
            "org.example.giochi" to "Giochi",
        ),
        family: Boolean = false,
    ): JSONObject = studentView(
        StudentViewInput(
            state = "ok",
            lastSyncMillis = now - 60_000,
            policyJson = policy,
            suspended = suspended,
            installed = mapOf("org.wikipedia" to "Wikipedia"),
            localStatuses = local,
            familyRequested = family,
            familyGranted = null,
            familyPending = false,
            nowMillis = now,
        ),
    )

    @Test
    fun appConsentiteSenzaSblocchiScaduti() {
        val allowed = view().getJSONObject("apps").getJSONArray("allowed")
        val ids = (0 until allowed.length()).map { allowed.getJSONObject(it).getString("id") }
        assertEquals(listOf("org.example.atlante", "org.wikipedia"), ids)
        val wiki = allowed.getJSONObject(1)
        assertEquals("Wikipedia", wiki.getString("name"))
        assertTrue(wiki.getBoolean("installed"))
        assertFalse(wiki.isNull("until"))
        assertTrue(allowed.getJSONObject(0).getBoolean("required"))
    }

    @Test
    fun appSospeseVietateSenzaRichiesta() {
        val suspended = view().getJSONObject("apps").getJSONArray("suspended")
        val byId = (0 until suspended.length()).map { suspended.getJSONObject(it) }.associateBy { it.getString("id") }
        assertTrue(byId.getValue("com.snapchat.android").getBoolean("forbidden"))
        assertFalse(byId.getValue("com.snapchat.android").getBoolean("can_ask"))
        assertFalse(byId.getValue("org.example.dizionario").getBoolean("can_ask")) // già in attesa
        assertTrue(byId.getValue("org.example.scacchi").getBoolean("can_ask")) // respinta: si può richiedere
        assertTrue(byId.getValue("org.example.giochi").getBoolean("can_ask"))
    }

    @Test
    fun esitoDelleRichiesteConMotivazione() {
        val requests = view(
            local = mapOf("org.example.giochi" to AppRequests.SENDING, "org.example.atlas" to AppRequests.PENDING),
        ).getJSONArray("requests")
        val byId = (0 until requests.length()).map { requests.getJSONObject(it) }.associateBy { it.getString("id") }
        val scacchi = byId.getValue("org.example.scacchi")
        assertEquals("rejected", scacchi.getString("status"))
        assertEquals("Non serve per le lezioni.", scacchi.getString("reason"))
        assertEquals("Scacchi", scacchi.getString("name")) // nome dal tablet se il server non lo dà
        assertTrue(byId.getValue("org.example.dizionario").getBoolean("family_support"))
        assertEquals(AppRequests.SENDING, byId.getValue("org.example.giochi").getString("status"))
        // accettata dal server ma non ancora nella policy
        assertEquals(AppRequests.PENDING, byId.getValue("org.example.atlas").getString("status"))
    }

    @Test
    fun soloImpostazioniSiNo() {
        val settings = view().getJSONObject("settings")
        assertTrue(settings.getBoolean("screen_capture_disabled"))
        assertFalse(settings.has("note"))
    }

    @Test
    fun famigliaSoloSeLaScuolaChiedeLaScelta() {
        assertTrue(view().isNull("family"))
        val family = view(family = true).getJSONObject("family")
        assertTrue(family.isNull("granted"))
        assertFalse(family.getBoolean("pending"))
    }

    @Test
    fun senzaPolicy() {
        val v = studentView(
            StudentViewInput("waiting", null, null, emptyMap(), emptyMap(), emptyMap(), false, null, false, now),
        )
        assertEquals("none", v.getJSONObject("apps").getString("mode"))
        assertEquals(0, v.getJSONArray("requests").length())
    }
}
