plugins {
    id("browser-jvm-library-convention")
}

val webApkTemplate = configurations.dependencyScope("webApkTemplate")
val webApkTemplateFiles = configurations.resolvable("webApkTemplateFiles") {
    extendsFrom(webApkTemplate.get())
}

dependencies {
    implementation(libs.android.apksig)
    testImplementation(libs.junit4)
    webApkTemplate(project(path = ":webapk-shell", configuration = "webApkTemplate"))
}

tasks.test {
    val templateFiles: FileCollection = webApkTemplateFiles.get()
    inputs.files(templateFiles).withPathSensitivity(PathSensitivity.RELATIVE)
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            listOf("-DwebApkTemplateDir=${templateFiles.singleFile.path}")
        },
    )
}
