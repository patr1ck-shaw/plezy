package com.edde746.plezy.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.edde746.plezy.danmaku.DanmakuArea
import com.edde746.plezy.danmaku.DanmakuFontScale
import com.edde746.plezy.danmaku.DanmakuMatch
import com.edde746.plezy.danmaku.DanmakuOpacity
import com.edde746.plezy.danmaku.DanmakuSpeed
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.components.ButtonStyle
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.components.PlezyToggleSurface
import com.edde746.plezy.ui.components.RowSwitch
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.theme.PlezyColors

/**
 * The danmaku page of the player menu: on/off, the service connection, the display settings and manual matching. It is
 * self-contained and reads [LocalDanmaku]; when that is absent the page only explains that the service is unavailable.
 */
@Composable
internal fun DanmakuMenuPage(initial: FocusRequester, modifier: Modifier = Modifier) {
    val controller = LocalDanmaku.current
    if (controller == null) {
        MenuList(modifier) {
            SheetMessage(DanmakuText.noService, Modifier.focusRequester(initial).layoutProbe("player.danmaku.unavailable"))
        }
        return
    }
    val state by controller.state.collectAsState()
    val config = state.config
    val baseField = rememberTextFieldState(config.apiBase)
    val tokenField = rememberTextFieldState(config.apiToken)
    val searchField = rememberTextFieldState()
    val density = LocalPlezyDimens.current

    MenuList(modifier) {
        PlezyToggleSurface(
            checked = config.enabled,
            onCheckedChange = { controller.setEnabled(it) },
            modifier = Modifier.fillMaxWidth().heightIn(min = density.controlHeight)
                .focusRequester(initial)
                .layoutProbe("player.danmaku.toggle"),
            color = Color.Transparent,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(PlezyIcons.Danmaku, contentDescription = null, Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (config.enabled) DanmakuText.on else DanmakuText.off,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        statusLine(state),
                        style = MaterialTheme.typography.bodySmall,
                        color = PlezyColors.MutedContent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                RowSwitch(config.enabled, enabled = true)
            }
        }

        SectionTitle(DanmakuText.connection)
        OutlinedTextField(
            state = baseField,
            lineLimits = TextFieldLineLimits.SingleLine,
            label = { Text(DanmakuText.apiBase) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                .layoutProbe("player.danmaku.apiBase"),
        )
        OutlinedTextField(
            state = tokenField,
            lineLimits = TextFieldLineLimits.SingleLine,
            label = { Text(DanmakuText.apiToken) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                .layoutProbe("player.danmaku.apiToken"),
        )
        PlezyButton(
            text = DanmakuText.save,
            onClick = { controller.applyConnection(baseField.text.toString(), tokenField.text.toString()) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            style = ButtonStyle.SECONDARY,
            fill = true,
        )

        SectionTitle(DanmakuText.display)
        CycleRow(DanmakuText.opacity, config.opacity.label, "player.danmaku.opacity") {
            controller.setOpacity(
                when (config.opacity) {
                    DanmakuOpacity.LIGHT -> DanmakuOpacity.NORMAL
                    DanmakuOpacity.NORMAL -> DanmakuOpacity.STRONG
                    DanmakuOpacity.STRONG -> DanmakuOpacity.LIGHT
                },
            )
        }
        CycleRow(DanmakuText.speed, config.speed.label, "player.danmaku.speed") {
            controller.setSpeed(
                when (config.speed) {
                    DanmakuSpeed.SLOW -> DanmakuSpeed.NORMAL
                    DanmakuSpeed.NORMAL -> DanmakuSpeed.FAST
                    DanmakuSpeed.FAST -> DanmakuSpeed.SLOW
                },
            )
        }
        CycleRow(DanmakuText.fontSize, config.fontScale.label, "player.danmaku.fontSize") {
            controller.setFontScale(
                when (config.fontScale) {
                    DanmakuFontScale.SMALL -> DanmakuFontScale.NORMAL
                    DanmakuFontScale.NORMAL -> DanmakuFontScale.LARGE
                    DanmakuFontScale.LARGE -> DanmakuFontScale.SMALL
                },
            )
        }
        CycleRow(DanmakuText.area, config.area.label, "player.danmaku.area") {
            controller.setArea(if (config.area == DanmakuArea.FULL) DanmakuArea.SCROLL_ONLY else DanmakuArea.FULL)
        }
        CycleRow(DanmakuText.maxLanes, config.maxLanes.toString(), "player.danmaku.maxLanes") {
            controller.setMaxLanes(nextLaneCount(config.maxLanes))
        }

        SectionTitle(DanmakuText.searchTitle)
        OutlinedTextField(
            state = searchField,
            lineLimits = TextFieldLineLimits.SingleLine,
            leadingIcon = { Icon(PlezyIcons.Search, contentDescription = null) },
            placeholder = { Text(DanmakuText.searchHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            onKeyboardAction = { controller.search(searchField.text.toString()) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                .layoutProbe("player.danmaku.search"),
        )
        PlezyButton(
            text = DanmakuText.searchAction,
            onClick = { controller.search(searchField.text.toString()) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            style = ButtonStyle.SECONDARY,
            enabled = !state.searching,
            fill = true,
            busy = state.searching,
        )

        state.searchError?.let { SheetMessage(it, Modifier.layoutProbe("player.danmaku.searchMessage")) }
        if (state.matches.isNotEmpty()) {
            SectionTitle(DanmakuText.matches)
            MatchRows(state.matches, state.selectedEpisodeId, controller, "player.danmaku.match")
        }
        if (state.searchResults.isNotEmpty()) {
            SectionTitle(DanmakuText.searchResults)
            MatchRows(state.searchResults, state.selectedEpisodeId, controller, "player.danmaku.result")
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = PlezyColors.OnVideoMuted,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
    )
}

@Composable
private fun CycleRow(label: String, value: String, probe: String, onClick: () -> Unit) {
    SheetRow(
        label = label,
        onClick = onClick,
        detail = value,
        modifier = Modifier.layoutProbe(probe),
        trailing = { Icon(PlezyIcons.ChevronRight, contentDescription = null, Modifier.size(20.dp)) },
    )
}

@Composable
private fun MatchRows(
    matches: List<DanmakuMatch>,
    selectedEpisodeId: Long?,
    controller: DanmakuController,
    probe: String,
) {
    matches.forEachIndexed { index, match ->
        val detail = (if (match.source.isBlank()) "" else match.source + " · ") + "#${match.episodeId}"
        SheetRow(
            label = match.title.ifBlank { "#${match.episodeId}" },
            onClick = { controller.selectMatch(match) },
            modifier = Modifier.layoutProbe("$probe.$index"),
            detail = detail,
            selected = selectedEpisodeId == match.episodeId,
        )
    }
}

private fun statusLine(state: DanmakuUiState): String = when {
    !state.config.enabled -> DanmakuText.offHint
    state.loading -> DanmakuText.loading
    state.error != null -> state.error
    state.track != null -> DanmakuText.loaded(state.track.comments.size, state.track.sourceTitle)
    else -> DanmakuText.t("等待匹配弹幕…", "Waiting to match…")
}

private val DanmakuOpacity.label: String
    get() = when (this) {
        DanmakuOpacity.LIGHT -> DanmakuText.t("浅", "Light")
        DanmakuOpacity.NORMAL -> DanmakuText.t("中", "Normal")
        DanmakuOpacity.STRONG -> DanmakuText.t("深", "Strong")
    }

private val DanmakuSpeed.label: String
    get() = when (this) {
        DanmakuSpeed.SLOW -> DanmakuText.t("慢", "Slow")
        DanmakuSpeed.NORMAL -> DanmakuText.t("中", "Normal")
        DanmakuSpeed.FAST -> DanmakuText.t("快", "Fast")
    }

private val DanmakuFontScale.label: String
    get() = when (this) {
        DanmakuFontScale.SMALL -> DanmakuText.t("小", "Small")
        DanmakuFontScale.NORMAL -> DanmakuText.t("中", "Medium")
        DanmakuFontScale.LARGE -> DanmakuText.t("大", "Large")
    }

private val DanmakuArea.label: String
    get() = when (this) {
        DanmakuArea.FULL -> DanmakuText.areaFull
        DanmakuArea.SCROLL_ONLY -> DanmakuText.areaScrollOnly
    }

private fun nextLaneCount(current: Int): Int {
    val presets = listOf(4, 8, 12, 16, 20, 24)
    return presets.firstOrNull { it > current } ?: presets.first()
}
