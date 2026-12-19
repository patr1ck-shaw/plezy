package com.edde746.plezy.danmaku

import kotlinx.serialization.Serializable

/** How opaque the comments draw over the video. */
@Serializable
enum class DanmakuOpacity(val alpha: Float) {
    LIGHT(0.55f),
    NORMAL(0.75f),
    STRONG(1f),
}

/** How long a scrolling comment takes to cross the picture. */
@Serializable
enum class DanmakuSpeed(val travelSeconds: Double) {
    SLOW(12.0),
    NORMAL(8.0),
    FAST(5.0),
}

/** Full: scrolling comments plus top and bottom fixed ones. ScrollOnly: scrolling comments only. */
@Serializable
enum class DanmakuArea {
    FULL,
    SCROLL_ONLY,
}

/** Font family used for the comments. [DEFAULT] keeps the app's regular sans-serif face. */
@Serializable
enum class DanmakuFont {
    DEFAULT,
    KAITI,
    SONGTI,
    HEITI,
    YAHEI,
    FANGSONG,
    DENGXIAN,
    LISHU,
}

/**
 * One comment of a dandanplay-format track. [mode] 4 sits at the bottom, 5 at the top, anything else scrolls; [color]
 * is 0xRRGGBB.
 */
data class DanmakuComment(
    val timeSeconds: Double,
    val text: String,
    val color: Int = 0xFFFFFF,
    val mode: Int = 1,
) {
    val isTop: Boolean get() = mode == 5
    val isBottom: Boolean get() = mode == 4
}

/** A matched episode: [episodeId] loads its comments, [title] and [source] name it in the picker. */
data class DanmakuMatch(
    val episodeId: Long,
    val title: String,
    val source: String,
)

/** A loaded episode's comments in play order, with the episode they came from. */
class DanmakuTrack(
    comments: List<DanmakuComment>,
    val sourceTitle: String? = null,
    val episodeId: Long? = null,
) {
    val comments: List<DanmakuComment> =
        comments.filter { it.text.isNotBlank() && it.timeSeconds >= 0.0 }.sortedBy { it.timeSeconds }
}
