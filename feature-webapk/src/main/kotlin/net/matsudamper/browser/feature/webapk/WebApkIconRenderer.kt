package net.matsudamper.browser.feature.webapk

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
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

    private const val VISIBLE_SIZE = FOREGROUND_SIZE * 72 / 108f

    fun render(icon: WebApkIcon): ByteArray {
        return if (icon.isMaskable) renderMaskable(icon.bitmap) else renderPadded(icon.bitmap)
    }

    fun render(icon: Drawable): ByteArray = renderPadded(icon.toBitmap(FOREGROUND_SIZE, FOREGROUND_SIZE))

    /** 表示される範囲いっぱいに描く。ランチャーの動きで外側が見えても途切れないよう、下に引き伸ばしたものを敷く */
    private fun renderMaskable(icon: Bitmap): ByteArray {
        val margin = (FOREGROUND_SIZE - VISIBLE_SIZE) / 2f
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        return renderForeground { canvas ->
            canvas.drawBitmap(icon, null, RectF(0f, 0f, FOREGROUND_SIZE.toFloat(), FOREGROUND_SIZE.toFloat()), paint)
            canvas.drawBitmap(icon, null, RectF(margin, margin, FOREGROUND_SIZE - margin, FOREGROUND_SIZE - margin), paint)
        }
    }

    private fun renderPadded(icon: Bitmap): ByteArray {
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

    /** ショートカット用に、背景まで含めて描く */
    fun renderWithBackground(icon: WebApkIcon): ByteArray {
        val foreground = render(icon)
        return renderForeground { canvas ->
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(BitmapFactory.decodeByteArray(foreground, 0, foreground.size), 0f, 0f, null)
        }
    }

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
