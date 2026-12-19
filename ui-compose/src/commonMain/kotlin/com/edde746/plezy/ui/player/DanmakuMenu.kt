package com.edde746.plezy.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.edde746.plezy.danmaku.DanmakuArea
import com.edde746.plezy.danmaku.DanmakuFont
import com.edde746.plezy.danmaku.DanmakuMatch
import com.edde746.plezy.danmaku.DanmakuOpacity
import com.edde746.plezy.danmaku.DanmakuSettings
import com.edde746.plezy.danmaku.DanmakuSpeed
import com.edde746.plezy.ui.components.ButtonStyle
import com.edde746.plezy.ui.components.ChoiceMenu
import com.edde746.plezy.ui.components.MenuChoice
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.components.PlezyToggleSurface
import com.edde746.plezy.ui.components.RowSwitch
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.settings.PlezySlider
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.theme.PlezyColors
import kotlin.math.roundToInt

/**
 * The danmaku page of the player menu: on/off, display settings, a compact collapsible connection section and manual
 * matching. The display settings come first and the connection section only expands on request, so it never pushes the
 * main controls out of view. It is self-contained and reads [LocalDanmaku].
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
    var connectionExpanded by remember { mutableStateOf(false) }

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
        FontRow(current = config.font, onPick = { controller.setFont(it) })
        SliderRow(
            label = DanmakuText.fontSize,
            valueText = config.fontSize.toString(),
            value = config.fontSize.toFloat(),
            range = DanmakuSettings.MIN_FONT_SIZE.toFloat()..DanmakuSettings.MAX_FONT_SIZE.toFloat(),
            steps = DanmakuSettings.MAX_FONT_SIZE - DanmakuSettings.MIN_FONT_SIZE - 1,
            onChange = { controller.setFontSize(it.roundToInt()) },
            onChangeFinished = { controller.commitSliders() },
            probe = "player.danmaku.fontSize",
        )
        PlezyToggleSurface(
            checked = config.bold,
            onCheckedChange = { controller.setBold(it) },
            modifier = Modifier.fillMaxWidth().heightIn(min = density.controlHeight)
                .layoutProbe("player.danmaku.bold"),
            color = Color.Transparent,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    DanmakuText.bold,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                RowSwitch(config.bold, enabled = true)
            }
        }
        CycleRow(DanmakuText.area, config.area.label, "player.danmaku.area") {
            controller.setArea(if (config.area == DanmakuArea.FULL) DanmakuArea.SCROLL_ONLY else DanmakuArea.FULL)
        }
        SliderRow(
            label = DanmakuText.maxLanes,
            valueText = config.maxLanes.toString(),
            value = config.maxLanes.toFloat(),
            range = DanmakuSettings.MIN_LANES.toFloat()..DanmakuSettings.MAX_LANES.toFloat(),
            steps = DanmakuSettings.MAX_LANES - DanmakuSettings.MIN_LANES - 1,
            onChange = { controller.setMaxLanes(it.roundToInt()) },
            onChangeFinished = { controller.commitSliders() },
            probe = "player.danmaku.maxLanes",
        )

        SheetRow(
            label = DanmakuText.connection,
            onClick = { connectionExpanded = !connectionExpanded },
            modifier = Modifier.layoutProbe("player.danmaku.connection"),
            detail = config.apiBase,
            trailing = {
                Icon(
                    if (connectionExpanded) PlezyIcons.KeyboardArrowDown else PlezyIcons.ChevronRight,
                    contentDescription = null,
                    Modifier.size(20.dp),
                )
            },
        )
        if (connectionExpanded) {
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
                onClick = {
                    controller.applyConnection(baseField.text.toString(), tokenField.text.toString())
                    connectionExpanded = false
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                style = ButtonStyle.SECONDARY,
                fill = true,
            )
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
private fun FontRow(current: DanmakuFont, onPick: (DanmakuFont) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var mounted by remember { mutableStateOf(false) }
    if (open) mounted = true
    Box(Modifier.fillMaxWidth()) {
        SheetRow(
            label = DanmakuText.fontFamily,
            onClick = { open = true },
            modifier = Modifier.layoutProbe("player.danmaku.font"),
            detail = current.label,
            trailing = { Icon(PlezyIcons.ArrowDropDown, contentDescription = null, Modifier.size(20.dp)) },
        )
        if (mounted) {
            ChoiceMenu(
                expanded = open,
                onDismiss = { open = false },
                title = DanmakuText.fontFamily,
                choices = DanmakuFont.entries.map { MenuChoice(it.label, it == current) },
                onPick = { index -> onPick(DanmakuFont.entries[index]) },
                probe = "player.danmaku.font",
            )
        }
    }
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
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
    onChangeFinished: () -> Unit,
    probe: String,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.bodySmall, color = PlezyColors.MutedContent)
        }
        PlezySlider(
            value = value,
            onChange = onChange,
            range = range,
            steps = steps,
            label = label,
            modifier = Modifier.layoutProbe(probe),
            onChangeFinished = onChangeFinished,
        )
    }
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

private val DanmakuArea.label: String
    get() = when (this) {
        DanmakuArea.FULL -> DanmakuText.areaFull
        DanmakuArea.SCROLL_ONLY -> DanmakuText.areaScrollOnly
    }

private val DanmakuFont.label: String
    get() = when (this) {
        DanmakuFont.DEFAULT -> DanmakuText.fontDefault
        DanmakuFont.KAITI -> DanmakuText.fontKaiti
        DanmakuFont.SONGTI -> DanmakuText.fontSongti
        DanmakuFont.HEITI -> DanmakuText.fontHeiti
        DanmakuFont.YAHEI -> DanmakuText.fontYahei
        DanmakuFont.FANGSONG -> DanmakuText.fontFangsong
        DanmakuFont.DENGXIAN -> DanmakuText.fontDengxian
        DanmakuFont.LISHU -> DanmakuText.fontLishu
    }
