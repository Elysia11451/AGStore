package com.galgame.store.data.download

import org.junit.Assert.assertEquals
import org.junit.Test

class FileMimeTypeTest {
    @Test
    fun commonTypesAndUnknownFallback() {
        assertEquals("application/zip", FileMimeType.fallback("game.zip"))
        assertEquals("application/json", FileMimeType.fallback("INDEX.JSON"))
        assertEquals("application/octet-stream", FileMimeType.fallback("unknown.xyz"))
    }
}
