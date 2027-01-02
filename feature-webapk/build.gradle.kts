import net.matsudamper.browser.buildlogic.WebApkTemplateAssetTask

plugins {
    id("browser-android-library-convention")
}

android {
    namespace = "net.matsudamper.browser.feature.webapk"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

val webApkTemplate = configurations.dependencyScope("webApkTemplate")
val webApkTemplateFiles = configurations.resolvable("webApkTemplateFiles") {
    extendsFrom(webApkTemplate.get())
}

androidComponents {
    onVariants { variant ->
        val assetTask = tasks.register<WebApkTemplateAssetTask>("generate${variant.name.replaceFirstChar { it.uppercase() }}WebApkTemplateAsset") {
            templateDirectories.from(webApkTemplateFiles)
        }
        variant.sources.assets?.addGeneratedSourceDirectory(assetTask, WebApkTemplateAssetTask::outputDirectory)
    }
}

dependencies {
    implementation(libs.androidx.core)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.kotlinx.coroutines.android)
    implementation(project(":data"))
    implementation(project(":webapk-builder"))
    testImplementation(libs.junit4)
    webApkTemplate(project(path = ":webapk-shell", configuration = "webApkTemplate"))
}
