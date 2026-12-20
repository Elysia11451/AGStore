package com.galgame.store.data.vndb

/** VNDB 提供者：校验 ID 后调用 [VndbApi]，空结果转成明确的「ID 不存在」。 */
class VndbProvider(
    private val api: VndbApi,
) : VisualNovelMetadataProvider {

    override val id: String = "vndb"

    override val displayName: String = "VNDB"

    override suspend fun fetch(vndbId: String): VisualNovelMetadata {
        val normalized = VndbId.normalize(vndbId)
            ?: throw VndbInvalidIdException(vndbId)
        return api.fetchWork(normalized) ?: throw VndbInvalidIdException(normalized)
    }
}
