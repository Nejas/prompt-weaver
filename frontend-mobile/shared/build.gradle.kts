import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }
    android {
       namespace = "org.example.project.shared"
       compileSdk = libs.versions.android.compileSdk.get().toInt()
       minSdk = libs.versions.android.minSdk.get().toInt()
       compilerOptions {
           jvmTarget = JvmTarget.JVM_11
       }
       androidResources {
           enable = true
       }
       withHostTest {
           isIncludeAndroidResources = true
       }
       withDeviceTestBuilder {
           sourceSetTreeName = "test"
       }.configure {
           instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
       }
    }
    sourceSets {
        androidMain.dependencies {
            implementation(project(":core:ui"))
            implementation(project(":feature:chat:presentation"))
            implementation(project(":feature:chat:domain"))
            implementation(project(":feature:chat:data"))
            implementation(project(":feature:profile:presentation"))
            implementation(project(":feature:auth:presentation"))
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.compose.uiTooling)
        }
        commonMain.dependencies {
            implementation(libs.datastore.preferences)
            api(project(":feature:chat:data"))
            api(project(":feature:chat:domain"))
            implementation(project(":core:network"))
            implementation(project(":core:ui"))
            api(libs.koin.core)
            implementation(libs.coroutines.core)
            api(libs.decompose)
            api(project(":feature:catalog:presentation"))
            implementation(project(":feature:catalog:data"))
            implementation(project(":feature:catalog:domain"))
            api(project(":feature:auth:presentation"))
            api(project(":feature:chat:presentation"))
            api(project(":feature:profile:presentation"))
            implementation(project(":feature:profile:domain"))
            implementation(project(":feature:profile:data"))
            api(project(":feature:settings:presentation"))
            api(project(":feature:settings:domain"))
            api(project(":feature:settings:data"))
            implementation(project(":feature:auth:data"))
            api(project(":feature:auth:domain"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.testRunner)
        }
    }
}

dependencies {
    androidRuntimeClasspath(libs.compose.uiTooling)
}
