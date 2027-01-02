import com.android.build.api.artifact.SingleArtifact

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "net.matsudamper.browser.webapk.shell"
    compileSdk = libs.versions.compileSdk.get().toInt()
    compileSdkMinor = libs.versions.compileSdkMinor.get().toInt()

    defaultConfig {
        // :webapk-builder が端末上でウェブアプリごとのパッケージ名に書き換える
        applicationId = "net.matsudamper.browser.webapk.template"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_25
        targetCompatibility = JavaVersion.VERSION_25
    }

    dependenciesInfo {
        includeInApk = false
    }

    packaging {
        resources {
            excludes += "**"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25
    }
}

val webApkTemplate = configurations.consumable("webApkTemplate")

androidComponents {
    beforeVariants { variantBuilder ->
        variantBuilder.enable = variantBuilder.buildType == "release"
    }
    onVariants { variant ->
        webApkTemplate.configure {
            outgoing.artifact(variant.artifacts.get(SingleArtifact.APK))
        }
    }
}

dependencies {
    compileOnly(project(":webapk-builder"))
}
