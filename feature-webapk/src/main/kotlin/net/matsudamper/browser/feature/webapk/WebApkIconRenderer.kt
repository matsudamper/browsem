package net.matsudamper.browser.feature.webapk

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import java.io.ByteArrayOutputStream
import kotlin.math.max

/** アダプティブアイコンの前景 PNG を作る */
internal object WebApkIconRenderer {
    private const val FOREGROUND_SIZE = 432

    // 108dp 中の中央 72dp だけが表示されるため、丸く切り抜かれても欠けにくい 54dp に収める
    private const val CONTENT_SIZE = FOREGROUND_SIZE / 2f

    fun render(icon: Bitmap): ByteArray {
        val scale = CONTENT_SIZE / max(icon.width, icon.height)
        val left = (FOREGROUND_SIZE - icon.width * scale) / 2f
        val top = (FOREGROUND_SIZE - icon.height * scale) / 2f
        return renderForeground { canvas ->
            canvas.drawBitmap(
                icon,
                null,
                RectF(left, top, FOREGROUND_SIZE - left, FOREGROUND_SIZE - top),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
        }
    }

    fun render(icon: Drawable): ByteArray = render(icon.toBitmap(FOREGROUND_SIZE, FOREGROUND_SIZE))

    /** 以前に [render] で作った前景を、大きさを変えずに書き出す */
    fun copyForeground(icon: AdaptiveIconDrawable): ByteArray {
        return renderForeground { canvas ->
            canvas.drawBitmap(icon.foreground.toBitmap(FOREGROUND_SIZE, FOREGROUND_SIZE), 0f, 0f, null)
        }
    }

    private fun renderForeground(draw: (Canvas) -> Unit): ByteArray {
        val foreground = createBitmap(FOREGROUND_SIZE, FOREGROUND_SIZE)
        draw(Canvas(foreground))
        return ByteArrayOutputStream().use { output ->
            foreground.compress(Bitmap.CompressFormat.PNG, 100, output)
            output.toByteArray()
        }
    }
}
