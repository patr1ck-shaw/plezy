package com.edde746.plezy.ui.player

import androidx.compose.ui.text.font.FontFamily
import com.edde746.plezy.danmaku.DanmakuFont

/**
 * Resolves the Compose family for a danmaku font choice. The desktop side looks the family up among the system fonts
 * (KaiTi, SimSun, ...); platforms without those fonts return a generic family or null (the app's default face).
 */
internal expect fun danmakuFontFamily(font: DanmakuFont): FontFamily?
