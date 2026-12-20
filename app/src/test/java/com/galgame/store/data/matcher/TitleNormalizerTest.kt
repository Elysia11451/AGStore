package com.galgame.store.data.matcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleNormalizerTest {

    @Test
    fun fullWidthAndCaseAreNormalizedWithoutLosingMeaning() {
        assertEquals("clannad", TitleNormalizer.matchKey("ＣＬＡＮＮＡＤ"))
        assertEquals(TitleNormalizer.matchKey("Steins;Gate"), TitleNormalizer.matchKey("ＳＴＥＩＮＳ：ＧＡＴＥ"))
        assertEquals(TitleNormalizer.matchKey("Pokémon"), TitleNormalizer.matchKey("Pokemon"))
    }

    @Test
    fun sequelNumbersAndSubtitlesStayDistinct() {
        assertNotEquals(
            TitleNormalizer.matchKey("CLANNAD"),
            TitleNormalizer.matchKey("CLANNAD After Story"),
        )
        assertNotEquals(
            TitleNormalizer.matchKey("Summer Pockets"),
            TitleNormalizer.matchKey("Summer Pockets REFLECTION BLUE"),
        )
        assertNotEquals(
            TitleNormalizer.matchKey("9-nine-"),
            TitleNormalizer.matchKey("9-nine- Episode 2"),
        )
    }

    @Test
    fun editionMarkersIncludeRomanNumeralsNumbersAndKeywords() {
        assertTrue(TitleNormalizer.editionMarkers("CLANNAD II").contains("ii"))
        assertTrue(TitleNormalizer.editionMarkers("CLANNAD 2").contains("2"))
        assertTrue(TitleNormalizer.editionMarkers("CLANNAD After Story").contains("after_story"))
        assertTrue(TitleNormalizer.editionMarkers("CLANNAD Remake").contains("remake"))
        assertTrue(TitleNormalizer.editionMarkers("CLANNAD 重制版").contains("重制"))
        assertTrue(TitleNormalizer.editionMarkers("CLANNAD 第二部").any { it.contains("第二部") })
        assertTrue(TitleNormalizer.editionMarkers("CLANNAD").isEmpty())
    }

    @Test
    fun romanNumeralCompatibilityCharacterIsRecognized() {
        // NFKC 会把 Ⅳ 转成 IV，匹配器据此把它当作续作标记保留。
        assertTrue(TitleNormalizer.editionMarkers("CLANNAD Ⅳ").contains("iv"))
    }

    @Test
    fun similaritySeparatesExactAndEditionVariants() {
        assertEquals(1.0, TitleNormalizer.similarity("CLANNAD", "ＣＬＡＮＮＡＤ"), 0.0001)
        assertTrue(TitleNormalizer.similarity("CLANNAD", "CLANNAD - Hikari Mimamoru Sakamichi de") in 0.7..0.95)
        assertTrue(TitleNormalizer.similarity("DDLC", "Doki Doki Literature Club") >= 0.90)
        assertTrue(TitleNormalizer.similarity("CLANNAD", "Steins;Gate") < 0.5)
    }

    @Test
    fun acronymDoesNotPretendChineseTitlesAreLatinAcronyms() {
        assertEquals("", TitleNormalizer.acronym("心跳文学部"))
        assertEquals("ddlc", TitleNormalizer.acronym("Doki Doki Literature Club"))
    }

    @Test
    fun punctuationNormalizationDoesNotEraseVersionSuffix() {
        assertFalse(TitleNormalizer.matchKey("Steins;Gate 0").isEmpty())
        assertNotEquals(
            TitleNormalizer.matchKey("Steins;Gate"),
            TitleNormalizer.matchKey("Steins;Gate 0"),
        )
    }
}
