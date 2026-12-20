# 架构说明

版本：1.1.0

## 总览

AG Store 是原生 Android 应用，使用 Kotlin、Jetpack Compose、Material 3 和 Navigation Compose。数据层围绕一个统一的 `SearchWork` 工作身份和多种来源规则展开；界面层提供搜索、详情、获取入口、下载、收藏、规则仓库和外观设置。

应用搜索的最小单位是**作品**，不是某一个资源站。一个作品可以持有多个 `ResourceRecord`；每个记录保留自己的来源站点和入口信息。

## 主要模块

### 来源规则与执行

- `data/rules/`：`SourceRule` 声明来源类型、搜索地址、字段映射、访问方式、超时、结果上限、能力与校验状态。
- `data/search/`：`SourceRuleExecutor` 按规则类型分发请求，解析 JSON / HTML，并转换为 `SearchWork` 和 `ResourceRecord`。
- 支持的规则类型包括 `public_json`、`public_html`、`github_releases`、`official_store`、`kun_api`、`nextmoe_api` 和 `searchgal_api`。
- 规则仓库分为下载来源与资料来源，使用 `index.json` 和分类规则包；安装时校验单层路径、结构、SHA-256、能力和版本。
- 规则是声明式 JSON；应用不会加载来源站的 JavaScript，也不会执行规则包中的代码。

### 具体来源

- `data/kun/`：鲲 Galgame 公开 API，支持搜索、作品详情、资源帖与匿名下载链接解析。
- `data/nextmoe/`：NextMoe API v2 作品资料。
- `data/searchgal/`：SearchGal 聚合搜索，处理 SSE 行协议并保留每个站点入口。
- `data/vndb/`：VNDB 作品资料与本地缓存。
- `data/resources/`、`data/sources/`：资源模型、来源能力、URL 分类和来源聚合。
- `data/cloud/`：网盘与云析（YunX）深链衔接。
- `data/download/`：应用内文件下载、任务状态、取消、重试与 APK 校验。

### 统一模型

- `SearchWork` 表示一个作品身份，包含标题、别名、资料、年龄适宜性和资源列表。
- `ResourceRecord` 表示一个具体入口，包含来源站点、资源帖、页面地址、访问类型（来源页、网盘、文件直链或官方商店）、可用性、年龄适宜性和轮询信息。
- `sourceSiteId` / `sourceSiteName` 保留资源站点；`effectiveSiteId` / `effectivePostId` 用于聚合。
- 两级获取结构为：作品 → 来源站点 → 资源帖 → 具体入口。`DownloadSourceBuilder` 负责把扁平记录聚合成这一结构。

### 搜索与作品身份

- 搜索先读本地 `WorkSearchIndex`，再并行请求启用规则；各来源的返回可以增量显示。
- `SearchMerge.merge` 的 1.1.0 身份规则：
  - 两边都有明确 VNDB ID 时，只有 ID 相同才合并；不同 ID 永不因标题相似合并；
  - 一边有 VNDB ID、另一边没有时，共享规范化标题 / 原名 / 别名键可以合并；
  - 两边都没有 VNDB ID 时，共享标题 / 原名 / 别名键可以合并；
  - 已建立的 canonical ID 优先保留，避免收藏失联。
- `WorkMatcher` 负责更进一步的来源匹配、人工确认与拒绝，匹配关系保存在本机目录中。
- 搜索页只展示作品行；所有来源入口进入详情页的「获取」弹层。

### 目录、缓存与索引

- `data/catalog/`：发现目录持久化。
- `data/matcher/`、`data/search/`：人工匹配与本地搜索索引。
- `data/vndb/` 与 `data/nextmoe/`：远程资料缓存，含 TTL 和失败降级。
- `data/sync/`：WorkManager 后台增量同步。

### 界面与外观

- `ui/`：导航、ViewModel、首页、详情、收藏、下载、规则、设置等界面。
- `ui/theme/`：Material 3 配色、动态取色、Expressive 形状、字体和动效。
- `data/appearance/`：明暗模式、调色、动态取色和弹簧开关的本地持久化。
- 封面由 Coil 3 按目标尺寸加载；远程封面失败时回退文字占位，不伪造封面。

### 本地数据与网络

- 应用不接入账号、广告或分析 SDK。
- 收藏、目录、搜索索引、匹配关系、外观设置和下载任务保存在本机。
- 来源规则可内置于 APK，也可由用户导入 HTTPS 规则仓库；规则仓库只包含声明式 JSON。

## 维持这些约束

1. 平台标签只用于展示，不能据此丢弃分享入口。
2. 资料能力与下载能力分开声明；资料源不能冒充下载来源。
3. 同一来源的入口要保留来源站点名；搜索结果合并后不能丢失 `sourceSiteName`。
4. 只有明确识别的文件直链才进入应用内下载；普通页面、网盘页和官方商店页走对应的外部处理。
5. 不执行验证码、登录或付费步骤，不把页面可访问误判为文件可下载。
6. 规则解析与下载路径必须防路径穿越、URL 方案绕过和越界写入。
7. 搜索结果页一个作品一条；获取入口全部保留在详情弹层中。

## 相关文档

- [贡献指南](../CONTRIBUTING.md)
- [安全政策](../SECURITY.md)
- [隐私说明](../PRIVACY.md)
- [1.1.0 发行说明](releases/1.1.0.md)
- [开放源代码调研](OPEN-SOURCE-RESEARCH.md)
