package com.galgame.store.data.repository

import com.galgame.store.data.rules.RuleValidation
import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.rules.SourceRuleFile
import com.galgame.store.data.rules.SourceRuleJson
import com.galgame.store.data.rules.SourceRuleValidator
import com.galgame.store.data.sources.ProviderCapability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/** 仓库网络访问的最小接口；测试用假实现，生产用 [UrlConnectionRepositoryHttp]。 */
interface RepositoryHttp {
    suspend fun get(url: String): String
}

/** 仓库 HTTP：只允许 HTTPS，限制超时与响应大小；非 2xx 直接失败。 */
class UrlConnectionRepositoryHttp(
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 15_000,
    private val maxBytes: Int = 512 * 1024,
    private val userAgent: String = "AGStore-Android/0.9 (rule repository)",
) : RepositoryHttp {
    override suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://", ignoreCase = true)) {
            throw IOException("规则仓库必须使用 HTTPS。")
        }
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "application/json,text/plain,*/*")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("规则仓库返回 HTTP " + code + "。")
            connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) throw IOException("规则仓库响应超过大小上限。")
                    output.write(buffer, 0, read)
                }
                output.toString("UTF-8")
            }
        } finally {
            connection.disconnect()
        }
    }
}

/**
 * 规则仓库管理器：检查、安装、更新、卸载声明式 JSON 规则包。
 *
 * 安全边界（对应需求书第七、八节）：
 * - 只接受声明式 JSON（[SourceRuleFile]），不执行任何第三方代码；
 * - 包路径必须是单层文件名，禁止目录穿越；
 * - SHA-256 必须与索引一致，内容哈希不符直接拒绝；
 * - 下载来源包必须声明 DOWNLOAD，资料来源包必须声明 METADATA 且不能是 DOWNLOAD；
 * - 安装前跑完整 [SourceRuleValidator]；失败不覆盖已安装版本；
 * - 写入用临时文件 + rename，失败保留旧包。
 *
 * 两类仓库使用独立目录：filesDir/r6-repo/{download-sources,metadata-sources}/。
 */
class RuleRepositoryManager(
    private val stateFile: File,
    private val installedDir: File,
    private val assetReader: (String) -> String?,
    private val http: RepositoryHttp,
    private val appVersionCode: Int,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        encodeDefaults = true
    }

    private val filePattern = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,95}\\.json$")
    private val shaPattern = Regex("^[a-fA-F0-9]{64}$")
    private val idPattern = Regex("^[a-z0-9][a-z0-9._-]{1,63}$")

    @Volatile
    private var state: RepositoryState = loadState()

    @Synchronized
    fun state(): RepositoryState = state

    @Synchronized
    fun setRepositoryUrl(channel: RuleChannel, url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isNotEmpty() && !trimmed.startsWith("https://", ignoreCase = true)) {
            return "仓库地址必须以 https:// 开头。"
        }
        if (trimmed.isNotEmpty() && !trimmed.endsWith(".json", ignoreCase = true)) {
            return "请填写该分类的 index.json 完整地址。"
        }
        state = state.copy(
            repositoryUrls = state.repositoryUrls + (channel.name to trimmed),
        )
        saveState()
        return null
    }

    @Synchronized
    fun repositoryUrl(channel: RuleChannel): String = state.repositoryUrls[channel.name].orEmpty()

    /**
     * 检查某个分类的仓库索引。未配置自定义 URL 时读取 APK 内置仓库，
     * 因此离线也有可用的「安装/更新」闭环，不伪造远程更新。
     */
    suspend fun check(channel: RuleChannel): RepositoryCheck {
        val customUrl = repositoryUrl(channel)
        val text: String
        val fromBuiltIn: Boolean
        try {
            if (customUrl.isBlank()) {
                fromBuiltIn = true
                val assetPath = "source-repository/" + channel.directoryName + "/index.json"
                text = assetReader(assetPath)
                    ?: return RepositoryCheck.Failed("内置仓库缺少 " + assetPath + "。")
            } else {
                fromBuiltIn = false
                text = withContext(Dispatchers.IO) { http.get(customUrl) }
            }
        } catch (e: Exception) {
            return RepositoryCheck.Failed("读取规则仓库失败：" + (e.message ?: "未知错误"))
        }
        val index = try {
            json.decodeFromString(RepositoryIndex.serializer(), text)
        } catch (e: Exception) {
            return RepositoryCheck.Failed("仓库索引不是合法 JSON：" + (e.message ?: "格式错误"))
        }
        val problem = validateIndex(index, channel)
        if (problem != null) return RepositoryCheck.Failed(problem)
        state = state.copy(
            lastCheckedAtMillis = now(),
            lastRepositoryName = index.repository,
        )
        saveState()
        return RepositoryCheck.Ready(index, index.rules, fromBuiltIn)
    }

    /**
     * 安装/更新一条规则包。索引 URL 使用当前分类配置；内置仓库从 assets 读取。
     */
    suspend fun install(channel: RuleChannel, entry: RepositoryEntry): PackageInstall {
        val problem = validateEntry(entry, channel)
        if (problem != null) return PackageInstall.Rejected(problem)
        if (entry.minAppVersionCode > appVersionCode) {
            return PackageInstall.Rejected("该规则包要求 versionCode " + entry.minAppVersionCode +
                "，当前应用是 " + appVersionCode + "，请先更新 AG Store。")
        }
        val installed = state.installed.firstOrNull { it.id == entry.id }
        if (installed != null && installed.version > entry.version) {
            return PackageInstall.Rejected("已安装版本 v" + installed.version + " 高于仓库版本 v" +
                entry.version + "，不执行降级。")
        }
        val customUrl = repositoryUrl(channel)
        val text = try {
            if (customUrl.isBlank()) {
                assetReader("source-repository/" + channel.directoryName + "/" + entry.file)
                    ?: return PackageInstall.Rejected("内置仓库缺少包文件 " + entry.file + "。")
            } else {
                withContext(Dispatchers.IO) { http.get(packageUrl(customUrl, entry.file)) }
            }
        } catch (e: Exception) {
            return PackageInstall.Rejected("下载规则包失败：" + (e.message ?: "未知错误"))
        }
        if (text.length > 512 * 1024) return PackageInstall.Rejected("规则包超过 512 KiB 上限。")
        val digest = sha256(text.toByteArray(Charsets.UTF_8))
        if (!digest.equals(entry.sha256, ignoreCase = true)) {
            return PackageInstall.Rejected("规则包 SHA-256 与索引不一致，已拒绝安装。")
        }
        val file = try {
            SourceRuleJson.decode(text)
        } catch (e: Exception) {
            return PackageInstall.Rejected("规则包 JSON 无法解析：" + (e.message ?: "格式错误"))
        }
        when (val validation = SourceRuleValidator.validate(file)) {
            is RuleValidation.Invalid -> return PackageInstall.Rejected("规则包校验失败：" + validation.message)
            is RuleValidation.Valid -> Unit
        }
        if (file.rules.size != 1) {
            return PackageInstall.Rejected("规则包必须且只能包含 1 条规则（当前 " + file.rules.size + " 条）。")
        }
        val rule = file.rules.single()
        if (rule.id != entry.id) return PackageInstall.Rejected("规则 id 与索引不一致。")
        if (rule.version != entry.version) return PackageInstall.Rejected("规则版本与索引不一致。")
        val channelProblem = validateChannel(rule, channel)
        if (channelProblem != null) return PackageInstall.Rejected(channelProblem)

        val target = File(File(installedDir, channel.directoryName), entry.file)
        val written = writeAtomic(target, text)
        if (!written) return PackageInstall.Rejected("写入规则包失败，已保留旧版本。")
        val pkg = InstalledPackage(
            id = entry.id,
            channel = channel,
            version = entry.version,
            sha256 = digest,
            installedAtMillis = now(),
            sourceIndexUrl = customUrl,
            fileName = entry.file,
            name = entry.name,
        )
        state = state.copy(
            installed = state.installed.filterNot { it.id == entry.id && it.channel == channel } + pkg,
        )
        saveState()
        return PackageInstall.Installed(entry, pkg)
    }

    @Synchronized
    fun uninstall(channel: RuleChannel, id: String): Boolean {
        val pkg = state.installed.firstOrNull { it.id == id && it.channel == channel } ?: return false
        val target = File(File(installedDir, channel.directoryName), pkg.fileName)
        if (target.isFile && !target.delete()) return false
        state = state.copy(
            installed = state.installed.filterNot { it.id == id && it.channel == channel },
        )
        saveState()
        return true
    }

    @Synchronized
    fun installed(channel: RuleChannel): List<InstalledPackage> =
        state.installed.filter { it.channel == channel }.sortedBy { it.id }

    @Synchronized
    fun installedVersion(channel: RuleChannel, id: String): Int? =
        state.installed.firstOrNull { it.channel == channel && it.id == id }?.version

    /** 读取已安装规则；损坏/校验失败的包被忽略，不拖垮其余来源。 */
    @Synchronized
    fun installedRules(): List<SourceRule> {
        val rules = mutableListOf<SourceRule>()
        for (channel in RuleChannel.entries) {
            state.installed.filter { it.channel == channel }.forEach { pkg ->
                val file = File(File(installedDir, channel.directoryName), pkg.fileName)
                if (!file.isFile) return@forEach
                val text = runCatching { file.readText() }.getOrNull() ?: return@forEach
                val decoded = runCatching { SourceRuleJson.decode(text) }.getOrNull() ?: return@forEach
                if (SourceRuleValidator.validate(decoded) is RuleValidation.Invalid) return@forEach
                decoded.rules
                    .filter { validateChannel(it, channel) == null }
                    .forEach(rules::add)
            }
        }
        return rules
    }

    /** 仓库中比已安装版本新的条目。 */
    fun pendingUpdates(channel: RuleChannel, entries: List<RepositoryEntry>): List<RepositoryEntry> =
        entries.filter { entry ->
            val current = installedVersion(channel, entry.id)
            current == null || entry.version > current
        }

    private fun validateIndex(index: RepositoryIndex, channel: RuleChannel): String? {
        if (index.schemaVersion != 1) return "不支持的仓库索引 schemaVersion=" + index.schemaVersion
        if (index.category != channel) {
            return "索引分类是 " + index.category.displayName + "，当前管理的是 " + channel.displayName +
                "；两类来源不能混用。"
        }
        if (index.repository.isBlank()) return "仓库索引缺少 repository 名称。"
        if (index.rules.size > 100) return "仓库规则数量超过上限 100。"
        val seen = HashSet<String>()
        index.rules.forEach { entry ->
            if (!seen.add(entry.id)) return "仓库索引中规则 id 重复：" + entry.id
            validateEntry(entry, channel)?.let { return it }
        }
        return null
    }

    private fun validateEntry(entry: RepositoryEntry, channel: RuleChannel): String? {
        if (!idPattern.matches(entry.id)) return "规则 id 无效：" + entry.id
        if (entry.version <= 0) return "规则 " + entry.id + " 的 version 必须大于 0。"
        if (!filePattern.matches(entry.file) || entry.file.contains("..")) {
            return "规则 " + entry.id + " 的包路径不安全（只允许单层 .json 文件名）。"
        }
        if (!shaPattern.matches(entry.sha256)) return "规则 " + entry.id + " 的 sha256 格式无效。"
        when (channel) {
            RuleChannel.DOWNLOAD -> if (ProviderCapability.DOWNLOAD !in entry.capabilities) {
                return "规则 " + entry.id + " 放在下载来源仓库里，却没有声明 download 能力。"
            }

            RuleChannel.METADATA -> {
                if (ProviderCapability.METADATA !in entry.capabilities) {
                    return "规则 " + entry.id + " 放在资料来源仓库里，却没有声明 metadata 能力。"
                }
                if (ProviderCapability.DOWNLOAD in entry.capabilities) {
                    return "规则 " + entry.id + " 同时声明 download，不能放进资料来源仓库。"
                }
            }
        }
        return null
    }

    private fun validateChannel(rule: SourceRule, channel: RuleChannel): String? = when (channel) {
        RuleChannel.DOWNLOAD -> if (ProviderCapability.DOWNLOAD !in rule.capabilities) {
            "下载来源规则必须声明 download 能力。"
        } else {
            if (rule.sourceKind == null) "下载来源规则缺少 sourceKind。" else null
        }

        RuleChannel.METADATA -> when {
            ProviderCapability.METADATA !in rule.capabilities -> "资料来源规则必须声明 metadata 能力。"
            ProviderCapability.DOWNLOAD in rule.capabilities -> "资料来源规则不能声明 download 能力。"
            else -> null
        }
    }

    private fun packageUrl(indexUrl: String, file: String): String =
        indexUrl.substringBeforeLast('/') + "/" + file

    private fun loadState(): RepositoryState {
        if (!stateFile.isFile) return RepositoryState()
        return runCatching {
            json.decodeFromString(RepositoryState.serializer(), stateFile.readText())
        }.getOrDefault(RepositoryState())
    }

    @Synchronized
    private fun saveState() {
        runCatching {
            stateFile.parentFile?.mkdirs()
            val text = json.encodeToString(RepositoryState.serializer(), state)
            val temp = File(stateFile.path + ".tmp")
            temp.writeText(text)
            if (stateFile.exists()) stateFile.delete()
            if (!temp.renameTo(stateFile)) {
                stateFile.writeText(text)
                temp.delete()
            }
        }
    }

    private fun writeAtomic(target: File, text: String): Boolean = runCatching {
        target.parentFile?.mkdirs()
        val temp = File(target.path + ".tmp")
        temp.writeText(text)
        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) {
            target.writeText(text)
            temp.delete()
        }
        true
    }.getOrDefault(false)

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun normalizeId(raw: String): String = raw.trim().lowercase(Locale.ROOT)
}
