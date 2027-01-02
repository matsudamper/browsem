package net.matsudamper.browser.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * :webapk-shell がビルドした APK を、端末上で書き換える雛形として assets に置く。
 */
@CacheableTask
abstract class WebApkTemplateAssetTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val templateDirectories: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun run() {
        val template = templateDirectories.asFileTree.files.single { it.extension == "apk" }
        template.copyTo(
            target = outputDirectory.file(ASSET_FILE_NAME).get().asFile,
            overwrite = true,
        )
    }

    private companion object {
        private const val ASSET_FILE_NAME = "webapk-template.apk"
    }
}
