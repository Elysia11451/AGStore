# AG Store 开源实现调研（2026-12-20）

目标：为 AG Store（Galgame Android 资源商店）寻找可复用的开源实现，重点看
「作品资料 + 多来源资源 + 下载入口 + 商店式浏览 + 规则仓库」。

结论先写：

- **建议直接采用**：Coil 3（Apache-2.0，封面加载）；NextMoe API v2（官方开放接口，
  已作为资料源接入）；SearchGal 公开聚合接口（已接入，主/备实例可回退）。
- **建议参考、不整包合并**：GalAether、GalNook、YukiHub。它们功能最接近，但都是
  GPL-2.0 / GPL-3.0，且包含本地游戏、模拟器或引擎模块。AG Store 自身采用
  GPL-3.0-or-later，但直接并入这些项目仍会带入不相关的引擎与账号模块，需要逐项审查。
- **不建议作为主体接入**：YukiHub / RinneMobile / KireiBox / Tyranor 等本地游戏启动器；
  Aurora Store 这类依赖 Google Play 的客户端；已归档的 Kotatsu 和没有许可证的 Legado。
- **外观设计**：优先参考 **ImageToolbox**（Apache-2.0）的主题编辑器与调色预览；
  ColorBlendr、PixelPlayer、Tomato、Rhythm（GPL-3.0）只借鉴交互，不直接拷贝代码。
  1.1.0 最终采用 Compose 官方配色方案与弹簧 API，不引入额外的色板生成库。

## 一、最接近 Galgame 商店/资料库的项目

| 项目 | 语言 / 许可证 | Stars（调研时） | 与 AG Store 的关系 | 建议等级 |
|---|---|---:|---|---|
| [GalAether](https://github.com/NZNMC/GalAether) | Kotlin / GPL-2.0 | 26 | 最接近：月幕 + NextMoe 资料；真红小站 + 鲲 + SearchGal 资源；APK 直装/网盘/下载管理、动态取色、备份、法律文档 | 参考 |
| [GalNook](https://github.com/Xiao-youyu/GalNook) | Kotlin / GPL-3.0 | 258 | NextMoe API v2 客户端 + SearchGal 聚合客户端；Android/Windows 双端 | 参考 |
| [SearchGal](https://github.com/Moe-Sakura/SearchGal) | TypeScript / AGPL-3.0 | 900 | 26+ 个 Gal 资源平台的聚合搜索，SSE 流式返回；有公开实例，也支持自建 | 建议使用（只走接口） |
| [YukiHub](https://github.com/xm486/YukiHub) | Java / GPL-3.0 | 632 | 本地游戏管理/启动器；NextMoe、VNDB、Bangumi、月幕等资料刮削源；有账号、社区、引擎模块 | 参考 |
| [RinneMobile](https://github.com/Weiss-UltimateSavior/RinneMobile) | Kotlin / GPL-3.0 | 250 | YukiHub 重构版，本地游戏库 + 多引擎；有 VNDB/Bangumi 资料 | 不考虑（主题不符） |
| [KireiBox](https://github.com/Yukin0a/KireiBox) | Kotlin / GPL-3.0 | 142 | Android 视觉小说本地库/启动器，内置 KRKR、ONS 等引擎 | 不考虑（主题不符） |
| [Tyranor-Next](https://github.com/SIRENA-Core/Tyranor-Next) | Kotlin / GPL-3.0 | 1133 | 多引擎视觉小说 Android 模拟器 | 不考虑（不需要引擎） |
| [TouchGal](https://github.com/KunMoe/kun-touchgal-next) | TypeScript / AGPL-3.0 | 923 | Galgame 社区 + 下载站；有开发者 API，但主站有 Cloudflare 验证 | 考虑使用（未来来源） |
| [鲲 Galgame 论坛](https://github.com/KunMoe/kun-galgame-forum) | Go / AGPL-3.0 | 2445 | 现有鲲来源的服务端开源实现；NextMoe/未萌生态 | 已在使用 |

### 关键观察

1. **GalAether 的功能清单和 AG Store 几乎重叠**：多版本下载、网盘分享、直链、
   APK 唤起安装、下载管理、收藏、历史、搜索、备份、动态取色、NSFW 开关、法律/许可页。
   它的源码可以作为交互和下载管理参考，但它接了 Tyranor 引擎，整体 GPL-2.0，
   不适合把代码直接并入 AG Store。
2. **GalNook 的 `NextMoe.kt` 和 `SearchGal.kt` 很值得读**：里面记录了 NextMoe API v2
   的实际参数、匿名额度（约 30 次/分、1000 次/日；Bearer 密钥 60 次/分、5 万次/日）、
   以及 SearchGal 的 `POST /gal` + SSE 行协议。可直接按接口重写我们自己的客户端。
3. **SearchGal 是解决"来源不够多、同一作品来源散"的最快路径**：它一次聚合
   20+ 个资源站，包含鲲、TouchGal、真红小站、GAL 图书馆等，并有「免登录直链」等标签。
   但公开实例会变化（有的转付费、有的返回网页壳），所以要么自建，要么把服务器地址
   做成可配置，不能写死单一实例。
4. **NextMoe 比单纯爬网页更适合做资料源**：官方 API v2 提供标题、封面、评分、会社、
   标签、角色等结构化字段，但必须做缓存和限流，不能每次搜索都直接请求。
5. **GalAether 的 M3Palettes.kt 是预生成的 Material 3 色板表**，说明"按色相选官方
   色板"在社区里已有实现；但 AG Store 当前需要的 2021/2025 官方配色可以直接用
   Compose Material 3 的 `lightColorScheme()` / `expressiveLightColorScheme()`，
   不必再引入维护成本高的色表。

## 二、通用应用商店/更新器

| 项目 | 语言 / 许可证 | Stars | 可借鉴内容 | 建议等级 |
|---|---|---:|---|---|
| [Obtainium](https://github.com/ImranR98/Obtainium) | Dart / GPL-3.0 | 22814 | 从 GitHub/GitLab/F-Droid/HTML 等来源提取 APK；版本比较、更新通知、直接安装 | 参考（Flutter，不直接拷贝） |
| [Neo-Store](https://github.com/NeoApplications/Neo-Store) | Kotlin / GPL-3.0 | 5890 | Compose 商店 UI、仓库同步、安装会话、镜像管理 | 参考 |
| [Droid-ify](https://github.com/Droid-ify/client) | Kotlin / GPL-3.0 | 7935 | F-Droid 客户端、仓库管理、后台更新；项目目前暂停维护到 2026 年底 | 参考 |
| [Aurora Store](https://github.com/whyorean/AuroraStore) | Kotlin / GPL-3.0 | 3508 | 商店式浏览、安装流程 | 不考虑（强依赖 Google Play） |
| [Mihon](https://github.com/mihonapp/mihon) | Kotlin / Apache-2.0 | 26332 | 漫画源/扩展生态、来源仓库架构；Apache-2.0 许可证友好 | 考虑使用（参考源架构） |
| [Kotatsu](https://github.com/KotatsuApp/Kotatsu) | Kotlin / GPL-3.0 | 9012 | 漫画源解析；已归档 | 不考虑 |
| [Legado](https://github.com/gedoor/legado) | Kotlin / 无许可证 | 47427 | 规则 JSON、自定义来源阅读；无许可证，不能复用代码 | 不考虑（只参考规则思路） |

**结论**：AG Store 已经有自己的规则 JSON、仓库和来源管理层，不需要改造成 F-Droid
或 Obtainium 的架构。**真正值得直接采用的外部实现是 Coil**（Apache-2.0），
它正好解决本轮"封面加载慢、首页轮播切换卡顿"的问题，并且 GalAether、GalNook
也都用了 Coil。

## 三、按等级给出的建议

### A. 建议使用（可以直接落地）

1. **Coil 3.7.0**（`io.coil-kt.coil3:coil-compose` + `coil-network-okhttp`，Apache-2.0）
   - 现成能力：内存/磁盘缓存、请求去重、自动取消、按目标尺寸降采样、预取、淡入。
   - 落地：替换自研 `RemoteCoverLoader`；首页轮播和搜索列表统一用 `AsyncImage` /
    `ImageRequest`，进入首页时预取前 5 张封面，轮播切换时只加载当前和下一张。
   - 收益：首屏和二次进入明显更快，轮播不再每帧因为封面加载而掉帧。
2. **NextMoe API v2**（官方开放 API，文档 https://developer.nextmoe.dev/docs/v2）
   - 作为资料源：搜索、作品详情、别名、封面、评分、会社、标签、角色。
   - 落地：新增 `nextmoe` 资料规则/客户端，必须带本地缓存和节流；匿名额度和
     Bearer 密钥额度在文档中区分，不把密钥写进 APK。
   - 收益：比只依赖 VNDB/鲲更能补中国大陆常用译名和中文资料。
3. **SearchGal 聚合接口**（只走接口，不复制 AGPL 代码）
   - 作为可选资源源：`POST {server}/gal`，表单 `game=关键词`，逐行接收 SSE
     JSON，一个来源完成即可展示。
   - 落地：当前内置规则写入公开主实例与备用实例；后续可让用户自填。只取来源提供的
     直链、网盘或可打开页面，按平台名保留为「不同来源」，和当前合并作品后的获取入口对接。
   - 注意：公开实例可能失效、限流或转为收费；优先自建或保留多镜像回退。

### B. 考虑使用（先作为参考或后续迭代）

1. **GalAether / GalNook**：先读源码参考
   - 可参考：SearchGal 的 SSE 容错、NextMoe 客户端字段映射、下载管理中的
     断点续传/前台服务、法律与第三方许可文档结构。
   - 不直接合并：两者都是 GPL 系，且包含本地游戏/引擎模块，和 AG Store 的纯商店定位
     不同。即使 AG Store 已采用 GPL-3.0-or-later，也不建议直接吸收其中的本地游戏或
     引擎模块；如要参考具体文件，需逐项确认许可证与依赖兼容性。
2. **YukiHub**：仅参考多资料源优先级/缓存策略。它是本地游戏管理器，不是商店。
3. **Obtainium / Neo-Store / Droid-ify**：参考来源规则、仓库同步、安装会话的交互；
   不引入它们的整体框架。Obtainium 是 Flutter，不能直接进 Compose 工程。
4. **Mihon**：如果以后要做"来源扩展 APK/远程扩展仓库"，它的 Apache-2.0
   许可和扩展模型值得考虑；目前 AG Store 的 JSON 规则足够。
5. **TouchGal**：如果以后要加官方 TouchGal 来源，可申请开发者 token；当前主站
   有 Cloudflare 验证，短期不建议作为默认规则。

### C. 不建议使用

- **整体移植 GalAether / YukiHub / RinneMobile / KireiBox / Tyranor-Next**：
  会把游戏启动器/引擎/社区账号带进来，体积和许可义务都不合适。
- **Aurora Store**：依赖 Google Play 账号与接口，和 Galgame 资源商店不是同一问题。
- **Kotatsu、Legado**：前者已归档，后者没有许可证。

## 四、许可与合规提醒

- AG Store 已采用 **GPL-3.0-or-later**；完整许可证文本见仓库根目录 `LICENSE`，
  第三方依赖与外部服务的声明见 `THIRD_PARTY_NOTICES.md`。复用外部代码时仍需注意：
  - Apache-2.0 的 Coil/OkHttp/Mihon/ImageToolbox 等可以直接作为依赖使用；如果复制
    源码片段，保留其版权与 NOTICE；
  - GPL-2.0/GPL-3.0/AGPL-3.0 项目只作参考；如果要拷入源文件，必须确认许可证兼容性，
    并保留版权、来源和许可证说明；
  - 调用 SearchGal/NextMoe/TouchGal 的公开 HTTP 接口不等于把它们的代码编进 APK，
    但仍应遵守接口条款、限流和署名要求。
- 月幕 Galgame 的公共 `client_id` 明确要求非商业使用；如果 AG Store 将来变现，
  需要换成自己的凭据并重新评估。
- 公开来源的封面、简介、标签仍属于原权利方；GalAether 的免责声明、DMCA/投诉指引、
  第三方许可清单可以作为 AG Store 后续补齐法律页面的模板。

## 五、调研后的执行进展

1. 已完成：Coil 3.7.0 替换远程封面加载，按目标尺寸请求，并在首页预取推荐封面；
   首页轮播的 pager 状态改为在图形层读取，避免切换时整页重组。
2. 已完成：接入 NextMoe API v2 资料源，一次请求带齐封面、简介、会社和 refs；
   获取入口按来源分组展示。
3. 已完成：清理 GitHub 泛搜索规则和硬编码的 GitHub 同人 APK 来源。
4. 已完成：接入 SearchGal 聚合搜索。规则 `searchgal` 使用公开主实例和备用实例，
   POST 表单读取 SSE；每个站点条目清洗标题后由 `SearchMerge` 内部去重，同一作品只回
   一条 SearchWork，所有站点入口进入 resources；详情「获取」弹层按 sourceSiteName 分组。
5. 长期参考：GalNook/GalAether 的下载断点续传、法律文档、资料源优先级；
   不把 GPL 项目整体并入。

## 六、外观设计开源实现调研

目标：为 1.1.0 的外观系统（明暗模式、2021/2025 调色、动态取色、弹簧动画、外观设置页）
寻找可参考的成熟实现。Stars 为调研时的约数。

| 项目 | 许可证 | Stars | 可参考内容 | 建议 |
|---|---|---:|---|---|
| [ImageToolbox](https://github.com/T8RIN/ImageToolbox) | Apache-2.0 | 16.2k | `core/ui/theme/Theme.kt`、`ThemePreview.kt`、`lib/dynamic-theme/.../PaletteStyle.kt`、`ThemeEditorContent.kt`：动态取色、调色风格、字体/形状、实时预览 | 首选参考，也可在保留声明的前提下复用 |
| [ColorBlendr](https://github.com/Mahmud0808/ColorBlendr) | GPL-3.0 | 2.7k | `ColorPalettePreviewCard.kt` 的重叠渐变小圆预览、`MonetStyle.kt`、`ThemeEngine.kt` | 参考调色预览与多种 Monet 风格 |
| [PixelPlayer](https://github.com/PixelPlayerHQ/PixelPlayer) | GPL-3.0 | 7.1k | `PaletteStyleSettingsScreen.kt`、`ThemePreferencesRepository.kt`：调色风格设置页、实时预览、确认/取消流程 | 参考设置页交互 |
| [Tomato](https://github.com/nsh07/Tomato) | GPL-3.0 | 1.6k | `AppearanceSettings.kt`、`ColorSchemePickerListItem.kt`：M3E 外观设置、色板选择器 | 参考色板选择 |
| [Rhythm](https://github.com/cromaguy/Rhythm) | GPL-3.0 | 1.2k | `ThemeCustomizationSettingsScreen.kt`、`ExpressiveShapesSettingsScreen.kt`、`ColorSourceDialog.kt`：主题定制、Expressive 形状、颜色来源弹窗 | 参考形状与颜色来源设置 |
| [Now in Android](https://github.com/android/nowinandroid) | Apache-2.0 | 22.2k | 动态取色、设置页层级与状态管理 | 参考官方样例结构 |
| [Material Color Utilities](https://github.com/material-foundation/material-color-utilities) | Apache-2.0 | 2.3k | 官方调色算法与色调派生 | 未来需要自定义色板时再引入 |

### 1.1.0 的取舍

- 颜色来源使用 Compose 官方 `lightColorScheme()`、`darkColorScheme()` 和
  `expressiveLightColorScheme()`，不维护一张预生成色板表。
- “2021 经典”对应基础 M3 方案；“2025 灵动”浅色使用 Expressive 方案。动态取色默认
  关闭，Android 12+ 可在外观页手动开启，避免首次启动就跟随壁纸而失去品牌一致性。
- 弹簧动画通过 `MotionScheme.expressive()` / `MotionScheme.standard()` 切换，
  默认开启；外观页和“灵动页面”可实时看到颜色角色、形状和弹簧效果。
- 页面结构参考了 ImageToolbox / Tomato / Rhythm 的分组方式：主题模式、调色方案、
  动态取色、动画四块分开，调色卡片带角色色块预览。
- 当前没有拷入外观类项目的源码；若之后复用 ImageToolbox 的文件，按 Apache-2.0
  保留版权与 NOTICE；若复用 ColorBlendr 等 GPL 项目文件，保留来源和许可证并确认兼容性。
