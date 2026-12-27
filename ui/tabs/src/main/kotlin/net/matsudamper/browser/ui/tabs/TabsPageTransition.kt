package net.matsudamper.browser.ui.tabs

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import kotlin.math.roundToInt
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * タブ一覧を開く直前まで表示していたページ。
 * タブ一覧はこのページを選択中タブのカードへ縮小させながら現れる。
 *
 * @param image ページの見た目。取得できなかった場合は null で完了する
 */
@Stable
class TabsScreenOpeningPage(
    val boundsInWindow: Rect,
    val image: Deferred<ImageBitmap?>,
)

/**
 * ページとタブ一覧のカードの間で拡大縮小する遷移の状態。
 * タブ一覧が表示されていない間も、ページの表示位置を覚えておくために保持し続ける。
 */
@Stable
class TabsScreenTransitionState {
    internal var openingPage: TabsScreenOpeningPage? by mutableStateOf(null)
        private set

    internal var backGesture: TabsBackGesture? by mutableStateOf(null)
        private set

    private var pageBoundsInWindow: Rect? by mutableStateOf(null)
    private val tabCardPreviews = mutableStateMapOf<String, TabCardPreview>()

    internal val tabCardPreviewRegistry = object : TabCardPreviewRegistry {
        override fun previewListener(tabId: String): TabCardPreviewListener {
            return tabCardPreviews.getOrPut(tabId) { TabCardPreview() }
        }

        override fun removePreview(tabId: String) {
            tabCardPreviews.remove(tabId)
        }
    }

    /** タブ一覧を開く直前に呼ぶ。次に表示されるタブ一覧は [page] をカードへ縮小させながら現れる */
    fun open(page: TabsScreenOpeningPage?) {
        openingPage = page
        if (page != null) {
            pageBoundsInWindow = page.boundsInWindow
        }
    }

    /**
     * タブ一覧を閉じて [tabId] のページを表示するとき、カードをページへ拡大する遷移を再生できるか。
     * true の場合、タブ一覧を [TabsScreenTransitionDefaults.EXPAND_HOLD_MILLIS] の間は最前面に残す必要がある。
     */
    fun canExpandToPage(tabId: String): Boolean = expandingPage(tabId) != null

    /**
     * [tabId] のページへ戻るジェスチャーに合わせて、カードをページへ拡大させる。[progress] が完了するまで中断する。
     * 戻る操作が確定したら、呼び出し側は中断から戻った直後にタブ一覧を閉じる。キャンセルされるとカードへ戻る。
     *
     * @param progress ジェスチャーの進み具合。0 から 1
     */
    suspend fun followBackGesture(tabId: String, progress: Flow<Float>) {
        val gesture = TabsBackGesture(tabId)
        openingPage = null
        backGesture = gesture
        try {
            progress.collect { gesture.progress = it }
        } finally {
            if (backGesture === gesture) {
                backGesture = null
            }
        }
    }

    internal fun consumeOpeningPage() {
        openingPage = null
    }

    internal fun cardPreviewBoundsInWindow(tabId: String): Rect? = tabCardPreviews[tabId]?.boundsInWindow

    internal fun expandingPage(tabId: String): TabsPageSnapshot? {
        val pageBounds = pageBoundsInWindow ?: return null
        val image = tabCardPreviews[tabId]?.image ?: return null
        return TabsPageSnapshot(image = image.asImageBitmap(), pageBoundsInWindow = pageBounds)
    }

    private class TabCardPreview : TabCardPreviewListener {
        var boundsInWindow: Rect? by mutableStateOf(null)
        var image: Bitmap? by mutableStateOf(null)

        override fun onPositioned(boundsInWindow: Rect) {
            this.boundsInWindow = boundsInWindow
        }

        override fun onImageChanged(image: Bitmap?) {
            this.image = image
        }
    }
}

@Stable
internal class TabsBackGesture(val tabId: String) {
    var progress: Float by mutableFloatStateOf(0f)
}

object TabsScreenTransitionDefaults {
    /**
     * [TabsScreenOpeningPage] を渡してタブ一覧を開いてから、タブ一覧が不透明になるまでの最大時間。
     * この間は直前のページを背後に表示し続ける必要がある。
     */
    const val SHRINK_HOLD_MILLIS: Int = PAGE_IMAGE_WAIT_MILLIS + CONTENT_FADE_MILLIS + 50

    /** タブ一覧を閉じてから、カードがページの大きさへ拡大し終えるまでの時間 */
    const val EXPAND_HOLD_MILLIS: Int = PAGE_RESIZE_MILLIS
}

@Stable
internal interface TabCardPreviewRegistry {
    fun previewListener(tabId: String): TabCardPreviewListener
    fun removePreview(tabId: String)
}

@Stable
internal interface TabCardPreviewListener {
    fun onPositioned(boundsInWindow: Rect)
    fun onImageChanged(image: Bitmap?)
}

internal object PreviewTabCardPreviewRegistry : TabCardPreviewRegistry, TabCardPreviewListener {
    override fun previewListener(tabId: String): TabCardPreviewListener = this
    override fun removePreview(tabId: String) = Unit
    override fun onPositioned(boundsInWindow: Rect) = Unit
    override fun onImageChanged(image: Bitmap?) = Unit
}

private const val PAGE_IMAGE_WAIT_MILLIS: Int = 200
private const val CONTENT_FADE_MILLIS: Int = 100
private const val CARD_POSITION_WAIT_MILLIS: Int = 1500
private const val PAGE_RESIZE_MILLIS: Int = 300
private const val MIN_PAGE_RESIZE_MILLIS: Int = 150
private const val BACK_GESTURE_CANCEL_MILLIS: Int = 200
private const val SMOOTH_FRAME_MILLIS: Long = 32
private const val NANOS_PER_MILLI: Long = 1_000_000

internal class TabsPageSnapshot(
    val image: ImageBitmap,
    val pageBoundsInWindow: Rect,
)

@Stable
internal class TabsPageTransitionAnimation(playsOpening: Boolean) {
    val contentAlpha = Animatable(if (playsOpening) 0f else 1f)

    /** 0 でページの大きさ、1 でカードのプレビューの大きさ */
    val cardFraction = Animatable(0f)

    val imageAlpha = Animatable(1f)

    var transitionImage: TabsPageSnapshot? by mutableStateOf(null)
        private set

    /** タブ一覧が見えていない、または画像に覆われている間は、見えていないカードを操作させない */
    val blocksInput: Boolean by derivedStateOf { contentAlpha.value < 1f || transitionImage != null }

    suspend fun playOpening(openingPage: TabsScreenOpeningPage, cardBoundsInWindow: () -> Rect?) {
        val image = withTimeoutOrNull(PAGE_IMAGE_WAIT_MILLIS.toLong()) { openingPage.image.await() }
        if (image != null) {
            cardFraction.snapTo(0f)
            imageAlpha.snapTo(1f)
            transitionImage = TabsPageSnapshot(image = image, pageBoundsInWindow = openingPage.boundsInWindow)
        }
        coroutineScope {
            launch { contentAlpha.animateTo(1f, tween(CONTENT_FADE_MILLIS)) }
            if (image != null) {
                launch {
                    // 起動直後などタブ一覧の読み込みに時間がかかる間は、ページの画像を全画面のまま見せて待つ
                    val cardPositioned = withTimeoutOrNull(CARD_POSITION_WAIT_MILLIS.toLong()) {
                        snapshotFlow(cardBoundsInWindow).filterNotNull().first()
                    } != null
                    if (cardPositioned) {
                        cardFraction.animateTo(1f, awaitSmoothResizeSpec(minMillis = MIN_PAGE_RESIZE_MILLIS))
                    } else {
                        imageAlpha.animateTo(0f, tween(CONTENT_FADE_MILLIS))
                    }
                }
            }
        }
        transitionImage = null
    }

    suspend fun playClosing(expandingPage: TabsPageSnapshot?) {
        contentAlpha.snapTo(1f)
        if (expandingPage == null) {
            transitionImage = null
        } else {
            showExpandingPage(expandingPage)
            // NavDisplay が EXPAND_HOLD_MILLIS でタブ一覧を消すため、残り時間が短くてもその中で拡大し終える
            cardFraction.animateTo(0f, awaitSmoothResizeSpec(minMillis = 0))
        }
    }

    suspend fun followBackGesture(expandingPage: TabsPageSnapshot, progress: () -> Float) {
        contentAlpha.snapTo(1f)
        showExpandingPage(expandingPage)
        val startCardFraction = cardFraction.value
        snapshotFlow(progress).collect { cardFraction.snapTo(startCardFraction * (1f - it)) }
    }

    suspend fun settleToTabs() {
        contentAlpha.snapTo(1f)
        if (transitionImage != null) {
            cardFraction.animateTo(1f, tween(BACK_GESTURE_CANCEL_MILLIS))
            transitionImage = null
        }
    }

    /** 拡大縮小の途中から呼ばれた場合は、見た目が飛ばないようその大きさから続ける */
    private suspend fun showExpandingPage(expandingPage: TabsPageSnapshot) {
        if (transitionImage == null) {
            cardFraction.snapTo(1f)
        }
        imageAlpha.snapTo(1f)
        transitionImage = expandingPage
    }

    /**
     * 画面の構築で詰まったフレームの最中に始めると動きが飛んで見えるため、フレームが間に合うようになるまで待つ。
     * 待った分だけ拡大縮小を短くし、遷移全体の時間は [PAGE_RESIZE_MILLIS] から延ばさない。
     */
    private suspend fun awaitSmoothResizeSpec(minMillis: Int): TweenSpec<Float> {
        val firstFrameNanos = withFrameNanos { it }
        var previousFrameNanos = firstFrameNanos
        var waitedMillis = 0L
        var lastFrameMillis = 0L
        while (waitedMillis < PAGE_RESIZE_MILLIS - MIN_PAGE_RESIZE_MILLIS) {
            val frameNanos = withFrameNanos { it }
            lastFrameMillis = (frameNanos - previousFrameNanos) / NANOS_PER_MILLI
            waitedMillis = (frameNanos - firstFrameNanos) / NANOS_PER_MILLI
            previousFrameNanos = frameNanos
            if (lastFrameMillis <= SMOOTH_FRAME_MILLIS) break
        }
        // animateTo は次のフレームから動き始めるため、その1フレーム分も差し引く
        val remainingMillis = PAGE_RESIZE_MILLIS - waitedMillis - lastFrameMillis
        return tween(
            durationMillis = remainingMillis.toInt().coerceAtLeast(minMillis),
            easing = FastOutSlowInEasing,
        )
    }
}

@Composable
internal fun TabsPageTransitionImage(
    transitionImage: TabsPageSnapshot,
    cardBoundsInWindow: () -> Rect?,
    cardFraction: () -> Float,
    alpha: () -> Float,
    modifier: Modifier = Modifier,
) {
    Image(
        bitmap = transitionImage.image,
        contentDescription = null,
        // カードの大きさのときにカードのプレビューと同じ見え方になるよう、TabCard と同じ切り抜きにする
        contentScale = ContentScale.Crop,
        alignment = TabsLayoutDefaults.previewAlignment,
        modifier = modifier
            .layout { measurable, constraints ->
                val boundsInWindow = lerp(
                    transitionImage.pageBoundsInWindow,
                    cardBoundsInWindow() ?: transitionImage.pageBoundsInWindow,
                    cardFraction(),
                )
                val placeable = measurable.measure(
                    Constraints.fixed(
                        width = boundsInWindow.width.roundToInt().coerceAtLeast(0),
                        height = boundsInWindow.height.roundToInt().coerceAtLeast(0),
                    ),
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val originInWindow = coordinates?.positionInWindow() ?: Offset.Zero
                    placeable.place(
                        x = (boundsInWindow.left - originInWindow.x).roundToInt(),
                        y = (boundsInWindow.top - originInWindow.y).roundToInt(),
                    )
                }
            }
            .graphicsLayer {
                this.alpha = alpha()
                clip = true
                shape = RoundedCornerShape(lerp(0.dp, TabsLayoutDefaults.previewCornerRadius, cardFraction()))
            },
    )
}

@Composable
@Preview(name = "ページとカードの間で拡大縮小する途中", widthDp = 360, heightDp = 640)
private fun PreviewTabsPageTransitionImage() {
    val density = LocalDensity.current
    val pageBounds = with(density) { Rect(0f, 56.dp.toPx(), 360.dp.toPx(), 640.dp.toPx()) }
    val cardPreviewBounds = with(density) {
        Rect(16.dp.toPx(), 160.dp.toPx(), 170.dp.toPx(), 270.dp.toPx())
    }
    val image = remember(pageBounds) {
        previewPageImage(size = pageBounds.size, density = density)
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        TabsPageTransitionImage(
            transitionImage = TabsPageSnapshot(image = image, pageBoundsInWindow = pageBounds),
            cardBoundsInWindow = { cardPreviewBounds },
            cardFraction = { 0.5f },
            alpha = { 1f },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

internal fun previewPageImage(size: Size, density: Density): ImageBitmap {
    return ImageBitmap(size.width.roundToInt(), size.height.roundToInt()).also { bitmap ->
        CanvasDrawScope().draw(
            density = density,
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(bitmap),
            size = size,
        ) {
            drawRect(Brush.verticalGradient(listOf(Color(0xFF1565C0), Color(0xFFFFB300))))
            drawRect(Color.Red, size = Size(size.width, 48.dp.toPx()))
            drawCircle(Color.White, radius = size.minDimension / 4)
        }
    }
}
