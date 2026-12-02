// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.dpc

import org.eduwisp.dpc.sync.NewsCheck
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsCheckTest {
    @Test
    fun `una sincronizzazione per versione, con un nuovo tentativo se fallisce`() {
        val c = NewsCheck()
        assertFalse(c.shouldSync(5, 5, 0))
        assertTrue(c.shouldSync(6, 5, 30_000))
        assertFalse(c.shouldSync(6, 5, 60_000))
        assertTrue(c.shouldSync(6, 5, 30_000 + NewsCheck.RETRY_MS))
        assertTrue(c.shouldSync(7, 5, 160_000))
        assertFalse(c.shouldSync(7, 7, 190_000))
    }
}
