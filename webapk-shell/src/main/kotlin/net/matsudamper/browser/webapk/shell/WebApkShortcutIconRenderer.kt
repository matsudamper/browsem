package net.matsudamper.browser.webapk.shell

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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

    fun renderSettingsIcon(): Icon {
        return render { canvas ->
            canvas.drawColor(Color.WHITE)
            val inset = (ICON_SIZE - SETTINGS_MARK_SIZE) / 2
            val settingsMark = requireNotNull(context.getDrawable(R.drawable.ic_settings)).mutate()
            settingsMark.setTint(Color.DKGRAY)
            settingsMark.setBounds(inset, inset, inset + SETTINGS_MARK_SIZE, inset + SETTINGS_MARK_SIZE)
            settingsMark.draw(canvas)
        }
    }

    private fun render(draw: (Canvas) -> Unit): Icon {
        val bitmap = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap))
        return Icon.createWithAdaptiveBitmap(bitmap)
    }

    private companion object {
        private const val ICON_SIZE = 432

        // アダプティブアイコンで見えるのは、中央の 3 分の 2 だけ
        private const val SETTINGS_MARK_SIZE = 176
    }
}
