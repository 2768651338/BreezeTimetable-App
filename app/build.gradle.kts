import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import groovy.json.JsonSlurper
import groovy.json.JsonOutput

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val releaseSigningFile = rootProject.file("signing/release-credentials.json")
val releaseSigning = if (releaseSigningFile.isFile) {
    JsonSlurper().parse(releaseSigningFile) as Map<*, *>
} else emptyMap<String, String>()
fun releaseSigningValue(name: String): String =
    releaseSigning[name]?.toString()?.takeIf { it.isNotBlank() }
        ?: error("Release signing configuration is missing: $name")

val uniServicesFile = rootProject.file("signing/uni-services.local.json")
val uniServices = if (uniServicesFile.isFile) {
    JsonSlurper().parse(uniServicesFile) as Map<*, *>
} else emptyMap<String, String>()
fun uniServiceValue(name: String) = uniServices[name]?.toString()?.trim().orEmpty()
val gyAppId = uniServiceValue("gyAppId")
val getuiPushAppId = uniServiceValue("getuiPushAppId")

android {
    namespace = "com.yunshu.time"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.yunshu.timetable"
        minSdk = 26
        targetSdk = 35
        versionCode = 1001
        versionName = "1.0.0"
        vectorDrawables { useSupportLibrary = true }
        manifestPlaceholders["GETUI_APPID"] = getuiPushAppId
        manifestPlaceholders["GY_APP_ID"] = gyAppId
        manifestPlaceholders["GT_INSTALL_CHANNEL"] = "yunshu_time"
        buildConfigField("boolean", "UNI_VERIFY_CONFIGURED", gyAppId.isNotBlank().toString())
        // 邮箱验证码登录依赖服务端新接口与其下发的 integrations.mail，两者同批上线。
        // 老服务端既没有该接口也不会返回 integrations，这里必须留 false，
        // 否则会在老服务端上暴露一个点了就失败的入口（鸿蒙端 AppEnvironment.MAIL_CONFIGURED 同为 false）。
        buildConfigField("boolean", "MAIL_CONFIGURED", "false")
        buildConfigField("boolean", "GETUI_PUSH_CONFIGURED", getuiPushAppId.isNotBlank().toString())
        buildConfigField("String", "API_BASE_URL", JsonOutput.toJson("https://apitimetable.yuncampus.cn/"))
        testInstrumentationRunner = "com.yunshu.time.GetuiBindingInstrumentation"
    }

    signingConfigs {
        create("release") {
            if (releaseSigningFile.isFile) {
                storeFile = rootProject.file(releaseSigningValue("storeFile"))
                storeType = "PKCS12"
                storePassword = releaseSigningValue("storePassword")
                keyAlias = releaseSigningValue("keyAlias")
                keyPassword = releaseSigningValue("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isDebuggable = false
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        create("diagnostic") {
            initWith(getByName("release"))
            isDebuggable = true
            matchingFallbacks += listOf("release")
            buildConfigField("String", "API_BASE_URL", JsonOutput.toJson(
                providers.gradleProperty("yunshuDiagnosticApiBaseUrl").orElse("https://apitimetable.yuncampus.cn/").get()
            ))
        }
    }
    testBuildType = "diagnostic"
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.backdrop)
    implementation("com.getui:gtc:3.3.4.0")
    implementation("com.getui:gtsdk:3.3.16.0") { exclude(group = "com.getui") }
    implementation("com.getui:gysdk:3.2.5.0") { exclude(group = "com.getui") }
}
