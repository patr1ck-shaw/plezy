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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.edde746.plezy.danmaku.DanmakuArea
import com.edde746.plezy.danmaku.DanmakuComment
import com.edde746.plezy.danmaku.DanmakuSettings
import com.edde746.plezy.danmaku.DanmakuTrack
import com.edde746.plezy.presentation.player.PlayheadMotion
import com.edde746.plezy.presentation.player.TimelineState
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private const val LANE_HEIGHT_RATIO = 1.55f
private const val TOP_INSET_RATIO = 0.015f
private const val BOTTOM_INSET_RATIO = 0.08f
private const val FIXED_VISIBLE_SECONDS = 4.0
private const val FIXED_LANES_PER_SIDE = 2
private const val MAX_DEFER_SECONDS = 2.0
private const val MIN_LANE_COUNT = 1
private const val MAX_EXTRAPOLATION_SECONDS = 2.0
private const val SEEK_REANCHOR_SECONDS = 1.5
private const val MAX_LAYOUT_CACHE = 512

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

private class DanmakuPlan(
    val placements: List<DanmakuPlacement>,
    val metrics: OverlayMetrics,
)

/**
 * The playhead used for drawing. It is anchored to the timeline and only re-anchors when playback state, speed or a
 * discontinuity changes, so ordinary position reports during playback do not make comments snap backwards.
 */
private class PlayheadClock {
    private var initialized = false
    private var position = 0.0
    private var speed = 0.0
    private var moving = false
    private var anchorNanos = 0L

    val isInitialized: Boolean get() = initialized

    fun update(reported: Double, motion: PlayheadMotion?, frameNanos: Long, force: Boolean = false) {
        val nowMoving = motion != null
        val newSpeed = motion?.speed ?: 0.0
        val jumped = initialized && nowMoving && moving && abs(reported - positionAt(frameNanos)) > SEEK_REANCHOR_SECONDS
        if (!initialized || force || jumped || nowMoving != moving || (nowMoving && newSpeed != speed) ||
            (!nowMoving && reported != position)
        ) {
            initialized = true
            position = reported
            moving = nowMoving
            speed = newSpeed
            anchorNanos = frameNanos
        }
    }

    fun positionAt(frameNanos: Long): Double {
        if (!moving) return position
        val elapsed = ((frameNanos - anchorNanos).coerceAtLeast(0L)) / 1_000_000_000.0
        // Do not cap elapsed playback time here. Clamping it made comments stop after two seconds until the next
        // timeline report arrived (visible as a freeze-then-jump every few seconds).
        return position + elapsed * speed
    }
}

/**
 * Incrementally tracks which placements cover the current playhead instead of scanning every comment on every frame.
 * A seek (backwards or a large forward jump) rebuilds the list.
 */
private class ActivePlacements(private val all: List<DanmakuPlacement>) {
    private val active = ArrayList<DanmakuPlacement>()
    private var next = 0
    private var lastNow = Double.NaN

    val items: List<DanmakuPlacement> get() = active

    fun update(now: Double) {
        if (lastNow.isNaN() || now < lastNow || now - lastNow > MAX_EXTRAPOLATION_SECONDS) {
            rebuild(now)
        } else {
            while (next < all.size && all[next].start <= now) {
                val placement = all[next]
                if (placement.end > now) active.add(placement)
                next++
            }
            var index = 0
            while (index < active.size) {
                if (active[index].end <= now) active.removeAt(index) else index++
            }
        }
        lastNow = now
    }

    private fun rebuild(now: Double) {
        active.clear()
        next = 0
        while (next < all.size && all[next].start <= now) {
            val placement = all[next]
            if (placement.end > now) active.add(placement)
            next++
        }
    }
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
 * Draws the comments whose lifetime covers the extrapolated playhead. Frame time is read only inside the Canvas draw
 * lambda, so advancing the animation invalidates drawing without recomposing this screen or the player around it.
 * Text is measured lazily and cached; the lane plan is rebuilt only when the track, the settings or the surface size
 * change.
 */
@Composable
internal fun DanmakuOverlay(track: DanmakuTrack, timeline: TimelineState, config: DanmakuConfig) {
    val density = LocalDensity.current
    val fontSizeSp = config.fontSize.coerceIn(DanmakuSettings.MIN_FONT_SIZE, DanmakuSettings.MAX_FONT_SIZE).toFloat()
    val fontPx = with(density) { fontSizeSp.sp.toPx() }
    val fontWeight = if (config.bold) FontWeight.Bold else FontWeight.Normal
    val fontFamily = remember(config.font) { danmakuFontFamily(config.font) }
    val textStyle = remember(fontSizeSp, fontWeight, fontFamily) {
        TextStyle(fontSize = fontSizeSp.sp, fontWeight = fontWeight, fontFamily = fontFamily)
    }
    val measurer = rememberTextMeasurer()

    val frameNanos = remember { mutableLongStateOf(0L) }
    val clock = remember(track) { PlayheadClock() }
    val latestTimeline = rememberUpdatedState(timeline)
    val running = timeline.motion != null
    val pausedPosition = if (running) 0.0 else timeline.positionSeconds

    LaunchedEffect(track, running, pausedPosition) {
        if (running) {
            while (true) {
                withFrameNanos { frameTime ->
                    val latest = latestTimeline.value
                    clock.update(latest.positionSeconds, latest.motion, frameTime)
                    frameNanos.longValue = frameTime
                }
            }
        } else {
            withFrameNanos { frameTime ->
                val latest = latestTimeline.value
                clock.update(latest.positionSeconds, null, frameTime, force = true)
                frameNanos.longValue = frameTime
            }
        }
    }

    val shadow = remember(fontPx) {
        Shadow(
            color = Color.Black,
            offset = Offset(0f, max(1f, fontPx * 0.05f)),
            blurRadius = max(2f, fontPx * 0.12f),
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        if (widthPx <= 0f || heightPx <= 0f) return@BoxWithConstraints
        val plan = remember(
            track,
            config.speed,
            config.area,
            config.maxLanes,
            config.bold,
            config.font,
            widthPx,
            heightPx,
            fontPx,
        ) {
            buildPlan(track.comments, widthPx, heightPx, fontPx, config)
        }
        val placements = plan.placements
        val metrics = plan.metrics
        val activePlacements = remember(placements) { ActivePlacements(placements) }
        val layouts = remember(track, fontPx, config.bold, config.font) { HashMap<Int, TextLayoutResult>() }

        Canvas(Modifier.fillMaxSize()) {
            if (!clock.isInitialized) return@Canvas
            val now = clock.positionAt(frameNanos.longValue)
            val speedPxPerSecond = widthPx / config.speed.travelSeconds
            activePlacements.update(now)
            for (placement in activePlacements.items) {
                val comment = track.comments[placement.index]
                val layout = layouts[placement.index] ?: measurer.measure(
                    comment.text,
                    textStyle,
                    softWrap = false,
                    maxLines = 1,
                ).also {
                    if (layouts.size >= MAX_LAYOUT_CACHE) layouts.clear()
                    layouts[placement.index] = it
                }
                val top: Float = when (placement.kind) {
                    DanmakuPlacement.Kind.TOP -> metrics.topBase(placement.lane)
                    DanmakuPlacement.Kind.BOTTOM -> metrics.bottomBase(placement.lane)
                    DanmakuPlacement.Kind.SCROLL -> metrics.scrollBase(placement.lane)
                } + (metrics.laneHeight - layout.size.height) / 2f
                val left: Double = when (placement.kind) {
                    DanmakuPlacement.Kind.SCROLL -> widthPx - (now - placement.start) * speedPxPerSecond
                    else -> ((widthPx - layout.size.width) / 2f).toDouble()
                }
                if (left >= widthPx.toDouble() || left + layout.size.width <= 0.0) continue
                drawText(
                    textLayoutResult = layout,
                    color = Color(0xFF000000.toInt() or (comment.color and 0xFFFFFF)),
                    topLeft = Offset(left.toFloat(), top),
                    alpha = config.opacity.alpha,
                    shadow = shadow,
                )
            }
        }
    }
}

/** Precomputed vertical geometry of the overlay. Fixed bands exist only when that kind of comment is present. */
private class OverlayMetrics(
    val width: Float,
    val height: Float,
    fontPx: Float,
    area: DanmakuArea,
    topLanes: Int,
    bottomLanes: Int,
) {
    val laneHeight = fontPx * LANE_HEIGHT_RATIO
    val topInset = height * TOP_INSET_RATIO
    val bottomInset = height * BOTTOM_INSET_RATIO
    val topLaneCount = if (area == DanmakuArea.FULL) topLanes else 0
    val bottomLaneCount = if (area == DanmakuArea.FULL) bottomLanes else 0
    private val scrollTop = topInset + topLaneCount * laneHeight
    private val scrollBottom = height - bottomInset - bottomLaneCount * laneHeight

    val scrollLaneCount = max(0, floor((scrollBottom - scrollTop) / laneHeight).toInt())

    fun topBase(lane: Int): Float = topInset + lane * laneHeight
    fun bottomBase(lane: Int): Float = height - bottomInset - (lane + 1) * laneHeight
    fun scrollBase(lane: Int): Float = scrollTop + lane * laneHeight
}

private inline fun fixedLaneCount(
    comments: List<DanmakuComment>,
    area: DanmakuArea,
    predicate: (DanmakuComment) -> Boolean,
): Int {
    if (area != DanmakuArea.FULL) return 0
    var count = 0
    for (comment in comments) {
        if (predicate(comment)) {
            count++
            if (count >= FIXED_LANES_PER_SIDE) break
        }
    }
    return count
}

private fun buildPlan(
    comments: List<DanmakuComment>,
    widthPx: Float,
    heightPx: Float,
    fontPx: Float,
    config: DanmakuConfig,
): DanmakuPlan {
    val topLanes = fixedLaneCount(comments, config.area) { it.isTop }
    val bottomLanes = fixedLaneCount(comments, config.area) { it.isBottom }
    if (comments.isEmpty() || widthPx <= 0f || heightPx <= 0f) {
        return DanmakuPlan(emptyList(), OverlayMetrics(widthPx, heightPx, fontPx, config.area, 0, 0))
    }
    val metrics = OverlayMetrics(widthPx, heightPx, fontPx, config.area, topLanes, bottomLanes)
    val laneCount = min(metrics.scrollLaneCount, config.maxLanes.coerceAtLeast(MIN_LANE_COUNT))
    val scrollFreeAt = DoubleArray(laneCount) { 0.0 }
    val topFreeAt = DoubleArray(metrics.topLaneCount) { 0.0 }
    val bottomFreeAt = DoubleArray(metrics.bottomLaneCount) { 0.0 }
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
                if (freeAt.isEmpty()) return@forEachIndexed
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
                val textWidth = estimateTextWidth(comment.text, fontPx, config.bold).toDouble()
                scrollFreeAt[chosen] = start + (textWidth + scrollGap) / speedPxPerSecond
                placements += DanmakuPlacement(
                    index = index,
                    start = start,
                    end = start + (widthPx + textWidth * 2.0) / speedPxPerSecond,
                    lane = chosen,
                    kind = DanmakuPlacement.Kind.SCROLL,
                )
            }
        }
    }
    placements.sortBy { it.start }
    return DanmakuPlan(placements, metrics)
}

/** A conservative width estimate keeps lane scheduling free of overlap without measuring every comment up front. */
private fun estimateTextWidth(text: String, fontPx: Float, bold: Boolean): Float {
    val latinUnits = if (bold) 0.75f else 0.62f
    var units = 0f
    for (char in text) {
        units += when {
            char == ' ' -> 0.35f
            char.code < 0x2E80 -> latinUnits
            else -> 1.0f
        }
    }
    return units * fontPx
}
