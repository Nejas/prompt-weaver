import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URI
import java.util.Properties

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

val localProperties = Properties().apply {
    val localPropertiesFile = rootProject.file("local.properties")
    if (localPropertiesFile.isFile) {
        localPropertiesFile.inputStream().use(::load)
    }
}

fun String.asBuildConfigString(): String =
    "\"${replace("\\", "\\\\").replace("\"", "\\\"")}\""

val debugGatewayBaseUrl = localProperties.getProperty("gatewayBaseUrl", "http://10.0.2.2:8000/")
val releaseGatewayBaseUrl = (project.findProperty("releaseGatewayBaseUrl") as? String)
    ?: localProperties.getProperty("releaseGatewayBaseUrl", "https://api.promptweaver.example/")

require(releaseGatewayBaseUrl.startsWith("https://", ignoreCase = true)) {
    "releaseGatewayBaseUrl must use https://, got: $releaseGatewayBaseUrl"
}

val debugCleartextDomains = buildList {
    add("10.0.2.2")
    add("localhost")
    add("127.0.0.1")
    runCatching { URI(debugGatewayBaseUrl) }.getOrNull()?.let { uri ->
        val host = uri.host
        if (uri.scheme.equals("http", ignoreCase = true) && !host.isNullOrBlank()) {
            add(host)
        }
    }
}.distinct()

abstract class GenerateDebugNetworkSecurityConfigTask : DefaultTask() {
    @get:Input
    abstract val allowedDomains: ListProperty<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val xmlDir = outputDir.get().asFile.resolve("xml")
        xmlDir.mkdirs()
        val domainTags = allowedDomains.get().distinct().joinToString("\n        ") { domain ->
            val escaped = domain.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            """<domain includeSubdomains="false">$escaped</domain>"""
        }
        xmlDir.resolve("network_security_config.xml").writeText(
            """
            |<?xml version="1.0" encoding="utf-8"?>
            |<network-security-config>
            |    <base-config cleartextTrafficPermitted="false" />
            |    <domain-config cleartextTrafficPermitted="true">
            |        $domainTags
            |    </domain-config>
            |</network-security-config>
            |""".trimMargin(),
        )
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
    }
}

dependencies {
    implementation(project(":shared"))

    implementation(libs.androidx.activity.compose)

    implementation(libs.compose.uiToolingPreview)
    debugImplementation(libs.compose.uiTooling)
}

android {
    namespace = "org.example.project"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "org.example.project"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "GATEWAY_BASE_URL", releaseGatewayBaseUrl.asBuildConfigString())
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    buildTypes {
        debug {
            buildConfigField("String", "GATEWAY_BASE_URL", debugGatewayBaseUrl.asBuildConfigString())
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            buildConfigField("String", "GATEWAY_BASE_URL", releaseGatewayBaseUrl.asBuildConfigString())
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }
}

androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        val taskProvider = tasks.register<GenerateDebugNetworkSecurityConfigTask>(
            "generate${variant.name.replaceFirstChar(Char::uppercase)}NetworkSecurityConfig",
        ) {
            allowedDomains.set(debugCleartextDomains)
        }
        variant.sources.res?.addGeneratedSourceDirectory(
            taskProvider,
            GenerateDebugNetworkSecurityConfigTask::outputDir,
        )
    }
}
