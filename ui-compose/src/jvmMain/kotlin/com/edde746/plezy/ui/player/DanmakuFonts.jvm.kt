@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package com.edde746.plezy.ui.player

import androidx.compose.ui.text.font.FontFamily
import com.edde746.plezy.danmaku.DanmakuFont

/**
 * Compose Desktop resolves a named system family through the platform font manager. These are the common Chinese
 * families installed with Windows; if one is missing Skia falls back to the default face.
 */
internal actual fun danmakuFontFamily(font: DanmakuFont): FontFamily? = when (font) {
    DanmakuFont.DEFAULT -> null
    DanmakuFont.KAITI -> FontFamily("KaiTi")
    DanmakuFont.SONGTI -> FontFamily("SimSun")
    DanmakuFont.HEITI -> FontFamily("SimHei")
    DanmakuFont.YAHEI -> FontFamily("Microsoft YaHei")
    DanmakuFont.FANGSONG -> FontFamily("FangSong")
    DanmakuFont.DENGXIAN -> FontFamily("DengXian")
    DanmakuFont.LISHU -> FontFamily("LiSu")
}
