package net.matsudamper.browser.webapk.builder

/** APK のマニフェストに JSON で書き込む値のキーと、APK と本体の間の取り決め */
object WebApkManifestValues {
    const val SHORTCUT_NAME = "name"
    const val SHORTCUT_URL = "url"

    /** 後ろにショートカットの番号と .png を付けて、assets のファイル名にする */
    const val SHORTCUT_ICON_ASSET_PREFIX = "shortcut_icon_"

    const val SHARE_ACTION = "action"
    const val SHARE_TITLE_PARAM = "title"
    const val SHARE_TEXT_PARAM = "text"
    const val SHARE_URL_PARAM = "url"

    const val DISPLAY_MODE = "mode"
    const val DISPLAY_MODE_BROWSER = "browser"
    const val DISPLAY_MODE_STANDALONE = "standalone"
    const val DISPLAY_MODE_FULLSCREEN = "fullscreen"
    const val DISPLAY_ORIENTATION = "orientation"
    const val DISPLAY_BACKGROUND_COLOR = "backgroundColor"

    /** パッケージ名の後ろに付けて、ショートカットを登録させる ContentProvider の authority にする */
    const val SHORTCUT_AUTHORITY_SUFFIX = ".shortcuts"
    const val METHOD_PUBLISH_SHORTCUTS = "publish"
}
