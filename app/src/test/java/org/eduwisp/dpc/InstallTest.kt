// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.dpc

import org.eduwisp.dpc.install.AppInstaller
import org.eduwisp.dpc.install.InstallOutcome
import org.eduwisp.dpc.install.isNewer
import org.eduwisp.dpc.install.recentAttempt
import org.eduwisp.dpc.install.updateCandidate
import org.eduwisp.dpc.install.sameServer
import org.eduwisp.dpc.policy.PolicyApplier
import org.eduwisp.dpc.protocol.AgentInfo
import org.eduwisp.dpc.protocol.AllowedApp
import org.eduwisp.dpc.protocol.ProtocolClient
import org.eduwisp.dpc.store.MemoryAgentStore
import org.eduwisp.dpc.sync.Agent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeInstaller(var outcome: InstallOutcome = InstallOutcome.Started) : AppInstaller {
    val installed = mutableListOf<String>()
    /** App installate con un APK diverso da quello del server. */
    var outdated = emptySet<String>()
    override fun needsUpdate(app: AllowedApp) = app.id in outdated
    val icons = mutableListOf<String>()
    override fun install(app: AllowedApp, deviceToken: String): InstallOutcome {
        installed += app.id
        return outcome
    }
    override fun fetchIcon(app: AllowedApp) {
        if (app.icon != null) icons += app.id
    }
}

/** App obbligatorie installate in silenzio (ADR-0020). */
class InstallTest {
    private val store = MemoryAgentStore().apply {
        serverUrl = "https://demo-school.eduwisp.org"
        enrollmentToken = "token-di-registrazione-fittizio-0123"
    }
    private val server = FakeServer().apply {
        policy = 200 to """{"protocol_version":"0","policy_version":7,"poll_interval_seconds":900,"settings":{},
            "apps":{"mode":"allowlist","allowed":[
              {"id":"org.example.atlante","required":true,"name":"Atlante","icon":"https://demo-school.eduwisp.org/media/a.png",
               "install":{"url":"https://demo-school.eduwisp.org/api/protocol/v0/apps/12/apk",
                          "sha256":"9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08","size":5}},
              {"id":"com.microsoft.teams","required":true,"name":"Microsoft Teams"},
              {"id":"org.mozilla.firefox"}]}}"""
    }
    private val installer = FakeInstaller()
    private fun agent() = Agent(
        store,
        PolicyApplier(FakeControls()),
        AgentInfo("0.4.0", "15", "Emulatore"),
        clientFor = { ProtocolClient(it, server) },
        now = { 42L },
        installer = installer,
    )

    @Test
    fun `alla registrazione installa subito le obbligatorie con APK`() {
        agent().sync()
        assertEquals(listOf("enroll", "policy", "status"), server.requests.map { it.first })
        assertEquals(listOf("org.example.atlante"), installer.installed)
        assertEquals(listOf("org.example.atlante"), installer.icons)
        // Teams senza APK resta da installare con il pulsante
        assertEquals(
            listOf("org.example.atlante", "com.microsoft.teams"),
            store.missingRequiredApps.map { it.id },
        )
        val issues = server.requests.last().third!!.getJSONArray("non_compliance").asList()
        assertEquals(listOf(mapOf("setting" to "apps_required", "reason" to "pending")), issues)
    }

    @Test
    fun `installazione non riuscita segnalata alla scuola`() {
        installer.outcome = InstallOutcome.Failed("impronta dell'APK diversa")
        agent().sync()
        val issues = server.requests.last().third!!.getJSONArray("non_compliance").asList()
        assertTrue(mapOf("setting" to "apps_required", "reason" to "failed") in issues)
        assertTrue(store.lastError!!.contains("impronta"))
    }

    @Test
    fun `aggiorna le obbligatorie gia installate se l APK del server e diverso`() {
        val controls = FakeControls().apply { launchable = launchable + "org.example.atlante" }
        fun agente() = Agent(
            store, PolicyApplier(controls), AgentInfo("0.7.0", "15", "Emulatore"),
            clientFor = { ProtocolClient(it, server) }, now = { 42L }, installer = installer,
        )
        agente().sync()
        assertTrue(installer.installed.isEmpty()) // installata e uguale: niente da fare
        installer.outdated = setOf("org.example.atlante", "com.microsoft.teams")
        agente().sync()
        // Teams non ha APK sul server: solo il pulsante «Installa»
        assertEquals(listOf("org.example.atlante"), installer.installed)
        assertEquals(listOf("com.microsoft.teams"), store.missingRequiredApps.map { it.id })
    }

    @Test
    fun `il DPC si aggiorna per ultimo`() {
        server.policy = 200 to """{"protocol_version":"0","policy_version":8,"poll_interval_seconds":900,"settings":{},
            "apps":{"mode":"allowlist","allowed":[
              {"id":"org.eduwisp.dpc","required":true,"name":"EduWISP DPC",
               "install":{"url":"https://demo-school.eduwisp.org/api/protocol/v0/apps/dpc/apk","sha256":"${"a".repeat(64)}","size":5}},
              {"id":"org.eduwisp.studente","required":true,"name":"EduWISP Studente",
               "install":{"url":"https://demo-school.eduwisp.org/api/protocol/v0/apps/studente/apk","sha256":"${"b".repeat(64)}","size":5}}]}}"""
        val controls = FakeControls().apply { launchable = launchable + "org.eduwisp.studente" }
        installer.outdated = setOf("org.eduwisp.dpc", "org.eduwisp.studente")
        Agent(
            store, PolicyApplier(controls), AgentInfo("0.8.0", "15", "Emulatore"),
            clientFor = { ProtocolClient(it, server) }, now = { 42L }, installer = installer,
        ).sync()
        assertEquals(listOf("org.eduwisp.studente", "org.eduwisp.dpc"), installer.installed)
    }

    @Test
    fun `aggiornamento solo verso versioni piu recenti e senza riscaricare`() {
        assertTrue(updateCandidate("aaa", "bbb", null))
        assertFalse(updateCandidate("bbb", "bbb", null)) // stesso APK
        assertFalse(updateCandidate("aaa", "bbb", "bbb")) // già scartato
        assertTrue(updateCandidate("aaa", "ccc", "bbb")) // nuovo APK sul server: si riprova
        assertFalse(updateCandidate(null, "bbb", null)) // impronta non leggibile
        assertTrue(isNewer(3, 2))
        assertFalse(isNewer(2, 2))
        assertFalse(isNewer(1, 2))
        assertTrue(isNewer(1, null))
        // Attesa tra due tentativi solo per lo stesso APK
        assertTrue(recentAttempt("bbb:1000", "bbb", 2000))
        assertFalse(recentAttempt("bbb:1000", "ccc", 2000))
        assertFalse(recentAttempt("bbb:1000", "bbb", 1000 + 11 * 60 * 1000))
        assertFalse(recentAttempt(null, "bbb", 2000))
    }

    @Test
    fun `l APK si scarica solo dal server della scuola`() {
        assertTrue(sameServer("https://demo-school.eduwisp.org", "https://demo-school.eduwisp.org/api/protocol/v0/apps/1/apk"))
        assertFalse(sameServer("https://demo-school.eduwisp.org", "https://altro.example/app.apk"))
        assertFalse(sameServer("https://demo-school.eduwisp.org", "http://demo-school.eduwisp.org/app.apk"))
        assertFalse(sameServer("https://demo-school.eduwisp.org", "non è un indirizzo"))
    }
}
