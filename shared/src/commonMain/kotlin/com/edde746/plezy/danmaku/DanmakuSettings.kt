package com.edde746.plezy.danmaku

import com.edde746.plezy.settings.AppSetting
import com.edde746.plezy.settings.SettingPolicy
import kotlinx.serialization.builtins.serializer

/**
 * Danmaku's device-local settings. Kept in a file of their own (not [com.edde746.plezy.settings.AppSettings]) so a
 * fork that adds danmaku stays easy to rebase on upstream.
 */
object DanmakuSettings {
    const val DEFAULT_API_BASE = "http://127.0.0.1:9321"
    const val MIN_LANES = 1
    const val MAX_LANES = 24
    const val DEFAULT_FONT_SIZE = 22
    const val MIN_FONT_SIZE = 12
    const val MAX_FONT_SIZE = 48

    fun normalizeBase(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        return trimmed.ifEmpty { DEFAULT_API_BASE }
    }

    fun normalizeToken(raw: String): String = raw.trim()

    val enabled = AppSetting("danmaku_enabled", false, Boolean.serializer(), policy = SettingPolicy.RESET)
    val apiBase = AppSetting(
        "danmaku_api_base",
        DEFAULT_API_BASE,
        String.serializer(),
        normalize = ::normalizeBase,
        policy = SettingPolicy.RESET,
    )
    val apiToken = AppSetting(
        "danmaku_api_token",
        "",
        String.serializer(),
        normalize = ::normalizeToken,
        policy = SettingPolicy.NONE,
    )
    val opacity = AppSetting(
        "danmaku_opacity",
        DanmakuOpacity.NORMAL,
        DanmakuOpacity.serializer(),
        policy = SettingPolicy.RESET,
    )
    val speed = AppSetting(
        "danmaku_speed",
        DanmakuSpeed.NORMAL,
        DanmakuSpeed.serializer(),
        policy = SettingPolicy.RESET,
    )
    val fontSize = AppSetting(
        "danmaku_font_size",
        DEFAULT_FONT_SIZE,
        Int.serializer(),
        normalize = { it.coerceIn(MIN_FONT_SIZE, MAX_FONT_SIZE) },
        policy = SettingPolicy.RESET,
    )
    val font = AppSetting(
        "danmaku_font",
        DanmakuFont.DEFAULT,
        DanmakuFont.serializer(),
        policy = SettingPolicy.RESET,
    )
    val bold = AppSetting(
        "danmaku_bold",
        false,
        Boolean.serializer(),
        policy = SettingPolicy.RESET,
    )
    val area = AppSetting(
        "danmaku_area",
        DanmakuArea.FULL,
        DanmakuArea.serializer(),
        policy = SettingPolicy.RESET,
    )
    val maxLanes = AppSetting(
        "danmaku_max_lanes",
        MAX_LANES,
        Int.serializer(),
        normalize = { it.coerceIn(MIN_LANES, MAX_LANES) },
        policy = SettingPolicy.RESET,
    )
}
