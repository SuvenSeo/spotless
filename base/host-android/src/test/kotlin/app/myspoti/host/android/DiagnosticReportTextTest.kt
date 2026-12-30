/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.host.android

import org.junit.Assert.*
import org.junit.Test

class DiagnosticReportTextTest {
    @Test fun summaryDoesNotReadTitlesAndLogsUnlessRequested() {
        var fullCalls = 0
        fun brief() = "SDK and device model"
        fun full(): String { fullCalls++; return "Sample track name and logs" }
        val standard = diagnosticText(false, ::brief, ::full)
        assertFalse(standard.contains("Sample track name"))
        assertEquals(0, fullCalls)
        assertTrue(diagnosticText(true, ::brief, ::full).contains("Sample track name"))
        assertEquals(1, fullCalls)
    }
}
