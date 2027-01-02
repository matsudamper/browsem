package net.matsudamper.browser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.Charset
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.matsudamper.browser.feature.webapk.WebApkDisplay
import net.matsudamper.browser.feature.webapk.WebApkIcon
import net.matsudamper.browser.feature.webapk.WebApkShareTarget
import net.matsudamper.browser.feature.webapk.WebApkShortcut
import org.json.JSONObject

/**
 * @param iconUrls マニフェストが指定するアプリのアイコン。使いたい順に並ぶ
 * @param isComplete サイトのマニフェストと、そこで指定された maskable アイコンやショートカットのアイコンを取得できたか
 */
internal data class WebAppManifestInfo(
    val links: WebAppManifestLinks,
    val maskableIcon: Bitmap?,
    val shortcuts: List<WebApkShortcut>,
    val shareTarget: WebApkShareTarget?,
    val display: WebApkDisplay,
    val iconUrls: List<String>,
    val isComplete: Boolean,
)

internal object HomeScreenIconFetcher {
    private const val CONNECTION_TIMEOUT_MS = 2500
    private const val FETCH_TIMEOUT_MS = 8000
    private const val MAX_HTML_BYTES = 256 * 1024
    private const val MAX_ICON_IMAGE_BYTES = 2 * 1024 * 1024
    private const val MAX_DECODED_ICON_DIMENSION = 1024
    private const val MAX_SHORTCUT_ICON_SIZE = 192
    private const val MAX_ICON_FETCH_ATTEMPTS = 20
    private const val APPLE_TOUCH_ICON_DEFAULT_SIZE = 180
    private const val USER_AGENT = "Mozilla/5.0 (Android) Browsem"

    private val linkTagRegex = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val inactiveMarkupRegex = Regex(
        """<!--.*?-->|<script\b.*?</script\s*>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val attributeRegex =
        Regex("""([A-Za-z_:][-A-Za-z0-9_:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))""")
    private val iconSizeRegex = Regex("""(\d+)x(\d+)""", RegexOption.IGNORE_CASE)

    suspend fun fetchIcon(pageUrl: String, webAppManifestJson: String?): Bitmap? {
        return withContext(Dispatchers.IO) {
            withTimeoutOrNull(FETCH_TIMEOUT_MS.toLong()) {
                // runInterruptible でブロッキング I/O を包むと、キャンセル時にスレッドが
                // interrupt され HttpURLConnection の読み書きが中断される。
                runInterruptible {
                    fetchIconBlocking(pageUrl, webAppManifestJson)
                }
            }
        }
    }

    /** マニフェストの取得や解釈に失敗したら、マニフェストの無いページとして扱う */
    suspend fun fetchManifest(pageUrl: String, webAppManifestJson: String?): WebAppManifestInfo {
        val manifestTexts = fetchManifestTexts(pageUrl, webAppManifestJson)
        val manifest = manifestTexts?.manifest
        val manifestJson = manifest?.let { runCatching { JSONObject(it.body) }.getOrNull() }
        val links = if (manifest != null && manifestJson != null) {
            WebAppManifestLinks.parse(
                manifest = manifestJson,
                manifestUrl = manifest.finalUri.toString(),
                pageUrl = pageUrl,
            )
        } else {
            null
        }
        val resolvedLinks = links ?: WebAppManifestLinks.ofPage(pageUrl)
        val originalManifest = manifestTexts?.originalManifest
        val originalManifestJson = originalManifest?.let { runCatching { JSONObject(it.body) }.getOrNull() }
        val originalManifestUrl = originalManifest?.finalUri?.toString().orEmpty()
        // アイコンの取得が時間切れになっても開始ページと範囲は使えるよう、別に取得する
        val iconCandidates = manifest?.let { parseSortedIconCandidates(it) }.orEmpty()
        val maskableIconCandidates = iconCandidates.filter { it.isMaskable }
        val maskableIcon = runInterruptibleWithTimeout {
            maskableIconCandidates.firstNotNullOfOrNull { fetchBitmap(it.url) }
        }
        val shortcuts = originalManifestJson?.let { json ->
            parseManifestShortcuts(manifest = json, manifestUrl = originalManifestUrl, links = resolvedLinks)
                .map { shortcut -> fetchShortcutIcon(shortcut, originalManifest) }
        }.orEmpty()
        return WebAppManifestInfo(
            links = resolvedLinks,
            maskableIcon = maskableIcon,
            shortcuts = shortcuts.map { it.shortcut },
            display = parseManifestDisplay(
                manifest = manifestJson ?: JSONObject(),
                hexColorFormat = if (webAppManifestJson == null) ManifestHexColorFormat.CSS else ManifestHexColorFormat.GECKO_VIEW,
            ),
            iconUrls = iconCandidates.map { it.url },
            isComplete = originalManifestJson != null &&
                (maskableIconCandidates.isEmpty() || maskableIcon != null) &&
                shortcuts.none { it.isIconMissing },
            shareTarget = originalManifestJson?.let { json ->
                parseManifestShareTarget(manifest = json, manifestUrl = originalManifestUrl, links = resolvedLinks)
            },
        )
    }

    /** @return 取得できなければ null */
    suspend fun fetchFirstIcon(iconUrls: List<String>): Bitmap? {
        return runInterruptibleWithTimeout {
            iconUrls.take(MAX_ICON_FETCH_ATTEMPTS).firstNotNullOfOrNull { fetchBitmap(it) }?.scaleForShortcut()
        }
    }

    private suspend fun fetchShortcutIcon(shortcut: WebAppManifestShortcut, manifest: FetchedText): FetchedShortcut {
        val candidates = parseSortedIconCandidates(manifest.copy(body = shortcut.json.toString()))
        val icon = runInterruptibleWithTimeout {
            candidates.firstNotNullOfOrNull { candidate ->
                fetchBitmap(candidate.url)?.let { WebApkIcon(bitmap = it, isMaskable = candidate.isMaskable) }
            }
        }
        return FetchedShortcut(
            shortcut = WebApkShortcut(name = shortcut.name, url = shortcut.url, icon = icon),
            isIconMissing = candidates.isNotEmpty() && icon == null,
        )
    }

    private suspend fun <T> runInterruptibleWithTimeout(block: () -> T?): T? {
        return withContext(Dispatchers.IO) {
            withTimeoutOrNull(FETCH_TIMEOUT_MS.toLong()) {
                runInterruptible { block() }
            }
        }
    }

    private suspend fun fetchManifestTexts(pageUrl: String, webAppManifestJson: String?): ManifestTexts? {
        val pageUri = runCatching { URI(pageUrl) }.getOrNull() ?: return null
        if (!pageUri.isHttpUri() || pageUri.host.isNullOrBlank()) return null

        // ページの取得が時間切れになっても Gecko から受け取ったマニフェストは使えるよう、取得だけに制限時間を設ける
        val manifestUrl = runInterruptibleWithTimeout {
            fetchText(pageUri.toString(), MAX_HTML_BYTES)
                ?.let { parseHtmlIconCandidates(it.body, it.finalUri) }
                ?.manifestUrls
                ?.firstOrNull()
        }
        val originalManifest = manifestUrl?.let { url -> runInterruptibleWithTimeout { fetchText(url, MAX_HTML_BYTES) } }
        val manifest = if (webAppManifestJson != null) {
            FetchedText(
                body = webAppManifestJson,
                finalUri = manifestUrl?.let { URI(it) } ?: pageUri,
            )
        } else {
            originalManifest
        }
        return manifest?.let { ManifestTexts(manifest = it, originalManifest = originalManifest) }
    }

    private fun parseSortedIconCandidates(manifest: FetchedText): List<IconCandidate> {
        return parseManifestIconCandidates(
            manifestJson = manifest.body,
            fallbackBaseUri = manifest.finalUri,
            source = IconSource.LinkedManifest,
        )
            .map { it.withScalableSize() }
            .sortedByDescending { it.size }
    }

    private fun fetchIconBlocking(pageUrl: String, webAppManifestJson: String?): Bitmap? {
        val pageUri = runCatching { URI(pageUrl) }.getOrNull() ?: return null
        if (!pageUri.isHttpUri() || pageUri.host.isNullOrBlank()) return null

        val pageHtmlIcons = fetchText(pageUri.toString(), MAX_HTML_BYTES)
            ?.let { parseHtmlIconCandidates(it.body, it.finalUri) }
            ?: HtmlIconCandidates()
        val storedManifestBaseUri = pageHtmlIcons.manifestUrls
            .firstNotNullOfOrNull { manifestUrl ->
                runCatching { URI(manifestUrl) }
                    .getOrNull()
                    ?.takeIf { it.isHttpUri() }
            }
            ?: pageUri
        val storedManifestIcons = parseManifestIconCandidates(
            manifestJson = webAppManifestJson,
            fallbackBaseUri = storedManifestBaseUri,
            source = IconSource.StoredManifest,
        )
        val linkedManifestIcons = pageHtmlIcons.manifestUrls
            .take(2)
            .flatMap { manifestUrl ->
                val fetched = fetchText(manifestUrl, MAX_HTML_BYTES) ?: return@flatMap listOf()
                parseManifestIconCandidates(
                    manifestJson = fetched.body,
                    // redirect 後の最終 URL を基準にしないと、/manifest.webmanifest →
                    // /app/manifest.webmanifest のように別ディレクトリへ飛んだ場合に
                    // 相対 src の解決先が元 URL のディレクトリになり、実在しない URL になってしまう。
                    fallbackBaseUri = fetched.finalUri,
                    source = IconSource.LinkedManifest,
                )
            }
        val candidates = buildList {
            addAll(storedManifestIcons)
            addAll(linkedManifestIcons)
            addAll(pageHtmlIcons.icons)
            addAll(fallbackIconCandidates(pageUri))
        }
            .map { it.withScalableSize() }
            .distinctBy { it.url }
            .sortedWith(
                compareByDescending<IconCandidate> { it.source.priority }
                    .thenByDescending { it.size },
            )

        for (candidate in candidates.take(MAX_ICON_FETCH_ATTEMPTS)) {
            if (Thread.currentThread().isInterrupted) break
            val bitmap = fetchBitmap(candidate.url) ?: continue
            return bitmap.scaleForShortcut()
        }
        return null
    }

    private fun parseHtmlIconCandidates(html: String, pageUri: URI): HtmlIconCandidates {
        val icons = mutableListOf<IconCandidate>()
        val manifestUrls = mutableListOf<String>()
        linkTagRegex.findAll(html.replace(inactiveMarkupRegex, "")).forEach { result ->
            val attributes = parseAttributes(result.value)
            val relValues = attributes["rel"]
                ?.lowercase(Locale.US)
                ?.split(Regex("""\s+"""))
                ?.filter { it.isNotBlank() }
                ?.toSet()
                ?: return@forEach
            val href = attributes["href"]?.takeIf { it.isNotBlank() } ?: return@forEach
            if ("manifest" in relValues) {
                val manifestUrl = resolveUrl(pageUri, href)
                if (manifestUrl != null) {
                    manifestUrls.add(manifestUrl)
                }
            }
            if (relValues.any { it == "icon" || it == "apple-touch-icon" || it == "apple-touch-icon-precomposed" }) {
                val url = resolveUrl(pageUri, href) ?: return@forEach
                val declaredSize = parseIconSize(attributes["sizes"])
                val isAppleTouchIcon = relValues.any {
                    it == "apple-touch-icon" || it == "apple-touch-icon-precomposed"
                }
                // apple-touch-icon は sizes 未指定でも 180x180 が標準。
                // favicon.ico (32x32 程度) より優先するためデフォルトサイズを補完する。
                val effectiveSize = if (declaredSize == 0 && isAppleTouchIcon) {
                    APPLE_TOUCH_ICON_DEFAULT_SIZE
                } else {
                    declaredSize
                }
                icons += IconCandidate(
                    url = url,
                    size = effectiveSize,
                    type = attributes["type"],
                    source = IconSource.Html,
                    isMaskable = false,
                )
            }
        }
        return HtmlIconCandidates(
            icons = icons,
            manifestUrls = manifestUrls.distinct(),
        )
    }

    private fun parseAttributes(tag: String): Map<String, String> {
        return attributeRegex.findAll(tag).associate { result ->
            val key = result.groupValues[1].lowercase(Locale.US)
            val value = result.groupValues.drop(2).firstOrNull { it.isNotEmpty() }.orEmpty()
            key to value
        }
    }

    private fun parseManifestIconCandidates(
        manifestJson: String?,
        fallbackBaseUri: URI,
        source: IconSource,
    ): List<IconCandidate> {
        if (manifestJson.isNullOrBlank()) return listOf()
        val manifest = runCatching { JSONObject(manifestJson) }.getOrNull() ?: return listOf()
        val manifestBaseUri = manifest.optString("href")
            .takeIf { it.isNotBlank() }
            ?.let { resolveUrl(fallbackBaseUri, it) }
            ?.let { runCatching { URI(it) }.getOrNull() }
            ?: fallbackBaseUri
        val icons = manifest.optJSONArray("icons") ?: return listOf()
        return buildList {
            for (index in 0 until icons.length()) {
                val icon = icons.optJSONObject(index) ?: continue
                val purposeTokens = parseManifestIconPurposes(icon)
                // purpose が monochrome だけを含む場合はショートカット用途に使えないのでスキップする。
                // "any monochrome" のように他の用途も含むアイコンは候補として残す。
                if (purposeTokens != null &&
                    "monochrome" in purposeTokens &&
                    "any" !in purposeTokens &&
                    "maskable" !in purposeTokens
                ) {
                    continue
                }
                val src = icon.optString("src").takeIf { it.isNotBlank() } ?: continue
                val url = resolveUrl(manifestBaseUri, src) ?: continue
                add(
                    IconCandidate(
                        url = url,
                        size = parseIconSize(icon.optString("sizes")),
                        type = icon.optString("type").takeIf { it.isNotBlank() },
                        source = source,
                        isMaskable = purposeTokens != null && "maskable" in purposeTokens,
                    ),
                )
            }
        }
    }

    private fun fallbackIconCandidates(pageUri: URI): List<IconCandidate> {
        val originUri = runCatching { URI("${pageUri.scheme}://${pageUri.rawAuthority}/") }.getOrNull()
            ?: return listOf()
        return listOf(
            "/apple-touch-icon.png",
            "/apple-touch-icon-precomposed.png",
            "/favicon.png",
            "/favicon.ico",
        ).mapNotNull { path ->
            resolveUrl(originUri, path)?.let { url ->
                IconCandidate(
                    url = url,
                    size = 0,
                    type = null,
                    source = IconSource.Fallback,
                    isMaskable = false,
                )
            }
        }
    }

    private fun fetchText(url: String, maxBytes: Int): FetchedText? {
        val connection = openHttpConnection(url, "text/html,application/manifest+json,application/json,*/*")
            ?: return null
        return try {
            if (connection.responseCode !in 200..299) return null
            val bytes = connection.inputStream.use { input ->
                readBoundedBytes(input, maxBytes, rejectOnOverflow = false)
            } ?: return null
            val body = String(bytes, parseCharset(connection.contentType))
            val finalUri = runCatching { connection.url.toURI() }.getOrNull()
                ?.takeIf { it.isHttpUri() }
                ?: return null
            FetchedText(body = body, finalUri = finalUri)
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun fetchBitmap(url: String): Bitmap? {
        val connection = openHttpConnection(url, "image/avif,image/webp,image/png,image/jpeg,image/*,*/*")
            ?: return null
        return try {
            if (connection.responseCode !in 200..299) return null
            val contentType = connection.contentType
                ?.substringBefore(";")
                ?.trim()
                ?.lowercase(Locale.US)
            if (contentType == "image/svg+xml" || isSvgPath(url)) {
                val svgBytes = connection.inputStream.use { input ->
                    readBoundedBytes(input, MAX_ICON_IMAGE_BYTES, rejectOnOverflow = true)
                } ?: return null
                return NetworkLogSvgRenderer.render(
                    source = String(svgBytes, parseCharset(connection.contentType)),
                    maxPixels = MAX_SHORTCUT_ICON_SIZE,
                )
            }
            // ネットワーク越しに任意サイズの画像を渡されうるため、まずバイト列として
            // 上限付きで読み込み、寸法だけ先に取ってからサンプリングしてデコードする。
            val bytes = connection.inputStream.use { input ->
                readBoundedBytes(input, MAX_ICON_IMAGE_BYTES, rejectOnOverflow = true)
            } ?: return null
            decodeBoundedBitmap(bytes)
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun readBoundedBytes(input: InputStream, maxBytes: Int, rejectOnOverflow: Boolean): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var totalBytes = 0
        while (totalBytes < maxBytes) {
            val read = input.read(buffer, 0, minOf(buffer.size, maxBytes - totalBytes))
            if (read <= 0) break
            output.write(buffer, 0, read)
            totalBytes += read
        }
        if (rejectOnOverflow && totalBytes >= maxBytes && input.read() != -1) return null
        return output.toByteArray()
    }

    private fun decodeBoundedBitmap(bytes: ByteArray): Bitmap? {
        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOptions)
        val width = boundsOptions.outWidth
        val height = boundsOptions.outHeight
        if (width <= 0 || height <= 0) return null
        val sampleSize = generateSequence(1) { it * 2 }
            .first { max(width, height) / it <= MAX_DECODED_ICON_DIMENSION }
        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
    }

    private fun openHttpConnection(url: String, accept: String): HttpURLConnection? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (!uri.isHttpUri()) return null
        val connection = runCatching { URL(url).openConnection() as? HttpURLConnection }.getOrNull()
            ?: return null
        connection.instanceFollowRedirects = true
        connection.connectTimeout = CONNECTION_TIMEOUT_MS
        connection.readTimeout = CONNECTION_TIMEOUT_MS
        connection.setRequestProperty("User-Agent", USER_AGENT)
        connection.setRequestProperty("Accept", accept)
        return connection
    }

    private fun parseCharset(contentType: String?): Charset {
        val charsetName = contentType
            ?.split(";")
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("charset=", ignoreCase = true) }
            ?.substringAfter("=")
            ?.trim('"')
        return charsetName
            ?.let { runCatching { Charset.forName(it) }.getOrNull() }
            ?: Charsets.UTF_8
    }

    private fun parseIconSize(sizes: String?): Int {
        if (sizes.isNullOrBlank()) return 0
        return iconSizeRegex.findAll(sizes)
            .mapNotNull { result ->
                val width = result.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                val height = result.groupValues[2].toIntOrNull() ?: return@mapNotNull null
                max(width, height)
            }
            .maxOrNull()
            ?: 0
    }

    private fun resolveUrl(baseUri: URI, rawUrl: String): String? {
        return runCatching { baseUri.resolve(rawUrl).toString() }
            .getOrNull()
            ?.takeIf { resolvedUrl ->
                val uri = runCatching { URI(resolvedUrl) }.getOrNull()
                uri?.isHttpUri() == true
            }
    }

    private fun URI.isHttpUri(): Boolean {
        val normalizedScheme = scheme?.lowercase(Locale.US)
        return normalizedScheme == "http" || normalizedScheme == "https"
    }

    // SVG は sizes 未指定や "any" でも任意の大きさで描画できるため、
    // 小さい favicon.ico より優先されるようにショートカットの最大サイズとして扱う。
    private fun IconCandidate.withScalableSize(): IconCandidate {
        if (size > 0 || !isSvg()) return this
        return copy(size = MAX_SHORTCUT_ICON_SIZE)
    }

    private fun IconCandidate.isSvg(): Boolean {
        val normalizedType = type
            ?.substringBefore(";")
            ?.trim()
            ?.lowercase(Locale.US)
        return normalizedType == "image/svg+xml" || isSvgPath(url)
    }

    private fun isSvgPath(url: String): Boolean {
        val path = runCatching { URI(url).path.orEmpty().lowercase(Locale.US) }.getOrDefault("")
        return path.endsWith(".svg")
    }

    private fun Bitmap.scaleForShortcut(): Bitmap {
        val maxDimension = max(width, height)
        if (maxDimension <= MAX_SHORTCUT_ICON_SIZE) return this
        val scale = MAX_SHORTCUT_ICON_SIZE.toFloat() / maxDimension.toFloat()
        val scaledWidth = (width * scale).roundToInt().coerceAtLeast(1)
        val scaledHeight = (height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(this, scaledWidth, scaledHeight, true)
    }

    private data class FetchedText(
        val body: String,
        val finalUri: URI,
    )

    /**
     * @param manifest Gecko が解釈したマニフェスト。無ければ [originalManifest] と同じ
     * @param originalManifest サイトに置かれたままのマニフェスト。Gecko は shortcuts と share_target を取り除くため、それらはこちらから読む
     */
    private data class ManifestTexts(
        val manifest: FetchedText,
        val originalManifest: FetchedText?,
    )

    /** @param isIconMissing アイコンの指定があるのに取得できなかったか */
    private data class FetchedShortcut(
        val shortcut: WebApkShortcut,
        val isIconMissing: Boolean,
    )

    private data class HtmlIconCandidates(
        val icons: List<IconCandidate> = listOf(),
        val manifestUrls: List<String> = listOf(),
    )

    private data class IconCandidate(
        val url: String,
        val size: Int,
        val type: String?,
        val source: IconSource,
        val isMaskable: Boolean,
    )

    private enum class IconSource(val priority: Int) {
        StoredManifest(priority = 4),
        LinkedManifest(priority = 3),
        Html(priority = 2),
        Fallback(priority = 1),
    }
}

/**
 * 取得したままのマニフェストでは空白区切りの文字列、Gecko が解釈したマニフェストでは配列で入っている。
 * @return 指定が無ければ null
 */
internal fun parseManifestIconPurposes(icon: JSONObject): List<String>? {
    val purposes = icon.optJSONArray("purpose")
    val text = if (purposes == null) {
        icon.optString("purpose")
    } else {
        List(purposes.length()) { purposes.optString(it) }.joinToString(" ")
    }
    return text.lowercase(Locale.US)
        .split(Regex("""\s+"""))
        .filter { it.isNotBlank() }
        .takeIf { it.isNotEmpty() }
}
