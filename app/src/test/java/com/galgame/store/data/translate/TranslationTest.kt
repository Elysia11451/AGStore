package com.galgame.store.data.translate

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** R6.4 简介翻译：只翻作品简介、中文不翻、原文不被覆盖、失败降级。 */
class TranslationTest {

    private class FakeEngine(
        override val engineId: String = "fake",
        private val result: String = "译文",
        private val fail: Boolean = false,
    ) : SynopsisTranslationEngine {
        override val requiresModelDownload = false
        var calls = 0
        override suspend fun isReady() = true
        override suspend fun translate(text: String, sourceLanguage: String?): TranslationResult {
            calls += 1
            if (fail) throw TranslationException("模拟失败")
            return TranslationResult(result, engineId)
        }
    }

    private fun tempDir(): File = Files.createTempDirectory("translate-test").toFile()

    @Test
    fun policyDoesNotTranslateChineseButTranslatesOthers() {
        assertFalse(TranslationPolicy.needsTranslation("这是一段中文简介，不需要翻译。"))
        assertTrue(TranslationPolicy.needsTranslation("This is an English synopsis about a visual novel."))
        assertTrue(TranslationPolicy.needsTranslation("これは日本語の紹介文です。"))
        assertFalse(TranslationPolicy.needsTranslation("1234 —— \n"))
        assertEquals("ja", TranslationPolicy.detectSourceLanguage("これは日本語です"))
        assertEquals("en", TranslationPolicy.detectSourceLanguage("This is English"))
        assertEquals("zh", TranslationPolicy.detectSourceLanguage("这是中文"))
    }

    @Test
    fun splitKeepsEveryCharacter() {
        val text = (1..40).joinToString("\n") { "第" + it + "段：" + "a".repeat(120) }
        val chunks = TranslationPolicy.splitForTranslation(text, maxChars = 300)
        assertTrue(chunks.size > 1)
        assertEquals(text, chunks.joinToString(""))
    }

    @Test
    fun googleAndBingParsers() {
        val google = """[[["你好","hello",null,null,10],["世界","world",null,null,10]],null,"en"]"""
        assertEquals("你好世界", GoogleGtxParser.parse(google))
        val bing = """[{"translations":[{"text":"你好","to":"zh-Hans"}]}]"""
        assertEquals("你好", BingTranslateParser.parse(bing))
        try {
            GoogleGtxParser.parse("not json")
            fail("应当抛 TranslationException")
        } catch (e: TranslationException) {
            assertNotNull(e.message)
        }
        try {
            BingTranslateParser.parse("[]")
            fail("应当抛 TranslationException")
        } catch (e: TranslationException) {
            assertNotNull(e.message)
        }
    }

    @Test
    fun repositoryCachesBySourceHashAndNeverOverwritesOriginal() = runBlocking {
        val dir = tempDir()
        val store = TranslationStore(File(dir, "translations.json"))
        val engine = FakeEngine(result = "中文译文")
        val repo = TranslationRepository(store, engine, now = { 100L })
        val source = "This is the original synopsis."
        val first = repo.translate(source, canonicalWorkId = "vndb:v17")
        assertEquals("中文译文", first.translatedText)
        assertEquals(1, engine.calls)
        val second = repo.translate(source, canonicalWorkId = "vndb:v17")
        assertEquals(first.sourceTextHash, second.sourceTextHash)
        assertEquals(1, engine.calls)
        assertEquals("This is the original synopsis.", source)

        // 文本变化 → 哈希变化 → 不会命中旧译文。
        repo.translate("Another synopsis.", canonicalWorkId = "vndb:v17")
        assertEquals(2, engine.calls)
        assertEquals(2, store.load().size)
    }

    @Test
    fun engineFailureIsNotCached() = runBlocking {
        val dir = tempDir()
        val failing = FakeEngine(fail = true)
        val repo = TranslationRepository(TranslationStore(File(dir, "t.json")), failing)
        try {
            repo.translate("English synopsis")
            fail("应当抛 TranslationException")
        } catch (e: TranslationException) {
            assertEquals("模拟失败", e.message)
        }
        assertNull(repo.cached("English synopsis"))
        assertTrue(TranslationStore(File(dir, "t.json")).load().isEmpty())
    }

    @Test
    fun hybridFallsBackToOnlineWhenOfflineFails() = runBlocking {
        val offline = FakeEngine(engineId = "offline", fail = true)
        val online = FakeEngine(engineId = "online", result = "在线译文")
        val hybrid = HybridSynopsisTranslator(offline, online, preferOffline = { true })
        val result = hybrid.translate("Hello", "en")
        assertEquals("在线译文", result.text)
        assertEquals("online", result.engine)
    }
}
