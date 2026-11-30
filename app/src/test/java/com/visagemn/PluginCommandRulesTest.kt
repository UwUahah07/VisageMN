package com.visagemn

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginCommandRulesTest {
    @Test fun acceptsSafeCommandIdsAndLabels() {
        assertTrue(PluginCommandRules.isValid("archive.files-1", "Create archive"))
    }

    @Test fun rejectsMalformedIdsAndEmptyLabels() {
        assertFalse(PluginCommandRules.isValid("../delete", "Delete"))
        assertFalse(PluginCommandRules.isValid("valid-id", "  "))
        assertFalse(PluginCommandRules.isValid("valid-id", "x".repeat(101)))
    }
}
