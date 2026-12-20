import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

/**
 * 远程索引地址的构建期配置（不含任何秘密令牌）。
 *
 * 优先级：-Pgalgame.indexUrl=... > local.properties 中的 galgame.indexUrl > 空（不刷新）。
 * local.properties 已被 .gitignore 忽略，适合放本地/个人配置。
 */
fun localProperty(key: String): String? {
    val file = rootProject.file("local.properties")
    if (!file.isFile) return null
    return runCatching {
        Properties().apply { file.inputStream().use { load(it) } }.getProperty(key)
    }.getOrNull()
}

val galgameIndexUrl: String = (
    (project.findProperty("galgame.indexUrl") as String?)
        ?: localProperty("galgame.indexUrl")
        ?: ""
    ).trim()

plugins {
    // AGP 9 内置 Kotlin 支持，不再需要 org.jetbrains.kotlin.android
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.galgame.store"
    compileSdk = 37
    // Compose 1.13.1 的 aar metadata 要求 37.1+
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "com.galgame.store"
        minSdk = 24
        targetSdk = 36
        versionCode = 16
        versionName = "1.1.0"

        // 空字符串表示「未配置」：应用不会发起任何远程请求。
        buildConfigField(
            "String",
            "GALGAME_INDEX_URL",
            "\"" + galgameIndexUrl.replace("\\", "\\\\").replace("\"", "\\\"") + "\"",
        )
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // M0 不开启混淆：先把可运行原型跑通，混淆策略留到正式版。
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    // 封面加载：内存/磁盘缓存、请求去重、按尺寸降采样与预取。
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.kotlinx.serialization.json)

    // R6.4 简介翻译：ML Kit 离线翻译（首选引擎，模型按需下载）。
    implementation(libs.mlkit.translate)

    // R6.4 后台同步：刷新目录、增量匹配与待匹配候选（WorkManager 持久化任务）。
    implementation(libs.androidx.work.runtime.ktx)

    testImplementation(libs.junit)
}
