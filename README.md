# AG Store

AG Store 是一个原生 Android 的 Galgame 作品发现与来源入口管理应用，使用 Kotlin、Jetpack Compose 和 Material 3 构建。应用以**作品**为单位组织搜索结果，同一个作品的多个公开来源会合并成一条结果，详情页的「获取」弹层再按来源站点列出入口。

应用不托管或分发游戏文件，只展示第三方公开页面、公开接口返回的来源入口。运行时出现的标题、封面、简介和其他数据来自对应来源；本仓库随应用发布的内容不包含这些资产，测试夹具只保留验证解析所需的最小结构样例，不包含封面图片、真实分享链接或原样抓取的正文。

当前版本：`1.1.0`（versionCode 16）。变更记录见 [CHANGELOG.md](CHANGELOG.md)。

## 推荐搭配：云析

建议搭配 [云析（YunX）](https://github.com/CYQawa/YunX/releases) 获得最佳使用体验。AG Store 负责发现作品并整理来源入口；点击网盘入口后，会优先唤起云析解析分享链接和提取码，必要时回退到系统分享或复制链接，再由云析完成后续打开或下载。

云析是独立的开源 Android 应用，采用 AGPL-3.0，不在本仓库中分发；建议使用最新版本。

## 文档

- [架构说明](docs/ARCHITECTURE.md)
- [1.1.0 发行说明](docs/releases/1.1.0.md)
- [开放源代码调研](docs/OPEN-SOURCE-RESEARCH.md)
- [贡献指南](CONTRIBUTING.md)
- [行为准则](CODE_OF_CONDUCT.md)
- [安全政策](SECURITY.md)
- [隐私说明](PRIVACY.md)
- [第三方声明](THIRD_PARTY_NOTICES.md)
- [许可证](LICENSE)

## 功能

### 搜索与作品合并

- 本地索引优先，再并行请求启用的来源；来源结果可以增量显示。
- 同一作品按 VNDB ID、规范化标题、原名和别名合并。
- 两边都有不同 VNDB ID 时永不合并；一边有 VNDB ID 时可按共享标题 / 别名合并作品资料与来源入口。
- 一个作品的多个来源入口保留在同一个结果内，搜索结果列表只显示一条作品行。
- 详情页「获取」弹层按来源站点分组，每个入口的支持信息再次显示来源名。

### 获取入口与下载

- 来源页交给系统浏览器；网盘入口交给云析（推荐）或对应外部应用；确认是文件直链的入口才进入应用内下载。
- 下载管理器提供进度、取消、重试和本地任务恢复；不会自动安装下载的 APK。
- 资源可用性默认标记为未核验，不把页面可访问误写成文件可下载。
- 规则支持来源页、网盘、文件直链和官方商店入口，平台标签只用于展示，不用于丢弃入口。

### 来源与规则

- 内置 Kun Galgame、LetMoe、NextMoe、SearchGal、VNDB、itch.io、Galzone 等规则；另保留 GitHub Release 与 Google Play（实验、默认禁用）的规则类型。具体以 `app/src/main/assets/source-rules.json` 为准。
- SearchGal 支持主实例失败时回退备用实例，逐行解析 SSE，并按站点保留入口。
- NextMoe API v2 用于作品资料、封面、会社和别名补充。
- 下载来源与资料来源使用独立规则仓库；规则是声明式 JSON，不执行第三方代码。
- 规则仓库安装会校验结构、能力分类、单层路径、SHA-256 和版本。
- 用户可导入 HTTPS 规则仓库，也可停用或导出本机规则。

### 外观与性能

- 应用内可切换跟随系统 / 浅色 / 深色、2021 经典 / 2025 灵动两套 Material 3 调色、Android 12+ 动态取色和弹簧 / 标准动效。
- 封面由 Coil 3 按目标尺寸加载、缓存和预取；远程封面失败时保留文字占位。
- 首页主视觉轮播把 Pager 状态读取放在绘制阶段，避免翻页时整页重组。
- 离线可用的外观设置页和 Expressive 组件展示页。

## 仓库边界

- 本仓库不包含游戏本体、封面图片、截图、网盘分享链接、提取码、解压密码或在线资源页面的抓取结果。
- 涉及网盘分享、提取码、密码、用户名和封面的测试夹具已脱敏；公开来源的域名、作品名称和编号等结构字段可能保留，用于解析测试。
- 本仓库不包含真实账号、Cookie、API 密钥、个人访问令牌或本地配置文件。
- 应用不绕过登录、验证码或付费步骤；网页、网盘页和官方商店页不会被当成文件直链。
- 第三方来源服务有自己的条款和隐私政策；使用时应遵守对应服务的要求。

## 构建

需要：

- JDK 17 或更高版本（CI 使用 JDK 21）；
- Android SDK Platform 37.1；
- Android SDK Build-Tools 36.0.0 或更新；
- 可访问 Gradle 与 Maven 依赖仓库的网络。

```bash
git clone https://github.com/Elysia11451/AGStore.git
cd AGStore

./gradlew :app:testDebugUnitTest   # JVM 单元测试
./gradlew :app:assembleDebug       # Debug APK
```

Windows 使用 `gradlew.bat`。调试 APK 输出在 `app/build/outputs/apk/debug/`。

Android Studio 会自动生成本地的 `local.properties`；命令行构建也可以由 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT` 提供 SDK 路径。不要提交 `local.properties`、签名文件、构建产物或 IDE 配置。

应用使用 `compileSdk = 37`（minor 1）、`targetSdk = 36`、`minSdk = 24`。

## 项目结构

```text
app/src/main/
  assets/source-rules.json              # 内置声明式来源规则
  assets/source-repository/             # 下载 / 资料规则仓库
  java/com/galgame/store/
    data/
      appearance/                       # 外观设置持久化
      catalog/                          # 发现目录
      cloud/                            # 网盘与云析（YunX）深链
      download/                         # 下载、校验与任务恢复
      kun/                              # 鲲 Galgame 来源
      nextmoe/                          # NextMoe 资料
      resources/                        # 资源模型与来源聚合
      rules/                            # 规则模型、校验与导入导出
      search/                           # 规则执行、解析与作品合并
      searchgal/                        # SearchGal 聚合
      sources/                          # 能力、来源分类与平台提示
      vndb/                             # VNDB 资料与缓存
    ui/                                 # Compose 界面、路由与主题
  test/                                 # JVM 单元测试
docs/                                   # 架构、调研与发行说明
```

## 贡献与安全

欢迎提交 Issue 和 Pull Request。开始前请阅读 [贡献指南](CONTRIBUTING.md) 与 [行为准则](CODE_OF_CONDUCT.md)。请不要提交真实网盘链接、提取码、密码、封面图片或内部抓取结果。

安全问题请按 [安全政策](SECURITY.md) 私下报告；不要把它发到公开 Issue。

## 致谢

感谢以下开源软件、公开数据源和搜索来源。完整的版本、许可证和来源说明见 [第三方声明](THIRD_PARTY_NOTICES.md)。

### 开源软件与工具

- [Kotlin](https://kotlinlang.org/)、[Jetpack Compose](https://developer.android.com/compose)、[Compose Material 3](https://developer.android.com/jetpack/androidx/releases/compose-material3)、[AndroidX](https://developer.android.com/jetpack/androidx)（Core KTX、Activity、Lifecycle、Navigation、WorkManager）
- [Coil 3](https://github.com/coil-kt/coil) 与 [OkHttp](https://github.com/square/okhttp) / [Okio](https://github.com/square/okio)，用于封面加载和网络请求
- [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization)，用于 JSON 解析
- [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines)，用于协程和异步任务
- [JUnit 4](https://github.com/junit-team/junit4)，用于单元测试
- [Gradle](https://github.com/gradle/gradle) 与 [Android Gradle Plugin](https://developer.android.com/build/releases/gradle-plugin)，用于构建
- [云析（YunX）](https://github.com/CYQawa/YunX)（AGPL-3.0），作为网盘解析的独立搭配应用；本仓库通过 Android Intent 与其互操作，不包含其代码

设计与实现调研还参考了 [GalAether](https://github.com/NZNMC/GalAether)、[GalNook](https://github.com/Xiao-youyu/GalNook)、[YukiHub](https://github.com/xm486/YukiHub)、[TouchGal](https://github.com/KunMoe/kun-touchgal-next)、[ImageToolbox](https://github.com/T8RIN/ImageToolbox)、[ColorBlendr](https://github.com/Mahmud0808/ColorBlendr)、[PixelPlayer](https://github.com/PixelPlayerHQ/PixelPlayer)、[Tomato](https://github.com/nsh07/Tomato)、[Rhythm](https://github.com/cromaguy/Rhythm)、[Now in Android](https://github.com/android/nowinandroid) 和 [Material Color Utilities](https://github.com/material-foundation/material-color-utilities) 等开源项目；当前仓库没有包含这些项目的代码，完整调研记录见 [开放源代码调研](docs/OPEN-SOURCE-RESEARCH.md)。

### 数据源与搜索源

- [VNDB](https://vndb.org) — 作品资料与搜索
- [鲲 Galgame](https://www.kungal.com) — 作品与资源入口；其开源服务端项目 [kun-galgame-forum](https://github.com/KunMoe/kun-galgame-forum)（AGPL-3.0）也值得致谢
- [LetMoe](https://www.letmoe.com) — 作品与资源入口
- [NextMoe 未萌](https://www.nextmoe.com) — 作品资料；接口文档见 [NextMoe API v2](https://developer.nextmoe.dev/docs/v2)
- [SearchGal](https://searchgal.top/) — 聚合搜索；上游项目 [SearchGal](https://github.com/Moe-Sakura/SearchGal)（AGPL-3.0）
- [Gal 领域](https://galgame.zone) — 资源页入口
- [itch.io](https://itch.io) — 官方商店与同人游戏入口
- [Google Play](https://play.google.com) — 实验性商店入口，默认禁用
- [GitHub Releases API](https://docs.github.com/en/rest/releases) — 仅在用户启用 GitHub Release 类型规则时使用

### 翻译服务

- [Google ML Kit 翻译](https://developers.google.com/ml-kit/language/translation) — 可选的离线简介翻译，受独立条款约束
- [Google Translate](https://translate.google.com/) 与 [Microsoft Translator](https://www.microsoft.com/translator/) — 离线模型不可用或翻译失败时的在线兜底

外部来源返回的数据、名称和链接归各自来源所有，本仓库不包含这些内容。

## 许可证

AG Store 以 **GPL-3.0-or-later** 发布。完整许可证文本见 [LICENSE](LICENSE)，版权与免责声明见 [NOTICE](NOTICE)。第三方依赖、构建工具和外部来源的许可或条款见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
