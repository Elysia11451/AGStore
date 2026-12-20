package com.galgame.store.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 封面来自 APK 内置 assets，而不是运行时抓取。
 *
 * 这样列表在离线、弱网或来源站挂掉时仍能显示真实封面；封面路径由索引校验器限制为
 * covers/ 下的单层图片文件，禁止路径穿越。
 */
sealed interface CoverAssetState {
    data object None : CoverAssetState
    data object Loading : CoverAssetState
    data class Loaded(val bitmap: Bitmap) : CoverAssetState
    data class Failed(val reason: String) : CoverAssetState
}

object CoverAssetPolicy {
    /** 单张封面上限；官方 600x900 封面通常不到 100 KB。 */
    const val MAX_FILE_BYTES = 4 * 1024 * 1024

    /** 解码后的像素上限，避免异常大图拖垮列表。 */
    const val MAX_PIXELS = 4_000_000

    private val PATH_PATTERN = Regex(
        "^covers/[A-Za-z0-9][A-Za-z0-9._-]{0,80}\\.(jpg|jpeg|png|webp)$",
        RegexOption.IGNORE_CASE,
    )

    fun isValidPath(path: String?): Boolean = path != null && PATH_PATTERN.matches(path)

    fun refusalReason(path: String?): String? = when {
        path.isNullOrBlank() -> "未配置封面"
        !isValidPath(path) -> "封面路径不在 covers/ 目录"
        else -> null
    }

    /** 按 2 的幂降采样，保证解码后不超过请求尺寸的 2 倍。 */
    fun calculateInSampleSize(
        width: Int,
        height: Int,
        reqWidth: Int,
        reqHeight: Int,
    ): Int {
        if (width <= 0 || height <= 0 || reqWidth <= 0 || reqHeight <= 0) return 1
        var sample = 1
        while (width / (sample * 2) >= reqWidth && height / (sample * 2) >= reqHeight) {
            sample *= 2
        }
        return sample
    }
}

private object CoverAssetLoader {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun load(
        context: Context,
        path: String,
        reqWidth: Int,
        reqHeight: Int,
    ): CoverAssetState = withContext(Dispatchers.IO) {
        val reason = CoverAssetPolicy.refusalReason(path)
        if (reason != null) return@withContext CoverAssetState.Failed(reason)

        val cacheKey = path + "@" + reqWidth + "x" + reqHeight
        cache.get(cacheKey)?.let { return@withContext CoverAssetState.Loaded(it) }

        try {
            val bytes = context.assets.open(path).use { input ->
                val buffer = ByteArray(64 * 1024)
                val output = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > CoverAssetPolicy.MAX_FILE_BYTES) {
                        return@withContext CoverAssetState.Failed("封面文件超过大小上限")
                    }
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0) {
                return@withContext CoverAssetState.Failed("封面图片无法解码")
            }
            if (width.toLong() * height.toLong() > CoverAssetPolicy.MAX_PIXELS) {
                return@withContext CoverAssetState.Failed("封面像素数超过上限")
            }

            val sample = CoverAssetPolicy.calculateInSampleSize(width, height, reqWidth, reqHeight)
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                ?: return@withContext CoverAssetState.Failed("封面图片无法解码")

            cache.put(cacheKey, bitmap)
            CoverAssetState.Loaded(bitmap)
        } catch (e: Exception) {
            CoverAssetState.Failed(e.message ?: e.javaClass.simpleName)
        }
    }
}

@Composable
fun rememberCoverAsset(
    path: String?,
    requestWidth: Int = 360,
    requestHeight: Int = 540,
): CoverAssetState {
    val context = LocalContext.current
    val state by produceState<CoverAssetState>(
        initialValue = if (path == null) CoverAssetState.None else CoverAssetState.Loading,
        key1 = path,
        key2 = requestWidth,
        key3 = requestHeight,
    ) {
        value = if (path == null) {
            CoverAssetState.None
        } else {
            CoverAssetLoader.load(context, path, requestWidth, requestHeight)
        }
    }
    return state
}
