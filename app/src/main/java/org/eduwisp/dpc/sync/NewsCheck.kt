// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.dpc.sync

/** Quando una novità del server merita una sincronizzazione (logica pura). */
class NewsCheck {
    private var asked: Int? = null
    private var askedAt = 0L

    /** Una volta per versione; se la sincronizzazione fallisce si ritenta dopo [RETRY_MS]. */
    fun shouldSync(serverVersion: Int, applied: Int, nowMillis: Long): Boolean {
        if (serverVersion == applied) return false
        if (serverVersion == asked && nowMillis - askedAt < RETRY_MS) return false
        asked = serverVersion
        askedAt = nowMillis
        return true
    }

    companion object {
        const val INTERVAL_MS = 30_000L
        const val RETRY_MS = 2 * 60_000L
    }
}
