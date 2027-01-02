package net.matsudamper.browser

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import java.util.Locale
import net.matsudamper.browser.feature.webapk.isWebApkPackage

internal data class PendingExternalAppLaunch(
    val sourceUri: String,
    val intent: Intent,
    val appName: String?,
    val fallbackUrl: String?,
)

internal sealed interface ExternalAppNavigationAction {
    data object AllowInBrowser : ExternalAppNavigationAction
    data class Launch(val request: PendingExternalAppLaunch) : ExternalAppNavigationAction
    data class OpenFallback(val url: String) : ExternalAppNavigationAction
    data object AppNotFound : ExternalAppNavigationAction

    /** 開かないを選んだドメインからの要求。確認を出さず、開かないを選んだときと同じ経路でブラウザで読み込む。 */
    data class Declined(val request: PendingExternalAppLaunch) : ExternalAppNavigationAction
}

internal fun resolveExternalAppNavigationAction(
    context: Context,
    uri: String,
): ExternalAppNavigationAction {
    val parsedUri = runCatching { Uri.parse(uri) }.getOrNull()
        ?: return ExternalAppNavigationAction.AllowInBrowser
    val scheme = parsedUri.scheme?.lowercase(Locale.US)
        ?: return ExternalAppNavigationAction.AllowInBrowser

    // http/https はApp Links（Play Store、YouTubeなど）のチェックを行う
    if (scheme == "http" || scheme == "https") {
        return resolveHttpSchemeAction(context, uri, parsedUri)
    }

    if (scheme in browserHandledSchemes) {
        return ExternalAppNavigationAction.AllowInBrowser
    }

    val intent = buildExternalIntent(uri = uri, parsedUri = parsedUri, scheme = scheme)
        ?: return ExternalAppNavigationAction.AllowInBrowser
    val fallbackUrl = intent.getStringExtra(EXTRA_BROWSER_FALLBACK_URL)
        ?.takeIf { it.isNotBlank() }
        ?.takeIf { url ->
            // javascript: などの危険なスキームを排除し、http/https のみ許可する
            val urlScheme = runCatching { Uri.parse(url).scheme?.lowercase(Locale.US) }.getOrNull()
            urlScheme == "http" || urlScheme == "https"
        }
    intent.removeExtra(EXTRA_BROWSER_FALLBACK_URL)

    // intent://... の fragment に scheme= が無い場合、Intent.parseUri が返すデータURIは
    // スキームを持たない（例: intent://open?x=y → //open?x=y）ためどのアプリでも解決できない。
    // 起動を試みても必ず ActivityNotFoundException になるので、代替手段へ回す。
    if (!isLaunchableIntent(intent)) {
        return resolveUnavailableAppAction(
            context = context,
            sourceUri = uri,
            intent = intent,
            fallbackUrl = fallbackUrl,
            launchable = false,
        )
    }

    val packageManager = context.packageManager
    val resolvedActivity = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        ?: packageManager.resolveActivity(intent, 0)
    if (resolvedActivity == null) {
        return resolveUnavailableAppAction(
            context = context,
            sourceUri = uri,
            intent = intent,
            fallbackUrl = fallbackUrl,
            launchable = true,
        )
    }

    val appName = resolvedActivity.loadLabel(packageManager).toString().takeIf { it.isNotBlank() }
    return ExternalAppNavigationAction.Launch(
        PendingExternalAppLaunch(
            sourceUri = uri,
            intent = intent,
            appName = appName,
            fallbackUrl = fallbackUrl,
        ),
    )
}

/**
 * 対象アプリが見つからなかった場合の代替手段を決定する。
 *
 * 1. browser_fallback_url が指定されていればそのURLを開く
 * 2. package が指定されていれば Play ストアのアプリページを開く
 * 3. どちらも無い場合、起動可能な Intent であれば起動を試みる
 *    （Android 11以降のパッケージ可視性制限で resolveActivity が null を返しても
 *    startActivity は成功する場合があるため）
 *
 * @param launchable Intent 自体が解決され得る形（データURIにスキームがある等）かどうか
 */
private fun resolveUnavailableAppAction(
    context: Context,
    sourceUri: String,
    intent: Intent,
    fallbackUrl: String?,
    launchable: Boolean,
): ExternalAppNavigationAction {
    if (fallbackUrl != null) {
        return ExternalAppNavigationAction.OpenFallback(fallbackUrl)
    }
    val marketLaunch = buildMarketLaunch(
        context = context,
        sourceUri = sourceUri,
        packageName = intent.`package`,
    )
    if (marketLaunch != null) {
        return ExternalAppNavigationAction.Launch(marketLaunch)
    }
    if (!launchable) {
        return ExternalAppNavigationAction.AppNotFound
    }
    return ExternalAppNavigationAction.Launch(
        PendingExternalAppLaunch(
            sourceUri = sourceUri,
            intent = intent,
            appName = null,
            fallbackUrl = null,
        ),
    )
}

/**
 * Intent 単体でアプリ解決の対象になり得るかを判定する。
 * データURIにスキームが無い、または intent スキームのままの場合はどのIntentFilterにもマッチしない。
 */
private fun isLaunchableIntent(intent: Intent): Boolean {
    val dataScheme = intent.data?.scheme?.lowercase(Locale.US)
        ?: return intent.`package` != null
    return dataScheme.isNotBlank() && dataScheme != INTENT_SCHEME
}

/**
 * 未インストールのアプリに対して Play ストアのアプリページを開く Intent を作る。
 * Play ストアが利用できない端末では null を返す。
 */
private fun buildMarketLaunch(
    context: Context,
    sourceUri: String,
    packageName: String?,
): PendingExternalAppLaunch? {
    if (packageName.isNullOrBlank()) return null
    val marketUri = Uri.parse("market://details").buildUpon()
        .appendQueryParameter("id", packageName)
        .build()
    val marketIntent = Intent(Intent.ACTION_VIEW, marketUri).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
    }
    val packageManager = context.packageManager
    val resolvedActivity = packageManager.resolveActivity(marketIntent, PackageManager.MATCH_DEFAULT_ONLY)
        ?: return null
    val appName = resolvedActivity.loadLabel(packageManager).toString().takeIf { it.isNotBlank() }
    val webStoreUrl = Uri.parse("https://play.google.com/store/apps/details").buildUpon()
        .appendQueryParameter("id", packageName)
        .build()
        .toString()
    return PendingExternalAppLaunch(
        sourceUri = sourceUri,
        intent = marketIntent,
        appName = appName,
        fallbackUrl = webStoreUrl,
    )
}

/**
 * http/https スキームの URL に対して App Links チェックを行う。
 * 汎用ブラウザではなく特定アプリが処理する場合（Play Store、YouTube など）は Launch を返す。
 *
 * 判定方法:
 * - 汎用 HTTPS URL (https://example.com/) を処理できるアプリをブラウザとして収集する
 * - 対象 URL の resolveActivity がそのブラウザ一覧に含まれない場合は App Links と判定する
 */
private fun resolveHttpSchemeAction(
    context: Context,
    uri: String,
    parsedUri: Uri,
): ExternalAppNavigationAction {
    // 決済・認証ポップアップのホストは外部アプリへ飛ばすとフローが中断されるため常にブラウザで処理する
    if (isBrowserPinnedHost(parsedUri.host)) {
        return ExternalAppNavigationAction.AllowInBrowser
    }
    val packageManager = context.packageManager
    val intent = Intent(Intent.ACTION_VIEW, parsedUri).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
    }

    // 汎用 HTTPS URL を処理できるアプリ（ブラウザ）のパッケージ名を収集する。
    // これに含まれないアプリが resolveActivity で返ってきた場合は App Links とみなす。
    val genericBrowserIntent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("https://example.com/"),
    ).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
    }
    val browserPackages = packageManager.queryIntentActivities(
        genericBrowserIntent,
        PackageManager.MATCH_DEFAULT_ONLY,
    ).map { it.activityInfo.packageName }.toSet()

    val resolvedActivity = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)

    return if (resolvedActivity != null &&
        resolvedActivity.activityInfo.packageName !in browserPackages &&
        // ウェブアプリの APK はこのブラウザの画面を開くだけなので、開くか確認せずそのまま表示する
        !context.isWebApkPackage(resolvedActivity.activityInfo.packageName)
    ) {
        // App Links: 非ブラウザアプリが優先的に処理するURL（Play Store、YouTube など）
        val appName = resolvedActivity.loadLabel(packageManager).toString().takeIf { it.isNotBlank() }
        ExternalAppNavigationAction.Launch(
            PendingExternalAppLaunch(
                sourceUri = uri,
                intent = intent,
                appName = appName,
                fallbackUrl = null,
            ),
        )
    } else {
        ExternalAppNavigationAction.AllowInBrowser
    }
}

internal fun launchExternalApp(
    context: Context,
    request: PendingExternalAppLaunch,
): Result<Unit> {
    return runCatching {
        // NEW_TASK が無いと launchMode が standard の外部アプリの Activity がブラウザのタスクに積まれ、
        // アプリ内で開いたように見えるため、常に別タスクで起動する
        request.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(request.intent)
    }
}

private fun buildExternalIntent(
    uri: String,
    parsedUri: Uri,
    scheme: String,
): Intent? {
    val baseIntent = if (scheme == INTENT_SCHEME) {
        runCatching { Intent.parseUri(uri, Intent.URI_INTENT_SCHEME) }.getOrNull()
    } else {
        Intent(Intent.ACTION_VIEW, parsedUri)
    } ?: return null

    return baseIntent.apply {
        action = Intent.ACTION_VIEW
        addCategory(Intent.CATEGORY_BROWSABLE)
        component = null
        selector = null
    }
}

/**
 * 診断ログへ残す URL を scheme とホストだけに切り詰める。
 *
 * 認証の受け渡しではパス・クエリ・フラグメントに認可コードやトークンが載る。ログは全文コピー
 * できるため、そのまま残すと診断情報の共有で認証情報まで渡ってしまう。
 */
internal fun redactUrlForLog(url: String): String {
    // 区切りは最初の : で決める。"://" を探すと、クエリに絶対 URL を持つ独自スキーム
    // (myapp:cb?redirect=https://example.com) の内側を区切りと誤認して中身が残る。
    val schemeEnd = url.indexOf(':').takeIf { it > 0 }
    if (schemeEnd == null) return "(スキームなし)"
    val scheme = url.take(schemeEnd)
    val rest = url.drop(schemeEnd + 1)
    if (!rest.startsWith("//")) return "$scheme:"
    val authority = rest.drop("//".length)
        .takeWhile { it != '/' && it != '?' && it != '#' }
        .substringAfterLast('@')
    return "$scheme://$authority"
}

private const val INTENT_SCHEME = "intent"
private const val EXTRA_BROWSER_FALLBACK_URL = "browser_fallback_url"

/**
 * App Links 判定をスキップして常にブラウザ内で処理するホストかどうかを判定する。
 *
 * Google Pay はサイト上のボタンを押すと pay.google.com のポップアップを開いて決済するが、
 * このホストは端末上では Google Wallet アプリの App Links として解決されるため、
 * 外部アプリ起動扱いにすると決済ポップアップが読み込まれず決済がエラーになる。
 * 同様にポップアップ内のサインインで使われる accounts.google.com もブラウザ内で処理する。
 */
internal fun isBrowserPinnedHost(host: String?): Boolean {
    val normalized = host?.lowercase(Locale.US) ?: return false
    return browserPinnedHosts.any { pinned ->
        normalized == pinned || normalized.endsWith(".$pinned")
    }
}

private val browserPinnedHosts = setOf(
    "pay.google.com",
    "pay.sandbox.google.com",
    "payments.google.com",
    "accounts.google.com",
)

private val browserHandledSchemes = setOf(
    "about",
    "blob",
    "chrome",
    "data",
    "file",
    // http と https は App Links チェックのため別途処理する
    "jar",
    "javascript",
    "moz-extension",
    "resource",
    "view-source",
)

internal fun isHttpUri(uri: String): Boolean {
    val scheme = uri.substringBefore(':', missingDelimiterValue = "").lowercase(Locale.US)
    return scheme == "http" || scheme == "https"
}

/**
 * http/https の遷移で App Links 判定を行ってよいかどうかを返す。
 *
 * SSO の受け渡しはサーバーのリダイレクトを連ねて進むため、途中の 1 ホップでも App Links と
 * みなして遷移を DENY すると、認証フローごと失われて白画面で止まる。リダイレクト先は
 * ユーザーが選んだ遷移先ではないため、判定の対象外にする。
 *
 * ユーザー操作の有無では絞らない。JavaScript のリダイレクトや setTimeout からの App Links が
 * 開けなくなるため、その条件は過去に撤廃されている。
 *
 * 独自スキームはページの自動遷移からアプリへ受け渡す作りがあるため、この制限をかけない。
 *
 * 除外したリダイレクト先の App Link は [resolveRedirectAppLinkLaunch] で、遷移を保留して扱う。
 */
internal fun shouldCheckExternalAppForNavigation(
    uri: String,
    isRedirect: Boolean,
): Boolean {
    if (!isHttpUri(uri)) return true
    return !isRedirect
}

/**
 * リダイレクト元と同じドメインへのリダイレクトかどうかを返す。
 *
 * ログイン画面へ回すなど、サイト内でリダイレクトを連ねる作りでは、サイトのドメインごと
 * App Link にしているアプリがあると 1 ホップごとに確認ダイアログが出てしまう。
 * アプリへ渡すかどうかはドメインをまたいだときに 1 回聞けば足りるため、同じドメイン内は判定しない。
 * Firefox Android の AppLinksInterceptor と同じく www. などの接頭辞は同一視する。
 */
internal fun isSameDomainRedirect(
    previousUri: String?,
    uri: String,
): Boolean {
    if (previousUri == null) return false
    val previousDomain = normalizedDomainOf(previousUri) ?: return false
    val domain = normalizedDomainOf(uri) ?: return false
    return previousDomain == domain
}

private fun normalizedDomainOf(uri: String): String? {
    if (!isHttpUri(uri)) return null
    val host = runCatching { Uri.parse(uri).host }.getOrNull()
        ?.lowercase(Locale.US)
        ?.takeIf { it.isNotBlank() }
        ?: return null
    val prefix = sameDomainHostPrefixes.firstOrNull { host.startsWith(it) }
    return if (prefix == null) host else host.removePrefix(prefix)
}

private val sameDomainHostPrefixes = listOf("www.", "m.", "mobile.")

/**
 * 確認ダイアログで開かないを選んだときに記録し、以降の要求と照合するドメインを返す。
 *
 * App Link はリンク先のドメインで扱う。独自スキームはリンク先にドメインがなく、アプリへの
 * 受け渡しを繰り返すのは要求したページのため、そのページのドメインで扱う。
 */
internal fun externalAppDeclineDomainOf(
    sourceUri: String,
    requestingPageUri: String?,
): String? {
    if (isHttpUri(sourceUri)) return normalizedDomainOf(sourceUri)
    if (requestingPageUri == null) return null
    return normalizedDomainOf(requestingPageUri)
}

/**
 * 開かないを選んだドメインへの起動要求を、確認ダイアログを出さない動作へ置き換える。
 *
 * 独自スキームの fallback URL は App Link のこともあるため、[ExternalAppNavigationAction.OpenFallback] で
 * 読み込むと fallback 側の確認が出てしまう。開かないを選んだときと同じ経路で読み込ませる。
 */
internal fun ExternalAppNavigationAction.Launch.toDeclinedAction(): ExternalAppNavigationAction {
    if (isHttpUri(request.sourceUri)) return ExternalAppNavigationAction.AllowInBrowser
    return ExternalAppNavigationAction.Declined(request)
}

/**
 * リダイレクト先の http/https が App Link の場合に、アプリを開く要求を返す。
 *
 * マイナポータルのログインのように、ボタンからサーバーのリダイレクトを経てアプリの App Link へ
 * 渡す作りがあるため。
 */
internal fun resolveRedirectAppLinkLaunch(
    context: Context,
    uri: String,
): PendingExternalAppLaunch? {
    if (!isHttpUri(uri)) return null
    val action = resolveExternalAppNavigationAction(context, uri)
    return (action as? ExternalAppNavigationAction.Launch)?.request
}
