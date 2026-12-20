# 第三方声明与致谢

AG Store 自身按 [GPL-3.0-or-later](LICENSE) 发布。感谢以下开源组件、公开数据源和搜索来源。它们不由本项目版权所有人拥有，适用的许可证或服务条款以各项目为准。

## 随应用使用的开源依赖

| 组件 | 版本 | 许可证 |
|---|---|---|
| [Kotlin](https://kotlinlang.org/) | 2.5.0 | Apache-2.0 |
| [AndroidX Core KTX](https://developer.android.com/kotlin/ktx) | 1.17.0 | Apache-2.0 |
| [AndroidX Activity Compose](https://developer.android.com/jetpack/androidx/releases/activity) | 1.10.1 | Apache-2.0 |
| [AndroidX Lifecycle](https://developer.android.com/jetpack/androidx/releases/lifecycle) | 2.9.4 | Apache-2.0 |
| [AndroidX Navigation Compose](https://developer.android.com/jetpack/androidx/releases/navigation) | 2.9.8 | Apache-2.0 |
| [Jetpack Compose（BOM）](https://developer.android.com/jetpack/compose) | 2026.12.00 | Apache-2.0 |
| [Compose Material 3](https://developer.android.com/jetpack/androidx/releases/compose-material3) | BOM 管理 | Apache-2.0 |
| [Compose Material Icons Core](https://developer.android.com/reference/kotlin/androidx/compose/material/icons/package-summary) | BOM 管理 | Apache-2.0 |
| [kotlinx.serialization JSON](https://github.com/Kotlin/kotlinx.serialization) | 1.9.0 | Apache-2.0 |
| [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) | 由依赖解析确定 | Apache-2.0 |
| [Coil 3](https://github.com/coil-kt/coil)（coil-compose、coil-network-okhttp） | 3.7.0 | Apache-2.0 |
| [OkHttp](https://github.com/square/okhttp) / [Okio](https://github.com/square/okio)（Coil 网络实现依赖） | 由依赖解析确定 | Apache-2.0 |
| [AndroidX WorkManager](https://developer.android.com/jetpack/androidx/releases/work) | 2.10.0 | Apache-2.0 |
| [JUnit 4](https://github.com/junit-team/junit4)（仅测试） | 4.13.2 | EPL-1.0 |

## 构建工具

| 工具 | 版本 | 许可证 |
|---|---|---|
| [Android Gradle Plugin](https://developer.android.com/build/releases/gradle-plugin) | 9.2.1 | Apache-2.0 |
| [Gradle Wrapper](https://github.com/gradle/gradle) | 9.4.1 | Apache-2.0 |
| [Kotlin Gradle Plugin / Compose Compiler Plugin](https://kotlinlang.org/) | 2.5.0 | Apache-2.0 |

## 专有或受单独条款约束的组件

- **[Google ML Kit Translate](https://developers.google.com/ml-kit/language/translation) 17.0.3**：用于可选的离线简介翻译。它受 [Google ML Kit 条款](https://developers.google.com/ml-kit/terms)约束，不是 Apache-2.0 或 GPL 组件。
- **Android SDK、Build-Tools、JDK**：由开发环境提供，不随本仓库源码再分发。

## 搭配使用的开源应用

| 项目 | 用途 | 许可证 | 说明 |
|---|---|---|---|
| [云析（YunX）](https://github.com/CYQawa/YunX) | 解析并打开网盘分享链接 | AGPL-3.0 | 本仓库不包含云析代码。AG Store 只通过 Android Intent、系统分享和复制链接与其衔接。 |

## 数据与搜索来源

以下项目或服务作为公开数据源、搜索源或资源入口使用。应用只请求用户启用的来源；本仓库随应用发布的内容不包含它们返回的封面、简介或资源内容。测试夹具只保留解析测试所需的公开标识、标题和域名等结构样例。

| 来源 | 用途 | 地址 / 项目 | 说明 |
|---|---|---|---|
| [VNDB](https://vndb.org) | 作品资料 | <https://vndb.org> | 公开资料与 API |
| [鲲 Galgame](https://www.kungal.com) | 作品搜索与资源入口 | 服务 <https://www.kungal.com>；开源服务端 [KunMoe/kun-galgame-forum](https://github.com/KunMoe/kun-galgame-forum)（AGPL-3.0） | 应用调用公开 API，未打包其代码 |
| [LetMoe](https://www.letmoe.com) | 作品与资源入口 | <https://www.letmoe.com> | 公开接口 |
| [NextMoe 未萌](https://www.nextmoe.com) | 作品资料 | 服务 <https://www.nextmoe.com>；文档 <https://developer.nextmoe.dev/docs/v2> | 公开 API v2 |
| [SearchGal](https://searchgal.top/) | 聚合搜索 | 服务 <https://searchgal.top/>；上游 [Moe-Sakura/SearchGal](https://github.com/Moe-Sakura/SearchGal)（AGPL-3.0） | 应用只调用公开接口，未打包其代码 |
| [Gal 领域](https://galgame.zone) | 资源页入口 | <https://galgame.zone> | 公开页面 |
| [itch.io](https://itch.io) | 官方商店 / 同人游戏入口 | <https://itch.io> | 公开页面 |
| [Google Play](https://play.google.com) | 实验性商店入口 | <https://play.google.com> | 内置规则默认禁用 |
| [GitHub Releases API](https://docs.github.com/en/rest/releases) | Release 与下载资源 | <https://docs.github.com/en/rest/releases> | 仅在启用 GitHub Release 类型规则时使用 |

## 翻译服务

简介翻译优先使用端上的 Google ML Kit 离线模型；模型不可用或翻译失败时，会回退到在线服务。在线翻译会把待翻译文本发送给对应服务。

- [Google Translate](https://translate.google.com/)：用于在线翻译兜底。
- [Microsoft Translator（Bing）](https://www.microsoft.com/translator/)：用于在线翻译兜底。

这两个在线服务不是开源组件，受各自服务条款约束。

上述数据源、搜索源、接口、名称与返回的数据不属于本仓库，也不由本项目的 GPL 许可覆盖；使用时应遵守对应服务的条款和限流要求。

本仓库不包含游戏本体、封面图片、截图、网盘分享链接、提取码或解压密码。测试夹具是脱敏样例。

具体依赖版本以 `gradle/libs.versions.toml` 和构建解析结果为准。各依赖的完整许可证文本可在其发布工程或 Maven 元数据中找到。
