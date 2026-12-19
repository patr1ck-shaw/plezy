package com.edde746.plezy.ui.player

import androidx.compose.ui.text.font.FontFamily
import com.edde746.plezy.danmaku.DanmakuFont

/**
 * Android does not expose the Windows Chinese families by name, so the choices collapse to the closest generic family.
 */
internal actual fun danmakuFontFamily(font: DanmakuFont): FontFamily? = when (font) {
    DanmakuFont.DEFAULT -> null
    DanmakuFont.KAITI -> FontFamily.Cursive
    DanmakuFont.SONGTI -> FontFamily.Serif
    else -> FontFamily.SansSerif
}
