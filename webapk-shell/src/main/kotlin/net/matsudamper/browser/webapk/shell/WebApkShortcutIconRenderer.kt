package net.matsudamper.browser.webapk.shell

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Icon

/**
 * 長押しメニューのアイコンを画像にする。
 * OS は更新のたびにリソースをパッケージ名で探し直すが、この APK のパッケージ名は端末上で書き換えられていて見つからず、
 * リソースのまま渡すと標準のアイコンになるため。
 */
internal class WebApkShortcutIconRenderer(private val context: Context) {
    fun renderAppIcon(): Icon {
        return render { canvas ->
            val appIcon = context.getDrawable(context.applicationInfo.icon) as AdaptiveIconDrawable
            listOf(appIcon.background, appIcon.foreground).forEach { layer ->
                layer.setBounds(0, 0, canvas.width, canvas.height)
                layer.draw(canvas)
            }
        }
    }

    private fun render(draw: (Canvas) -> Unit): Icon {
        val bitmap = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap))
        return Icon.createWithAdaptiveBitmap(bitmap)
    }

    private companion object {
        private const val ICON_SIZE = 432
    }
}
