# 贡献指南

感谢愿意改进 AG Store。提交 Issue 或 Pull Request 前，请先阅读本文件。

## 开始之前

- 参与社区即表示同意遵守 [贡献者公约](CODE_OF_CONDUCT.md)。
- 安全问题请不要公开提交 Issue，按 [安全政策](SECURITY.md) 私下报告。
- 先搜索已有 Issue 与 Pull Request，避免重复。
- 一个 Pull Request 尽量只解决一个问题，便于审查和回退。

## 可以贡献什么

- 构建、测试与文档改进；
- 新的公开来源规则或来源解析修复；
- 搜索结果合并、获取入口分组、封面加载和界面体验改进；
- 不依赖账号、支付、验证码或访问控制绕过的功能。

## 不要提交什么

- 真实 API 密钥、账号、Cookie、访问令牌或 `local.properties`；
- 真实的网盘分享链接、提取码、解压密码或在线资源页面抓取结果；
- 游戏本体、封面图、截图、字体、音乐等第三方内容；
- 生成物：`build/`、`app/build/`、`.gradle/`、`.kotlin/`、APK、临时日志或 IDE 配置。

测试需要外部接口返回结构时，请使用脱敏样例：保留字段结构、数量和平台组合，把链接、提取码、密码、用户名和封面地址替换为示例值。

## 开发环境

- JDK 17 或更高版本（CI 使用 JDK 21）；
- Android SDK Platform 37.1 与 Build-Tools 36.0.0 或更新；
- Android Studio（可选）或命令行 Gradle Wrapper。

如果使用 Android Studio，它会生成 `local.properties`；命令行构建也可以由 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT` 提供 SDK 路径。

## 构建与测试

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

Windows 使用 `gradlew.bat`。调试 APK 输出在 `app/build/outputs/apk/debug/`。

开发或修复时可以先运行相关测试类，例如：

```bash
./gradlew :app:testDebugUnitTest \
  --tests "com.galgame.store.data.search.SearchMergeIdentityTest" \
  --tests "com.galgame.store.data.kun.KunRealFixtureTest"
```

## 代码与文档约定

- 使用 Kotlin 官方代码风格，保持 Compose 状态提升和生命周期清晰。
- 改行为时补测试；不要在测试里依赖真实网络资源。
- 平台标签只用于展示，不能据此丢弃分享入口。
- 元数据来源与下载来源的能力分开声明。
- 获取入口必须继续按来源站点保留，不能把同一来源的入口摊平而丢掉来源标签。
- 规则仓库只接受声明式 JSON；不要加入执行第三方代码、脚本或插件的路径。
- 面向用户的变更需要更新 `CHANGELOG.md`，必要时更新 `README.md` 或 `docs/ARCHITECTURE.md`。
- 不要记录用户数据或密钥；日志中的示例链接必须是 `example.invalid` 一类的域名。

## Pull Request

PR 描述请包含：

1. 改了什么、为什么；
2. 影响到的模块或用户行为；
3. 运行过的测试命令；
4. 没有在真机、特定 Android 版本或特定来源上验证的部分。

项目不要求 CLA。贡献的代码按仓库的 [GPL-3.0-or-later](LICENSE) 许可发布；你应有权提交该代码，并保留必要的外部版权声明。
