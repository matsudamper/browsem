package net.matsudamper.browser.feature.webapk

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.AdaptiveIconDrawable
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
        val icon = request.icon
        return buildAndInstall(
            packageName = packageName,
            label = request.label,
            launchUri = request.launchUri,
            scope = request.scope,
            renderIcon = {
                if (icon == null) {
                    WebApkIconRenderer.render(context.applicationInfo.loadIcon(packageManager))
                } else {
                    WebApkIconRenderer.render(icon)
                }
            },
        )
    }

    /** アイコンと起動先を引き継ぎ、名前だけを変えた APK で上書きする */
    suspend fun updateLabel(installed: InstalledWebApk, label: String): WebApkInstallResult {
        val launchUri = installed.launchUri
            ?: return WebApkInstallResult.Failed("アプリの起動先がわかりません")
        val scope = installed.scope
            ?: return WebApkInstallResult.Failed("APKをインストールし直してください")
        return buildAndInstall(
            packageName = installed.packageName,
            label = label,
            launchUri = launchUri,
            scope = scope,
            renderIcon = { copyInstalledIcon(installed.packageName) },
        )
    }

    fun findInstalled(webAppId: WebAppId): InstalledWebApk? {
        val packageName = packageNames.fromWebAppId(webAppId)
        val applicationInfo = if (packageName == null) null else findApplicationInfo(packageName)
        return if (applicationInfo == null) {
            null
        } else {
            InstalledWebApk(
                packageName = applicationInfo.packageName,
                label = applicationInfo.loadLabel(packageManager).toString(),
                launchUri = applicationInfo.metaData?.getString(WebApkMetadata.LAUNCH_URI),
                scope = applicationInfo.metaData?.getString(WebApkMetadata.SCOPE),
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
        launchUri: String,
        scope: String,
        renderIcon: () -> ByteArray,
    ): WebApkInstallResult {
        val apk = File(context.cacheDir, "$packageName-${UUID.randomUUID()}.apk")
        return try {
            val scopeUri = URI(scope)
            if (scopeUri.host == null) {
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
                        launchUri = launchUri,
                        scope = scopeUri,
                        iconForegroundPng = renderIcon(),
                    ),
                    outputFile = apk,
                )
            }
            installer.install(apk = apk, packageName = packageName)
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

    // PackageManager から得るアイコンは端末のテーマで加工されることがあるため、APK のリソースから直接読む
    private fun copyInstalledIcon(packageName: String): ByteArray {
        val resources = packageManager.getResourcesForApplication(packageName)
        val iconId = packageManager.getApplicationInfo(packageName, 0).icon
        return WebApkIconRenderer.copyForeground(
            ResourcesCompat.getDrawable(resources, iconId, null) as AdaptiveIconDrawable,
        )
    }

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
