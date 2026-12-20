package com.galgame.store.data.resources

import com.galgame.store.data.sources.PlatformHint
import org.junit.Assert.assertEquals
import org.junit.Test

class PlatformHintsTest {

    @Test
    fun mixedWindowsAndroidIsNotCollapsedToWindows() {
        assertEquals(PlatformHint.WINDOWS_ANDROID, platformHintOf(listOf("win", "and")))
        assertEquals(PlatformHint.WINDOWS_ANDROID, platformHintOf(listOf("win"), listOf("native-and")))
    }

    @Test
    fun windowsOnlyStaysWindowsButIsStillAllowed() {
        assertEquals(PlatformHint.WINDOWS, platformHintOf(listOf("win"), listOf("native-win")))
    }

    @Test
    fun androidAndOtherPlatformsAreClassified() {
        assertEquals(PlatformHint.ANDROID, platformHintOf(listOf("and")))
        assertEquals(PlatformHint.MULTI_PLATFORM, platformHintOf(listOf("win", "dvd")))
        assertEquals(PlatformHint.UNKNOWN, platformHintOf(emptyList()))
    }

    @Test
    fun labelsAreHumanReadable() {
        assertEquals(listOf("Windows", "Android"), platformLabels(listOf("win", "and")))
        assertEquals(listOf("模拟器"), platformLabels(listOf("emulator")))
    }
}
