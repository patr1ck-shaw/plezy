package com.edde746.plezy.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.edde746.plezy.danmaku.DanmakuArea
import com.edde746.plezy.danmaku.DanmakuComment
import com.edde746.plezy.danmaku.DanmakuSpeed
import com.edde746.plezy.danmaku.DanmakuTrack
import com.edde746.plezy.presentation.player.PlayheadMotion
import com.edde746.plezy.presentation.player.TimelineState
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private const val BASE_FONT_SIZE_SP = 22f
private const val LANE_HEIGHT_RATIO = 1.55f
private const val TOP_INSET_RATIO = 0.015f
private const val BOTTOM_INSET_RATIO = 0.08f
private const val FIXED_VISIBLE_SECONDS = 4.0
private const val FIXED_LANES_PER_SIDE = 2
private const val MAX_DEFER_SECONDS = 2.0
private const val MIN_LANE_COUNT = 1

/** One comment placed on the screen: its input index, lifetime and lane. */
private data class DanmakuPlacement(
    val index: Int,
    val start: Double,
    val end: Double,
    val lane: Int,
    val kind: Kind,
) {
    enum class Kind { SCROLL, TOP, BOTTOM }
}

private class PositionAnchor {
    var initialized = false
    var position = 0.0
    var motion: PlayheadMotion? = null
    var nanos = 0L
}

/**
 * The player-side host for danmaku: feeds the playing item's title to [DanmakuController] and draws the comments over
 * the video while the feature is on. It draws nothing unless a [LocalDanmaku] was provided by `PlayerRoute`.
 */
@Composable
internal fun DanmakuOverlayHost(title: String, subtitle: String?, timeline: TimelineState) {
    val controller = LocalDanmaku.current ?: return
    val state by controller.state.collectAsState()
    LaunchedEffect(controller, title, subtitle) { controller.onTitleChanged(title, subtitle) }
    if (!state.config.enabled) return
    val track = state.track ?: return
    DanmakuOverlay(track, timeline, state.config)
}

/**
 * Draws only the comments whose lifetime covers the extrapolated playhead. Text is measured lazily and cached; the lane
 * plan is rebuilt only when the track, the settings or the surface size change.
 */
@Composable
internal fun DanmakuOverlay(track: DanmakuTrack, timeline: TimelineState, config: DanmakuConfig) {
    val density = LocalDensity.current
    val fontSp = BASE_FONT_SIZE_SP * config.fontScale.scale
    val fontPx = with(density) { fontSp.sp.toPx() }
    val textStyle = remember(fontSp) { TextStyle(fontSize = fontSp.sp, fontWeight = FontWeight.Bold) }
    val measurer = rememberTextMeasurer()

    var frameNanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(track) {
        while (true) {
            withFrameNanos { frameNanos = it }
        }
    }

    val anchor = remember(track, config.speed) { PositionAnchor() }
    val timelinePosition = timeline.positionSeconds
    val timelineMotion = timeline.motion
    if (!anchor.initialized || anchor.nanos == 0L || anchor.position != timelinePosition || anchor.motion !== timelineMotion) {
        anchor.position = timelinePosition
        anchor.motion = timelineMotion
        anchor.nanos = frameNanos
        anchor.initialized = true
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        if (widthPx <= 0f || heightPx <= 0f) return@BoxWithConstraints
        val placements = remember(track, config.opacity, config.speed, config.fontScale, config.area, config.maxLanes, widthPx, heightPx, fontPx) {
            planPlacements(track.comments, widthPx, heightPx, fontPx, config)
        }
        val metrics = remember(widthPx, heightPx, fontPx, config.area) { OverlayMetrics(widthPx, heightPx, fontPx, config.area) }
        val layouts = remember(track, fontSp) { HashMap<Int, TextLayoutResult>() }

        Canvas(Modifier.fillMaxSize()) {
            val motion = anchor.motion
            val now = if (motion != null && frameNanos >= anchor.nanos && anchor.nanos != 0L) {
                val elapsed = (frameNanos - anchor.nanos) / 1_000_000_000.0
                anchor.position + (elapsed * motion.speed).coerceIn(0.0, 2.0)
            } else {
                anchor.position
            }
            val speedPxPerSecond = widthPx / config.speed.travelSeconds
            for (placement in placements) {
                if (now < placement.start || now >= placement.end) continue
                val comment = track.comments[placement.index]
                val layout = layouts.getOrPut(placement.index) {
                    measurer.measure(comment.text, textStyle, softWrap = false, maxLines = 1)
                }
                val top: Float = when (placement.kind) {
                    DanmakuPlacement.Kind.TOP -> metrics.topBase(placement.lane)
                    DanmakuPlacement.Kind.BOTTOM -> metrics.bottomBase(placement.lane)
                    DanmakuPlacement.Kind.SCROLL -> metrics.scrollBase(placement.lane)
                } + (metrics.laneHeight - layout.size.height) / 2f
                val left: Double = when (placement.kind) {
                    DanmakuPlacement.Kind.SCROLL -> widthPx - (now - placement.start) * speedPxPerSecond - layout.size.width
                    else -> (widthPx - layout.size.width) / 2f
                }.toDouble()
                if (left > widthPx.toDouble() || left + layout.size.width < 0.0) continue
                drawText(
                    textLayoutResult = layout,
                    color = Color(0xFF000000.toInt() or (comment.color and 0xFFFFFF)),
                    topLeft = Offset(left.toFloat(), top),
                    alpha = config.opacity.alpha,
                    shadow = Shadow(
                        color = Color.Black,
                        offset = Offset(0f, max(1f, fontPx * 0.05f)),
                        blurRadius = max(2f, fontPx * 0.12f),
                    ),
                )
            }
        }
    }
}

/** Precomputed vertical geometry of the overlay. */
private class OverlayMetrics(val width: Float, val height: Float, fontPx: Float, area: DanmakuArea) {
    val laneHeight = fontPx * LANE_HEIGHT_RATIO
    val topInset = height * TOP_INSET_RATIO
    val bottomInset = height * BOTTOM_INSET_RATIO
    private val fixedLanes = if (area == DanmakuArea.FULL) FIXED_LANES_PER_SIDE else 0
    private val scrollTop = topInset + fixedLanes * laneHeight
    private val scrollBottom = height - bottomInset - fixedLanes * laneHeight

    val scrollLaneCount = max(0, floor((scrollBottom - scrollTop) / laneHeight).toInt())

    fun topBase(lane: Int): Float = topInset + lane * laneHeight
    fun bottomBase(lane: Int): Float = height - bottomInset - (lane + 1) * laneHeight
    fun scrollBase(lane: Int): Float = scrollTop + lane * laneHeight
}

private fun planPlacements(
    comments: List<DanmakuComment>,
    widthPx: Float,
    heightPx: Float,
    fontPx: Float,
    config: DanmakuConfig,
): List<DanmakuPlacement> {
    if (comments.isEmpty() || widthPx <= 0f || heightPx <= 0f) return emptyList()
    val metrics = OverlayMetrics(widthPx, heightPx, fontPx, config.area)
    val laneCount = min(metrics.scrollLaneCount, config.maxLanes.coerceAtLeast(MIN_LANE_COUNT))
    val scrollFreeAt = DoubleArray(laneCount) { 0.0 }
    val topFreeAt = DoubleArray(FIXED_LANES_PER_SIDE) { 0.0 }
    val bottomFreeAt = DoubleArray(FIXED_LANES_PER_SIDE) { 0.0 }
    val speedPxPerSecond = widthPx / config.speed.travelSeconds
    val scrollGap = max(widthPx * 0.015f, fontPx * 0.5f).toDouble()
    val placements = ArrayList<DanmakuPlacement>()

    comments.forEachIndexed { index, comment ->
        val time = comment.timeSeconds
        if (time < 0.0) return@forEachIndexed
        when {
            comment.isTop || comment.isBottom -> {
                if (config.area != DanmakuArea.FULL) return@forEachIndexed
                val freeAt = if (comment.isTop) topFreeAt else bottomFreeAt
                val lane = freeAt.indexOfFirst { it <= time }
                val chosen = if (lane >= 0) lane else freeAt.indices.minByOrNull { freeAt[it] } ?: return@forEachIndexed
                val start = max(time, freeAt[chosen])
                if (start - time > MAX_DEFER_SECONDS) return@forEachIndexed
                freeAt[chosen] = start + FIXED_VISIBLE_SECONDS
                placements += DanmakuPlacement(
                    index = index,
                    start = start,
                    end = start + FIXED_VISIBLE_SECONDS,
                    lane = chosen,
                    kind = if (comment.isTop) DanmakuPlacement.Kind.TOP else DanmakuPlacement.Kind.BOTTOM,
                )
            }
            else -> {
                if (laneCount <= 0) return@forEachIndexed
                val lane = scrollFreeAt.indexOfFirst { it <= time }
                val chosen = if (lane >= 0) lane else scrollFreeAt.indices.minByOrNull { scrollFreeAt[it] } ?: return@forEachIndexed
                val start = max(time, scrollFreeAt[chosen])
                if (start - time > MAX_DEFER_SECONDS) return@forEachIndexed
                val textWidth = estimateTextWidth(comment.text, fontPx).toDouble()
                scrollFreeAt[chosen] = start + (textWidth + scrollGap) / speedPxPerSecond
                placements += DanmakuPlacement(
                    index = index,
                    start = start,
                    end = start + (widthPx + textWidth) / speedPxPerSecond,
                    lane = chosen,
                    kind = DanmakuPlacement.Kind.SCROLL,
                )
            }
        }
    }
    return placements
}

/** A deliberate overestimate keeps lane scheduling free of overlap when the real text width is measured. */
private fun estimateTextWidth(text: String, fontPx: Float): Float {
    var units = 0f
    for (char in text) {
        units += when {
            char == ' ' -> 0.35f
            char.code < 0x2E80 -> 0.62f
            else -> 1.0f
        }
    }
    return units * fontPx
}
