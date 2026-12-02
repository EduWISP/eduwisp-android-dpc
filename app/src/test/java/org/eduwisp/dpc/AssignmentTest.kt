// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.dpc

import org.eduwisp.dpc.protocol.StudentAssignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AssignmentTest {
    @Test
    fun `matricola o nome, sempre con una data vera`() {
        assertEquals(StudentAssignment("A123", null, "2012-05-10"), StudentAssignment.from(" A123 ", "10/05/2012"))
        assertEquals(StudentAssignment(null, "Miky Tux", "2012-05-10"), StudentAssignment.from("Miky Tux", "10-5-2012"))
        assertNull(StudentAssignment.from("Miky", "10/05/2012"))
        assertNull(StudentAssignment.from("", "10/05/2012"))
        assertNull(StudentAssignment.from("A123", "31/02/2012"))
        assertNull(StudentAssignment.from("A123", ""))
    }
}
