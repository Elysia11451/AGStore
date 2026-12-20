package com.galgame.store.data

import android.content.res.AssetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * 游戏索引来源的抽象。
 *
 * M0 只有 [AssetGameIndexSource]（打包在 APK 内的 JSON）。
 * M1 会增加 [RemoteGameIndexSource]（GitHub raw / CDN），两者共用同一份 [GameIndex] schema。
 */
interface GameIndexSource {
    suspend fun load(): GameIndex
}

/** 读取 APK 内置 assets/games.json。 */
class AssetGameIndexSource(
    private val assets: AssetManager,
    private val assetPath: String = DEFAULT_ASSET_PATH,
) : GameIndexSource {
    override suspend fun load(): GameIndex = withContext(Dispatchers.IO) {
        val text = assets.open(assetPath).bufferedReader().use { it.readText() }
        GameIndexJson.decode(text)
    }

    companion object {
        const val DEFAULT_ASSET_PATH = "games.json"
    }
}

/**
 * M1 预留：从远端（GitHub raw / CDN）拉取同一 schema 的索引。
 *
 * 刻意不在此处实现 HTTP：M0 不申请网络权限，避免提前引入网络层、重试与缓存逻辑。
 * 接入时注入一个 suspend 文本获取函数即可，例如传入一个执行 GET 的 apollo/OkHttp 客户端方法，
 * URL 形如 https://raw.githubusercontent.com/OWNER/REPO/main/index/games.json 。
 */
class RemoteGameIndexSource(
    private val url: String,
    private val fetchText: suspend (String) -> String,
) : GameIndexSource {
    override suspend fun load(): GameIndex = GameIndexJson.decode(fetchText(url))
}

/** JSON 编解码集中入口，保证内置索引与远端索引使用同一套配置。 */
object GameIndexJson {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        prettyPrint = false
    }

    fun decode(text: String): GameIndex = json.decodeFromString(GameIndex.serializer(), text)

    fun encode(index: GameIndex): String = json.encodeToString(GameIndex.serializer(), index)
}
