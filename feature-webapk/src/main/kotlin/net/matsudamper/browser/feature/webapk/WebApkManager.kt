package net.matsudamper.browser.feature.webapk

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.AdaptiveIconDrawable
import android.net.Uri
import androidx.core.content.res.ResourcesCompat
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.security.GeneralSecurityException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.matsudamper.browser.data.WebAppId
import net.matsudamper.browser.webapk.builder.WebApkBuilder
import net.matsudamper.browser.webapk.builder.WebApkManifestValues
import net.matsudamper.browser.webapk.builder.WebApkMetadata
import net.matsudamper.browser.webapk.builder.WebApkSpec

/**
 * ウェブアプリを独立したアプリとして扱わせるための APK を作り、インストール状態を管理する。
 * ショートカットと違い、分割画面のアプリ選択などランチャー以外のアプリ一覧にも表示される。
 *
 * @param hostActivityClass APK から開く Activity
 */
class WebApkManager(
    private val context: Context,
    private val hostActivityClass: Class<out Activity>,
) {
    private val packageManager = context.packageManager
    private val packageNames = WebApkPackageNames(context.packageName)
    private val installer = WebApkPackageInstaller(context, ForegroundActivityStarter(context))

    suspend fun install(request: WebApkInstallRequest): WebApkInstallResult {
        val packageName = packageNames.fromWebAppId(request.webAppId)
            ?: return WebApkInstallResult.Failed("アプリの ID が不正です")
        return buildAndInstall(
            packageName = packageName,
            label = request.label,
            asksUser = true,
            canInstall = { true },
        ) { encodeContents(request.contents) }
    }

    /** 名前だけを変えた APK で上書きする */
    suspend fun updateLabel(installed: InstalledWebApk, label: String): WebApkInstallResult {
        return buildAndInstall(
            packageName = installed.packageName,
            label = label,
            asksUser = true,
            canInstall = { true },
        ) { copyInstalledContents(installed) }
    }

    /**
     * 中身が変わっていれば、確認を出さずに上書きする。
     * OS が確認を求める場合や、更新の準備中に名前を変えられた場合は更新しない。
     * @param canReplace インストールの直前に呼び、false なら更新しない
     */
    suspend fun updateContents(installed: InstalledWebApk, contents: WebApkContents, canReplace: () -> Boolean) {
        val encoded = withContext(Dispatchers.IO) { encodeContents(contents) }
        if (encoded.contentHash == installed.contentHash) return
        buildAndInstall(
            packageName = installed.packageName,
            label = installed.label,
            asksUser = false,
            canInstall = { canReplace() && findLabel(installed.packageName) == installed.label },
        ) { encoded }
    }

    fun findInstalled(webAppId: WebAppId): InstalledWebApk? {
        val packageName = packageNames.fromWebAppId(webAppId)
        val applicationInfo = if (packageName == null) null else findApplicationInfo(packageName)
        return if (applicationInfo == null) {
            null
        } else {
            InstalledWebApk(
                packageName = applicationInfo.packageName,
                label = loadLabel(applicationInfo),
                launchUri = applicationInfo.metaData?.getString(WebApkMetadata.LAUNCH_URI),
                scope = applicationInfo.metaData?.getString(WebApkMetadata.SCOPE),
                display = applicationInfo.metaData?.getString(WebApkMetadata.DISPLAY)
                    ?.let { WebApkManifestValueEncoder.decodeDisplay(it) },
                shortcutsJson = applicationInfo.metaData?.getString(WebApkMetadata.SHORTCUTS),
                shareTargetJson = applicationInfo.metaData?.getString(WebApkMetadata.SHARE_TARGET),
                contentHash = applicationInfo.metaData?.getString(WebApkMetadata.CONTENT_HASH),
            )
        }
    }

    fun installedWebAppIds(): Set<WebAppId> {
        return packageManager.getInstalledPackages(0)
            .mapNotNull { packageNames.toWebAppId(it.packageName) }
            .toSet()
    }

    /** @return ユーザーが確認画面で断るなどして削除されなければ false */
    suspend fun uninstall(installed: InstalledWebApk): Boolean = installer.uninstall(installed.packageName)

    private suspend fun buildAndInstall(
        packageName: String,
        label: String,
        asksUser: Boolean,
        canInstall: () -> Boolean,
        createContents: () -> EncodedWebApkContents?,
    ): WebApkInstallResult {
        val apk = File(context.cacheDir, "$packageName-${UUID.randomUUID()}.apk")
        return try {
            val contents = withContext(Dispatchers.IO) { createContents() }
                ?: return WebApkInstallResult.Failed("APKをインストールし直してください")
            val scope = URI(contents.scope)
            if (scope.host == null) {
                return WebApkInstallResult.Failed("対応していないアドレスです")
            }
            withContext(Dispatchers.IO) {
                WebApkBuilder(WebApkSigningKeyStore.getOrCreate()).build(
                    template = context.assets.open(TEMPLATE_ASSET_NAME),
                    spec = WebApkSpec(
                        packageName = packageName,
                        label = label,
                        hostPackageName = context.packageName,
                        hostActivityName = hostActivityClass.name,
                        launchUri = contents.launchUri,
                        scope = scope,
                        iconForegroundPng = contents.iconForegroundPng,
                        shortcutsJson = contents.shortcutsJson,
                        shareTargetJson = contents.shareTargetJson,
                        displayJson = WebApkManifestValueEncoder.encodeDisplay(contents.display),
                        backgroundColor = contents.display.backgroundColor,
                        assets = contents.assets,
                        contentHash = contents.contentHash,
                    ),
                    outputFile = apk,
                )
            }
            if (!canInstall()) return WebApkInstallResult.Aborted
            val result = installer.install(apk = apk, packageName = packageName, asksUser = asksUser)
            if (result is WebApkInstallResult.Installed) {
                publishShortcuts(packageName)
            }
            result
        } catch (e: PackageManager.NameNotFoundException) {
            WebApkInstallResult.Failed(e.message)
        } catch (e: URISyntaxException) {
            WebApkInstallResult.Failed(e.message)
        } catch (e: IOException) {
            WebApkInstallResult.Failed(e.message)
        } catch (e: SecurityException) {
            // ユーザー制限などでインストールが禁止されている場合
            WebApkInstallResult.Failed(e.message)
        } catch (e: GeneralSecurityException) {
            WebApkInstallResult.Failed(e.message)
        } finally {
            apk.delete()
        }
    }

    /** 呼び出せなくても、APK が起動時に自分で登録する */
    private suspend fun publishShortcuts(packageName: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.call(
                    Uri.parse("content://$packageName${WebApkManifestValues.SHORTCUT_AUTHORITY_SUFFIX}"),
                    WebApkManifestValues.METHOD_PUBLISH_SHORTCUTS,
                    null,
                    null,
                )
            }
        }
    }

    private fun encodeContents(contents: WebApkContents): EncodedWebApkContents {
        val iconForegroundPng = if (contents.icon == null) {
            WebApkIconRenderer.render(context.applicationInfo.loadIcon(packageManager))
        } else {
            WebApkIconRenderer.render(contents.icon)
        }
        val shortcutsJson = WebApkManifestValueEncoder.encodeShortcuts(contents.shortcuts)
        val shareTargetJson = WebApkManifestValueEncoder.encodeShareTarget(contents.shareTarget)
        val assets = renderShortcutIcons(contents.shortcuts)
        return EncodedWebApkContents(
            launchUri = contents.launchUri,
            scope = contents.scope,
            iconForegroundPng = iconForegroundPng,
            shortcutsJson = shortcutsJson,
            shareTargetJson = shareTargetJson,
            display = contents.display,
            assets = assets,
            contentHash = calculateContentHash(
                // 雛形を更新したときも、インストール済みの APK を作り直す
                context.assets.open(TEMPLATE_ASSET_NAME).use { it.readBytes() },
                contents.launchUri.toByteArray(),
                contents.scope.toByteArray(),
                iconForegroundPng,
                shortcutsJson.toByteArray(),
                shareTargetJson.toByteArray(),
                WebApkManifestValueEncoder.encodeDisplay(contents.display).toByteArray(),
                *assets.toSortedMap().flatMap { (name, content) -> listOf(name.toByteArray(), content) }.toTypedArray(),
            ),
        )
    }

    /** @return 今の形式より前に作った APK で、引き継ぐ情報が足りなければ null */
    private fun copyInstalledContents(installed: InstalledWebApk): EncodedWebApkContents? {
        return if (installed.launchUri == null ||
            installed.scope == null ||
            installed.display == null ||
            installed.shortcutsJson == null ||
            installed.shareTargetJson == null ||
            installed.contentHash == null
        ) {
            null
        } else {
            EncodedWebApkContents(
                launchUri = installed.launchUri,
                scope = installed.scope,
                iconForegroundPng = copyInstalledIcon(installed.packageName),
                shortcutsJson = installed.shortcutsJson,
                shareTargetJson = installed.shareTargetJson,
                display = installed.display,
                assets = copyInstalledShortcutIcons(installed.packageName),
                contentHash = installed.contentHash,
            )
        }
    }

    private fun renderShortcutIcons(shortcuts: List<WebApkShortcut>): Map<String, ByteArray> {
        return buildMap {
            shortcuts.forEachIndexed { index, shortcut ->
                if (shortcut.icon != null) {
                    put(
                        "${WebApkManifestValues.SHORTCUT_ICON_ASSET_PREFIX}$index.png",
                        WebApkIconRenderer.renderWithBackground(shortcut.icon),
                    )
                }
            }
        }
    }

    private fun copyInstalledShortcutIcons(packageName: String): Map<String, ByteArray> {
        val assets = packageManager.getResourcesForApplication(packageName).assets
        return assets.list("").orEmpty()
            .filter { it.startsWith(WebApkManifestValues.SHORTCUT_ICON_ASSET_PREFIX) }
            .associateWith { name -> assets.open(name).use { it.readBytes() } }
    }

    // PackageManager から得るアイコンは端末のテーマで加工されることがあるため、APK のリソースから直接読む
    private fun copyInstalledIcon(packageName: String): ByteArray {
        val resources = packageManager.getResourcesForApplication(packageName)
        val iconId = packageManager.getApplicationInfo(packageName, 0).icon
        return WebApkIconRenderer.copyForeground(
            ResourcesCompat.getDrawable(resources, iconId, null) as AdaptiveIconDrawable,
        )
    }

    private fun findLabel(packageName: String): String? = findApplicationInfo(packageName)?.let { loadLabel(it) }

    private fun loadLabel(applicationInfo: ApplicationInfo): String = applicationInfo.loadLabel(packageManager).toString()

    private fun findApplicationInfo(packageName: String): ApplicationInfo? {
        return try {
            packageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    private companion object {
        private const val TEMPLATE_ASSET_NAME = "webapk-template.apk"
    }
}
