package net.matsudamper.browser.ui.tabs

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import kotlin.math.roundToInt
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.coroutineScope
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

object TabsScreenOpeningDefaults {
    /**
     * [TabsScreenOpeningPage] を渡してタブ一覧を開いてから、タブ一覧が不透明になるまでの最大時間。
     * この間は直前のページを背後に表示し続ける必要がある。
     */
    const val PAGE_HOLD_MILLIS: Int = PAGE_IMAGE_WAIT_MILLIS + CONTENT_FADE_MILLIS + 50
}

private const val PAGE_IMAGE_WAIT_MILLIS: Int = 200
private const val CONTENT_FADE_MILLIS: Int = 100
private const val PAGE_SHRINK_MILLIS: Int = 300

@Stable
internal class TabsOpeningAnimationState(playsOpening: Boolean) {
    val contentAlpha = Animatable(if (playsOpening) 0f else 1f)
    val shrinkProgress = Animatable(0f)

    var selectedTabPreviewBoundsInWindow: Rect? by mutableStateOf(null)

    var shrinkingPage: ShrinkingPage? by mutableStateOf(null)
        private set

    suspend fun play(openingPage: TabsScreenOpeningPage) {
        val image = withTimeoutOrNull(PAGE_IMAGE_WAIT_MILLIS.toLong()) {
            val image = openingPage.image.await()
            if (image != null) {
                snapshotFlow { selectedTabPreviewBoundsInWindow }.filterNotNull().first()
            }
            image
        }
        if (image != null) {
            shrinkingPage = ShrinkingPage(image = image, boundsInWindow = openingPage.boundsInWindow)
        }
        coroutineScope {
            launch { contentAlpha.animateTo(1f, tween(CONTENT_FADE_MILLIS)) }
            if (image != null) {
                launch {
                    shrinkProgress.animateTo(1f, tween(PAGE_SHRINK_MILLIS, easing = FastOutSlowInEasing))
                }
            }
        }
        shrinkingPage = null
    }

    suspend fun skip() {
        shrinkingPage = null
        contentAlpha.snapTo(1f)
    }

    class ShrinkingPage(
        val image: ImageBitmap,
        val boundsInWindow: Rect,
    )
}

@Composable
internal fun TabsOpeningShrinkingPage(
    page: TabsOpeningAnimationState.ShrinkingPage,
    targetBoundsInWindow: () -> Rect?,
    progress: () -> Float,
    modifier: Modifier = Modifier,
) {
    Image(
        bitmap = page.image,
        contentDescription = null,
        // 縮小し終えたときにカードのプレビューと同じ見え方になるよう、TabCard と同じ切り抜きにする
        contentScale = ContentScale.Crop,
        modifier = modifier
            .layout { measurable, constraints ->
                val boundsInWindow = lerp(
                    page.boundsInWindow,
                    targetBoundsInWindow() ?: page.boundsInWindow,
                    progress(),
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
                clip = true
                shape = RoundedCornerShape(lerp(0.dp, TabsLayoutDefaults.previewCornerRadius, progress()))
            },
    )
}

@Composable
@Preview(name = "ページがカードへ縮小する途中", widthDp = 360, heightDp = 640)
private fun PreviewTabsOpeningShrinkingPage() {
    val density = LocalDensity.current
    val pageBounds = with(density) { Rect(0f, 56.dp.toPx(), 360.dp.toPx(), 640.dp.toPx()) }
    val cardPreviewBounds = with(density) {
        Rect(16.dp.toPx(), 160.dp.toPx(), 170.dp.toPx(), 270.dp.toPx())
    }
    val image = remember(pageBounds) {
        ImageBitmap(pageBounds.width.roundToInt(), pageBounds.height.roundToInt()).also { bitmap ->
            CanvasDrawScope().draw(
                density = density,
                layoutDirection = LayoutDirection.Ltr,
                canvas = Canvas(bitmap),
                size = pageBounds.size,
            ) {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF1565C0), Color(0xFFFFB300))))
                drawCircle(Color.White, radius = size.minDimension / 4)
            }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        TabsOpeningShrinkingPage(
            page = TabsOpeningAnimationState.ShrinkingPage(image = image, boundsInWindow = pageBounds),
            targetBoundsInWindow = { cardPreviewBounds },
            progress = { 0.5f },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
