package com.galgame.store.data

/**
 * 远程索引地址的配置。
 *
 * 配置来源是构建期注入的字符串（默认空），不包含任何令牌；未配置时应用不会发起请求。
 * [problem] 只在「配置了但不能用」时有值，用于在界面上说明原因。
 */
data class RemoteIndexConfig(
    val url: String?,
    val problem: String? = null,
) {
    val isConfigured: Boolean get() = url != null

    companion object {
        private const val HTTPS_PREFIX = "https://"

        fun parse(raw: String?): RemoteIndexConfig {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) {
                // 未配置不是错误，只是不刷新。
                return RemoteIndexConfig(url = null)
            }
            if (!trimmed.startsWith(HTTPS_PREFIX, ignoreCase = true)) {
                return RemoteIndexConfig(url = null, problem = "索引地址必须使用 HTTPS：" + trimmed)
            }
            val parsed = runCatching { java.net.URI(trimmed) }.getOrNull()
            if (parsed == null || parsed.host.isNullOrBlank()) {
                return RemoteIndexConfig(url = null, problem = "索引地址格式无效：" + trimmed)
            }
            return RemoteIndexConfig(url = trimmed)
        }
    }
}
