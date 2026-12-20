package com.galgame.store.data.content

/**
 * 内容模式，参考鲲 Galgame / LetMoe 的 SFW / NSFW 双模式。
 *
 * SFW：只显示 SFW 作品与资源。
 * NSFW：显示全部；不会因为切换模式而伪造任何成人向数据。
 */
enum class ContentMode(val displayName: String) {
    SFW("SFW"),
    NSFW("NSFW");

    fun includes(isNsfw: Boolean): Boolean = this == NSFW || !isNsfw

    companion object {
        fun fromStored(value: String?): ContentMode =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: SFW
    }
}
