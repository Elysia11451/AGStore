package com.galgame.store.data.rules

import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class RuleLoadResult(
    val file: SourceRuleFile,
    val problems: List<String> = emptyList(),
)

sealed interface RuleInstallResult {
    data class Installed(val file: SourceRuleFile) : RuleInstallResult
    data class Rejected(val message: String) : RuleInstallResult
}

/**
 * 内置规则来自 assets/source-rules.json；用户导入的规则保存在 SharedPreferences。
 * 导入前必须通过结构校验；无效规则不覆盖现有规则。用户规则按 id 合并，
 * 低于内置版本的同 id 规则会被忽略。
 */
class SourceRuleStore(
    private val readBuiltIn: suspend () -> String,
    private val prefs: SharedPreferences,
    /** R6.4 规则仓库安装的包；按版本覆盖内置规则，用户手动导入仍然最优先。 */
    private val installedRules: () -> List<SourceRule> = { emptyList() },
) {
    suspend fun load(): RuleLoadResult = withContext(Dispatchers.IO) {
        val problems = mutableListOf<String>()
        val builtIn = runCatching { SourceRuleJson.decode(readBuiltIn()) }.getOrElse {
            return@withContext RuleLoadResult(SourceRuleFile(), listOf("内置规则读取失败：" + (it.message ?: "未知错误")))
        }
        val builtInValidation = SourceRuleValidator.validate(builtIn)
        if (builtInValidation is RuleValidation.Invalid) {
            problems += "内置规则校验失败：" + builtInValidation.message
        }
        val base = runCatching {
            val merged = builtIn.rules.filter { it.id.isNotBlank() }
                .associateBy { it.id }
                .toMutableMap()
            installedRules().filter { it.id.isNotBlank() }.forEach { candidate ->
                val old = merged[candidate.id]
                if (old == null || candidate.version > old.version) {
                    merged[candidate.id] = candidate
                } else if (candidate.version < old.version) {
                    problems += "仓库规则 " + candidate.id + " 版本低于已内置版本，已保留内置规则"
                }
            }
            merged.values.toList()
        }.getOrElse {
            problems += "规则仓库读取失败：" + (it.message ?: "未知错误")
            builtIn.rules.filter { rule -> rule.id.isNotBlank() }
        }
        val rawUser = prefs.getString(KEY_USER_RULES, null)
        if (rawUser.isNullOrBlank()) {
            return@withContext RuleLoadResult(SourceRuleFile(builtIn.schemaVersion, builtIn.updatedAt, builtIn.note, applyEnabled(base)), problems)
        }
        val user = runCatching { SourceRuleJson.decode(rawUser) }.getOrElse {
            problems += "用户规则不是合法 JSON，已忽略"
            return@withContext RuleLoadResult(SourceRuleFile(builtIn.schemaVersion, builtIn.updatedAt, builtIn.note, applyEnabled(base)), problems)
        }
        when (val validation = SourceRuleValidator.validate(user)) {
            is RuleValidation.Invalid -> {
                problems += "用户规则校验失败，已忽略：" + validation.message
                RuleLoadResult(
                    SourceRuleFile(builtIn.schemaVersion, builtIn.updatedAt, builtIn.note, applyEnabled(base)),
                    problems,
                )
            }
            is RuleValidation.Valid -> {
                val merged = base.associateBy { it.id }.toMutableMap()
                validation.file.rules.forEach { candidate ->
                    val old = merged[candidate.id]
                    if (old == null) {
                        merged[candidate.id] = candidate
                    } else if (candidate.version >= old.version) {
                        merged[candidate.id] = candidate
                    } else {
                        problems += "规则 " + candidate.id + " 版本低于内置版本，已保留内置规则"
                    }
                }
                RuleLoadResult(
                    SourceRuleFile(
                        schemaVersion = builtIn.schemaVersion,
                        updatedAt = builtIn.updatedAt,
                        note = builtIn.note,
                        rules = applyEnabled(merged.values.toList()),
                    ),
                    problems,
                )
            }
        }
    }

    fun install(text: String): RuleInstallResult {
        val decoded = runCatching { SourceRuleJson.decode(text) }.getOrElse {
            return RuleInstallResult.Rejected("规则 JSON 无法解析：" + (it.message ?: "格式错误"))
        }
        return when (val validation = SourceRuleValidator.validate(decoded)) {
            is RuleValidation.Invalid -> RuleInstallResult.Rejected(validation.message)
            is RuleValidation.Valid -> {
                prefs.edit().putString(KEY_USER_RULES, SourceRuleJson.encode(validation.file)).apply()
                RuleInstallResult.Installed(validation.file)
            }
        }
    }

    fun export(file: SourceRuleFile): String = SourceRuleJson.encode(
        file.copy(rules = applyEnabled(file.rules)),
    )

    fun setEnabled(ruleId: String, enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED_PREFIX + ruleId, enabled).apply()
    }

    fun lastStatus(ruleId: String): String? = prefs.getString(KEY_STATUS_PREFIX + ruleId, null)

    fun saveLastStatus(ruleId: String, text: String) {
        prefs.edit().putString(KEY_STATUS_PREFIX + ruleId, text.take(300)).apply()
    }

    private fun applyEnabled(rules: List<SourceRule>): List<SourceRule> = rules.map { rule ->
        val override = prefs.getBoolean(KEY_ENABLED_PREFIX + rule.id, rule.enabled)
        rule.copy(enabled = override).withLegacyCapabilities()
    }

    /**
     * R6.1 之前导入的旧规则没有 capabilities/sourceKind；
     * 按其 access 保守推断：来源页只给资料能力，其余给下载能力（资源网站），
     * 避免升级后旧规则静默失效。
     */
    private fun SourceRule.withLegacyCapabilities(): SourceRule {
        if (capabilities.isNotEmpty()) return this
        val download = access != RuleAccess.SOURCE_PAGE
        return copy(
            capabilities = if (download) {
                listOf(com.galgame.store.data.sources.ProviderCapability.DOWNLOAD)
            } else {
                listOf(com.galgame.store.data.sources.ProviderCapability.METADATA)
            },
            sourceKind = if (download) com.galgame.store.data.sources.DownloadSourceKind.RESOURCE_SITE else null,
        )
    }

    companion object {
        const val ASSET_NAME = "source-rules.json"
        private const val KEY_USER_RULES = "r6_user_rules"
        private const val KEY_ENABLED_PREFIX = "r6_rule_enabled_"
        private const val KEY_STATUS_PREFIX = "r6_rule_status_"
    }
}
