package com.galgame.store.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverAssetPolicyTest {

    @Test
    fun bundledCoverPathsAreAccepted() {
        assertTrue(CoverAssetPolicy.isValidPath("covers/narcissu.jpg"))
        assertTrue(CoverAssetPolicy.isValidPath("covers/sen-to-man-ken.png"))
        assertTrue(CoverAssetPolicy.isValidPath("covers/a_b-c.webp"))
        assertNull(CoverAssetPolicy.refusalReason("covers/a.jpg"))
    }

    @Test
    fun traversalAndRemotePathsAreRejected() {
        assertFalse(CoverAssetPolicy.isValidPath("covers/../secret.jpg"))
        assertFalse(CoverAssetPolicy.isValidPath("/covers/a.jpg"))
        assertFalse(CoverAssetPolicy.isValidPath("covers/a/b.jpg"))
        assertFalse(CoverAssetPolicy.isValidPath("https://example.com/a.jpg"))
        assertFalse(CoverAssetPolicy.isValidPath("covers/a.txt"))
        assertTrue(CoverAssetPolicy.refusalReason("covers/../x.jpg")!!.contains("covers/"))
    }

    @Test
    fun sampleSizeKeepsDecodedImageBounded() {
        assertEquals(4, CoverAssetPolicy.calculateInSampleSize(1200, 1800, 300, 450))
        assertEquals(1, CoverAssetPolicy.calculateInSampleSize(300, 450, 360, 540))
        assertEquals(2, CoverAssetPolicy.calculateInSampleSize(1200, 1800, 500, 700))
        assertEquals(1, CoverAssetPolicy.calculateInSampleSize(0, 0, 300, 450))
    }
}
