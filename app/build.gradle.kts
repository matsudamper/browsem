plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.androidx.baselineprofile)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.koin.compiler)
    alias(libs.plugins.paparazzi)
    id("detekt-compose-convention")
    id("gecko-camera-hooks-convention")
    id("instrumentation-failures-report-convention")
}

val ciDebugKeystorePath = System.getenv("DEBUG_KEYSTORE_PATH")
val ciDebugKeystoreFile = ciDebugKeystorePath?.let { file(it) }
val useCiDebugKeystore = ciDebugKeystoreFile != null && ciDebugKeystoreFile.exists()

android {
    namespace = "net.matsudamper.browser"
    compileSdk = libs.versions.compileSdk.get().toInt()
    compileSdkMinor = libs.versions.compileSdkMinor.get().toInt()

    defaultConfig {
        applicationId = "net.matsudamper.browser"
        testApplicationId = "net.matsudamper.browser.androidtest"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["clearPackageData"] = "true"
        vectorDrawables {
            useSupportLibrary = true
        }

        // CI_ABI_FILTER が設定されている場合は指定された ABI のみビルドする（PR CIでの容量削減）
        val ciAbiFilter = System.getenv("CI_ABI_FILTER")
        if (ciAbiFilter != null) {
            ndk {
                abiFilters += ciAbiFilter.split(",").map { it.trim() }
            }
        }
    }

    signingConfigs {
        if (useCiDebugKeystore) {
            create("debugCi") {
                storeFile = ciDebugKeystoreFile
                storePassword = System.getenv("DEBUG_KEYSTORE_PASSWORD") ?: "android"
                keyAlias = System.getenv("DEBUG_KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = System.getenv("DEBUG_KEY_PASSWORD") ?: "android"
            }
        }
    }

    buildTypes {
        debug {
            if (useCiDebugKeystore) {
                signingConfig = signingConfigs.getByName("debugCi")
            }
        }

        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (useCiDebugKeystore) {
                signingConfig = signingConfigs.getByName("debugCi")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_25
        targetCompatibility = JavaVersion.VERSION_25
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        animationsDisabled = true
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
        managedDevices {
            localDevices {
                maybeCreate("pixel6Api34").apply {
                    device = "Pixel 6"
                    apiLevel = 34
                    systemImageSource = "aosp-atd"
                    require64Bit = true
                    testedAbi = "x86_64"
                }
            }
            groups {
                maybeCreate("gmd").apply {
                    targetDevices.add(localDevices["pixel6Api34"])
                }
            }
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

baselineProfile {
    automaticGenerationDuringBuild = true
    saveInSrc = false
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25
    }
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "2g"
    val hasPaparazziTask = gradle.startParameter.taskNames.any {
        it.lowercase().contains("paparazzi")
    }
    useJUnit {
        if (hasPaparazziTask) {
            includeCategories("net.matsudamper.browser.PaparazziTestCategory")
        } else {
            excludeCategories("net.matsudamper.browser.PaparazziTestCategory")
        }
    }
    systemProperty("paparazzi.filter", System.getProperty("paparazzi.filter", ""))

    // 実行でエラーになるので無効化中
    reports.html.required.set(false)
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.browser)
    implementation(libs.mozilla.geckoview)
    implementation(libs.mozilla.publicsuffixlist)
    implementation(libs.androidsvg)
    implementation(libs.mlkit.translate)
    implementation(libs.mlkit.genai.prompt)
    implementation(libs.mlkit.language.id)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.kotlinx.coroutines.android)
    implementation(project(":browser-engine-gecko"))
    implementation(project(":feature-address-autofill"))
    implementation(project(":feature-form-input-autofill"))
    implementation(project(":feature-bitwarden-request"))
    implementation(project(":feature-browser"))
    implementation(project(":feature-dev-tools"))
    implementation(project(":feature-find-in-page"))
    implementation(project(":feature-media"))
    implementation(project(":feature-mock-location"))
    implementation(project(":feature-network-log"))
    implementation(project(":feature-readability"))
    implementation(project(":feature-tabs"))
    implementation(project(":feature-theme-color"))
    implementation(project(":feature-twitter-share"))
    implementation(project(":feature-webapk"))
    implementation(project(":feature-webauthn-compat"))
    implementation(project(":feature-web-share-files"))
    implementation(project(":feature-translator-api"))
    implementation(project(":feature-viewport-scale"))
    implementation(project(":data"))
    implementation(project(":resources"))
    implementation(project(":ui:common"))
    implementation(project(":ui:browser"))
    implementation(project(":ui:downloads"))
    implementation(project(":ui:extensions"))
    implementation(project(":ui:history"))
    implementation(project(":ui:settings"))
    implementation(project(":ui:tabs"))
    implementation(project(":ui:test-tags"))
    implementation(project(":webapk-builder"))
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.work.runtime)
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)
    implementation(libs.koin.annotations)
    implementation(libs.koinAndroidWorkManager)

    baselineProfile(project(":baselineprofile"))

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit4)
    testImplementation(libs.mockk)
    testImplementation(libs.composable.preview.scanner)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.uiautomator)
    // テスト用ページを 127.0.0.1 の HTTP で配信するローカルサーバー (LocalHttpServer)
    androidTestImplementation(libs.ktor.server.cio)
    androidTestImplementation(libs.ktor.server.partial.content)
    androidTestUtil(libs.androidx.test.orchestrator)
}
