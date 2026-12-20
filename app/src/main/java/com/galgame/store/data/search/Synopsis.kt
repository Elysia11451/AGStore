package com.galgame.store.data.search

/**
 * 详情页「简介」区块的唯一数据入口。
 *
 * 边界（R6.3 的核心约束）：
 * - 简介只能来自作品级资料：VNDB 简介，或来源站点在**作品对象**上提供的介绍；
 * - 资源帖正文 / 网盘说明 / 安装教程 / 解压密码说明 / 文件列表一律不进入这里；
 * - 都没有时返回空 [Synopsis]，由界面显示「暂时没有可用的作品简介」，绝不编造。
 *
 * 这个类刻意不接受任何资源记录参数——从签名上就堵死「用资源说明填简介」的可能，
 * 也便于单测直接验证优先级。
 */
data class Synopsis(
    val text: String,
    val source: String? = null,
    val fromVndb: Boolean = false,
) {
    val available: Boolean get() = text.isNotBlank()
}

object SynopsisResolver {

    /** 空状态文案；界面与测试共用同一常量，避免两处不一致。 */
    const val EMPTY_TEXT = "暂时没有可用的作品简介"

    const val VNDB = "VNDB"

    /**
     * 优先级：VNDB 简介 > 作品级来源简介（例如鲲的作品介绍）> 空。
     * 参数里没有资源记录，资源说明不可能被当作简介。
     */
    fun resolve(
        workSummary: String?,
        workSource: String?,
        vndbDescription: String?,
    ): Synopsis {
        val fromVndb = vndbDescription?.trim().orEmpty()
        if (fromVndb.isNotEmpty()) return Synopsis(fromVndb, VNDB, fromVndb = true)
        val fromWork = workSummary?.trim().orEmpty()
        if (fromWork.isNotEmpty()) {
            return Synopsis(fromWork, workSource?.trim()?.takeIf { it.isNotEmpty() }, fromVndb = false)
        }
        return Synopsis("")
    }
}
