package com.galgame.store.data.vndb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VndbIdTest {

    @Test
    fun acceptsNormalVndbIds() {
        assertTrue(VndbId.isValid("v10"))
        assertTrue(VndbId.isValid("v16510"))
        assertTrue(VndbId.isValid(" V20424 "))
    }

    @Test
    fun normalizesCaseAndWhitespace() {
        assertEquals("v17", VndbId.normalize(" V17 "))
    }

    @Test
    fun rejectsIdsThatAreNotVndbStyle() {
        listOf("17", "v", "v-1", "v10x", "p11", "", "  ").forEach { raw ->
            assertFalse("应拒绝 " + raw, VndbId.isValid(raw))
        }
    }

    @Test
    fun rejectsNullAndZero() {
        assertNull(VndbId.normalize(null))
        assertFalse(VndbId.isValid("v0"))
    }
}
