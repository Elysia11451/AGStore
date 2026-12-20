package com.galgame.store.data

/** 下载入口被点击后的结果。 */
sealed interface LaunchResult {
    /** 已成功交给外部（浏览器 / 网盘 App / 云析）处理。 */
    data class HandedOff(val target: String) : LaunchResult

    /** 当前阶段入口尚不可用（M0 的常态）。 */
    data class NotReady(val message: String) : LaunchResult

    /** 入口配置了真实地址但打开失败。 */
    data class Failed(val message: String) : LaunchResult
}

/**
 * 下载入口的统一启动器。
 *
 * M0 只有 [PlaceholderDownloadEntryLauncher]：不联网、不解析网盘、不打开任何外部应用，
 * 只把「该入口暂不可用」的原因回传给 UI，用于验证交互与提示链路。
 */
interface DownloadEntryLauncher {
    suspend fun launch(game: Game, entry: DownloadEntry): LaunchResult
}

/** M0 占位实现。 */
class PlaceholderDownloadEntryLauncher : DownloadEntryLauncher {
    override suspend fun launch(game: Game, entry: DownloadEntry): LaunchResult =
        LaunchResult.NotReady("M0 演示：" + entry.kind.displayName + "入口尚未接入真实资源（" + game.title + "）")
}

/**
 * M1 预留：云析 / 外部 App 唤起的接口。
 *
 * 实现时应做 PackageManager 可见性检查（Android 11+ 需要 queries 声明），
 * 并在目标 App 不存在时回退到浏览器；M0 不引入任何 Intent 跳转。
 */
interface ExternalResourceLauncher {
    fun canHandle(target: String): Boolean
    suspend fun open(target: String): LaunchResult
}
