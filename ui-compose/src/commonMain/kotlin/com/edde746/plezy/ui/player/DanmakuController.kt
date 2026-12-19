package com.edde746.plezy.ui.player

import androidx.compose.runtime.staticCompositionLocalOf
import com.edde746.plezy.danmaku.DanmakuArea
import com.edde746.plezy.danmaku.DanmakuClient
import com.edde746.plezy.danmaku.DanmakuComment
import com.edde746.plezy.danmaku.DanmakuFont
import com.edde746.plezy.danmaku.DanmakuMatch
import com.edde746.plezy.danmaku.DanmakuOpacity
import com.edde746.plezy.danmaku.DanmakuSettings
import com.edde746.plezy.danmaku.DanmakuSpeed
import com.edde746.plezy.danmaku.DanmakuTrack
import com.edde746.plezy.data.settings.DeviceSettingsRepository
import com.edde746.plezy.settings.AppSetting
import com.edde746.plezy.strings.T
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The player's danmaku controller; null outside the player route, so every hook is a no-op elsewhere. */
internal val LocalDanmaku = staticCompositionLocalOf<DanmakuController?> { null }

/** Labels for danmaku, kept in this new file instead of upstream's generated i18n tables. */
internal object DanmakuText {
    private val zh: Boolean get() = T.locale.startsWith("zh", ignoreCase = true)

    fun t(zhText: String, enText: String): String = if (zh) zhText else enText

    val title get() = t("弹幕", "Danmaku")
    val loading get() = t("正在加载弹幕…", "Loading danmaku…")
    val on get() = t("已开启", "On")
    val off get() = t("已关闭", "Off")
    val offHint get() = t("打开后会在播放时按标题自动匹配弹幕。", "When enabled, comments are matched from the title on playback.")
    val connection get() = t("弹幕服务", "Danmaku service")
    val apiBase get() = t("API 地址", "API address")
    val apiToken get() = t("Token（可选）", "Token (optional)")
    val save get() = t("保存连接设置", "Save connection")
    val display get() = t("显示", "Display")
    val opacity get() = t("不透明度", "Opacity")
    val speed get() = t("速度", "Speed")
    val fontSize get() = t("字号", "Font size")
    val fontFamily get() = t("字体", "Font")
    val fontDefault get() = t("默认（系统）", "Default")
    val fontKaiti get() = t("楷体", "KaiTi")
    val fontSongti get() = t("宋体", "SimSun")
    val fontHeiti get() = t("黑体", "SimHei")
    val fontYahei get() = t("微软雅黑", "Microsoft YaHei")
    val fontFangsong get() = t("仿宋", "FangSong")
    val fontDengxian get() = t("等线", "DengXian")
    val fontLishu get() = t("隶书", "LiSu")
    val bold get() = t("加粗", "Bold")
    val area get() = t("区域", "Area")
    val areaFull get() = t("全部", "Full")
    val areaScrollOnly get() = t("仅滚动", "Scroll only")
    val maxLanes get() = t("最大轨道数", "Max lanes")
    val searchTitle get() = t("手动搜索", "Manual search")
    val searchHint get() = t("番剧名称或「名称 集数」", "Anime title or \"title episode\"")
    val searchAction get() = t("搜索", "Search")
    val searching get() = t("正在搜索…", "Searching…")
    val matches get() = t("匹配结果", "Matches")
    val searchResults get() = t("搜索结果", "Search results")
    val noMatch get() = t("未匹配到弹幕剧集", "No danmaku match found")
    val noComments get() = t("所选剧集没有弹幕", "No comments for this episode")
    val searchEmpty get() = t("没有搜索结果", "No results")
    val noService get() = t("弹幕服务不可用", "Danmaku service is unavailable")

    fun loaded(count: Int, source: String?): String {
        val suffix = source?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
        return t("已加载 $count 条弹幕$suffix", "Loaded $count comments$suffix")
    }

    fun failed(message: String): String = t("弹幕服务连接失败：$message", "Danmaku service failed: $message")
}

internal data class DanmakuConfig(
    val enabled: Boolean = false,
    val apiBase: String = DanmakuSettings.DEFAULT_API_BASE,
    val apiToken: String = "",
    val opacity: DanmakuOpacity = DanmakuOpacity.NORMAL,
    val speed: DanmakuSpeed = DanmakuSpeed.NORMAL,
    val fontSize: Int = DanmakuSettings.DEFAULT_FONT_SIZE,
    val font: DanmakuFont = DanmakuFont.DEFAULT,
    val bold: Boolean = false,
    val area: DanmakuArea = DanmakuArea.FULL,
    val maxLanes: Int = DanmakuSettings.MAX_LANES,
)

internal data class DanmakuUiState(
    val config: DanmakuConfig = DanmakuConfig(),
    val track: DanmakuTrack? = null,
    val matches: List<DanmakuMatch> = emptyList(),
    val selectedEpisodeId: Long? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val searchResults: List<DanmakuMatch> = emptyList(),
    val searching: Boolean = false,
    val searchError: String? = null,
    val loadedFor: String? = null,
)

/**
 * Loads the configured settings once, matches a playing item's title automatically while danmaku is enabled, and
 * exposes manual search and per-episode choice for the in-player menu. Network work runs on [scope], one load and one
 * search at a time; a title change cancels both.
 */
internal class DanmakuController(
    private val settings: DeviceSettingsRepository,
    http: HttpClient,
    private val scope: CoroutineScope,
) {
    private val client = DanmakuClient(http)
    private val _state = MutableStateFlow(DanmakuUiState())
    val state: StateFlow<DanmakuUiState> = _state.asStateFlow()

    private var settingsLoaded = false
    private var currentQuery = ""
    private var loadJob: Job? = null
    private var searchJob: Job? = null
    private var sliderWriteJob: Job? = null
    private val commentCache = HashMap<Long, List<DanmakuComment>>()
    private val matchCache = HashMap<String, List<DanmakuMatch>>()

    init {
        scope.launch {
            try {
                val config = DanmakuConfig(
                    enabled = settings.value(DanmakuSettings.enabled),
                    apiBase = settings.value(DanmakuSettings.apiBase),
                    apiToken = settings.value(DanmakuSettings.apiToken),
                    opacity = settings.value(DanmakuSettings.opacity),
                    speed = settings.value(DanmakuSettings.speed),
                    fontSize = settings.value(DanmakuSettings.fontSize).coerceIn(DanmakuSettings.MIN_FONT_SIZE, DanmakuSettings.MAX_FONT_SIZE),
                    font = settings.value(DanmakuSettings.font),
                    bold = settings.value(DanmakuSettings.bold),
                    area = settings.value(DanmakuSettings.area),
                    maxLanes = settings.value(DanmakuSettings.maxLanes).coerceIn(DanmakuSettings.MIN_LANES, DanmakuSettings.MAX_LANES),
                )
                settingsLoaded = true
                _state.update { it.copy(config = config) }
                if (config.enabled && currentQuery.isNotBlank()) autoLoad(currentQuery)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                settingsLoaded = true
                _state.update { it.copy(error = errorMessage(e)) }
            }
        }
    }

    /** The player's title changed: clear the old episode and match the new one when danmaku is on. */
    fun onTitleChanged(title: String, subtitle: String?) {
        val query = combineQuery(title, subtitle)
        if (query == currentQuery) return
        currentQuery = query
        loadJob?.cancel()
        searchJob?.cancel()
        _state.update {
            it.copy(
                track = null,
                matches = emptyList(),
                selectedEpisodeId = null,
                loading = false,
                error = null,
                searchResults = emptyList(),
                searching = false,
                searchError = null,
                loadedFor = null,
            )
        }
        if (settingsLoaded && _state.value.config.enabled && query.isNotBlank()) autoLoad(query)
    }

    fun setEnabled(value: Boolean) {
        if (_state.value.config.enabled == value) return
        _state.update { it.copy(config = it.config.copy(enabled = value), error = null) }
        write(DanmakuSettings.enabled, value)
        if (value) {
            if (settingsLoaded && currentQuery.isNotBlank()) autoLoad(currentQuery)
        } else {
            loadJob?.cancel()
            searchJob?.cancel()
            _state.update { it.copy(loading = false, searching = false) }
        }
    }

    fun setOpacity(value: DanmakuOpacity) {
        _state.update { it.copy(config = it.config.copy(opacity = value)) }
        write(DanmakuSettings.opacity, value)
    }

    fun setSpeed(value: DanmakuSpeed) {
        _state.update { it.copy(config = it.config.copy(speed = value)) }
        write(DanmakuSettings.speed, value)
    }

    fun setFontSize(value: Int) {
        val size = value.coerceIn(DanmakuSettings.MIN_FONT_SIZE, DanmakuSettings.MAX_FONT_SIZE)
        if (_state.value.config.fontSize == size) return
        _state.update { it.copy(config = it.config.copy(fontSize = size)) }
        scheduleSliderWrite()
    }

    fun setFont(value: DanmakuFont) {
        if (_state.value.config.font == value) return
        _state.update { it.copy(config = it.config.copy(font = value)) }
        write(DanmakuSettings.font, value)
    }

    fun setBold(value: Boolean) {
        if (_state.value.config.bold == value) return
        _state.update { it.copy(config = it.config.copy(bold = value)) }
        write(DanmakuSettings.bold, value)
    }

    fun setArea(value: DanmakuArea) {
        _state.update { it.copy(config = it.config.copy(area = value)) }
        write(DanmakuSettings.area, value)
    }

    fun setMaxLanes(value: Int) {
        val lanes = value.coerceIn(DanmakuSettings.MIN_LANES, DanmakuSettings.MAX_LANES)
        if (_state.value.config.maxLanes == lanes) return
        _state.update { it.copy(config = it.config.copy(maxLanes = lanes)) }
        scheduleSliderWrite()
    }

    fun commitSliders() {
        sliderWriteJob?.cancel()
        sliderWriteJob = scope.launch { writeSliderSettings() }
    }

    private fun scheduleSliderWrite() {
        sliderWriteJob?.cancel()
        sliderWriteJob = scope.launch {
            delay(300)
            writeSliderSettings()
        }
    }

    private suspend fun writeSliderSettings() {
        val config = _state.value.config
        try {
            settings.set(
                DanmakuSettings.fontSize, config.fontSize,
                DanmakuSettings.maxLanes, config.maxLanes,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(error = errorMessage(e)) }
        }
    }

    fun applyConnection(base: String, token: String) {
        val cleanBase = DanmakuSettings.normalizeBase(base)
        val cleanToken = DanmakuSettings.normalizeToken(token)
        val old = _state.value.config
        _state.update { it.copy(config = it.config.copy(apiBase = cleanBase, apiToken = cleanToken), error = null) }
        scope.launch {
            try {
                settings.set(DanmakuSettings.apiBase, cleanBase, DanmakuSettings.apiToken, cleanToken)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = errorMessage(e)) }
            }
        }
        if (old.apiBase != cleanBase || old.apiToken != cleanToken) {
            matchCache.clear()
            commentCache.clear()
            if (settingsLoaded && _state.value.config.enabled && currentQuery.isNotBlank()) autoLoad(currentQuery)
        }
    }

    fun search(queryText: String) {
        val query = queryText.trim()
        if (query.isBlank()) return
        val config = _state.value.config
        searchJob?.cancel()
        _state.update { it.copy(searching = true, searchError = null, searchResults = emptyList()) }
        searchJob = scope.launch {
            try {
                var results = client.search(config.apiBase, config.apiToken, query)
                if (results.isEmpty()) results = client.match(config.apiBase, config.apiToken, query)
                _state.update {
                    it.copy(
                        searching = false,
                        searchResults = results,
                        searchError = if (results.isEmpty()) DanmakuText.searchEmpty else null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(searching = false, searchError = errorMessage(e)) }
            }
        }
    }

    fun selectMatch(match: DanmakuMatch) {
        val config = _state.value.config
        val query = currentQuery
        loadJob?.cancel()
        _state.update { it.copy(loading = true, error = null, selectedEpisodeId = match.episodeId) }
        loadJob = scope.launch {
            try {
                val comments = commentCache[match.episodeId]
                    ?: client.comments(config.apiBase, config.apiToken, match.episodeId).also {
                        commentCache[match.episodeId] = it
                    }
                if (query != currentQuery) return@launch
                if (comments.isEmpty()) {
                    _state.update { it.copy(loading = false, track = null, error = DanmakuText.noComments) }
                } else {
                    _state.update {
                        it.copy(
                            loading = false,
                            track = DanmakuTrack(comments, match.title, match.episodeId),
                            loadedFor = query,
                            error = null,
                            searchResults = emptyList(),
                            searchError = null,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (query == currentQuery) _state.update { it.copy(loading = false, error = errorMessage(e)) }
            }
        }
    }

    private fun autoLoad(query: String) {
        val config = _state.value.config
        if (!config.enabled || query.isBlank()) return
        loadJob?.cancel()
        searchJob?.cancel()
        _state.update {
            it.copy(
                loading = true,
                error = null,
                searchResults = emptyList(),
                searching = false,
                searchError = null,
            )
        }
        loadJob = scope.launch {
            try {
                val matches = matchCache[query]
                    ?: client.match(config.apiBase, config.apiToken, query).also { if (it.isNotEmpty()) matchCache[query] = it }
                if (query != currentQuery) return@launch
                if (matches.isEmpty()) {
                    _state.update {
                        it.copy(
                            loading = false,
                            matches = emptyList(),
                            track = null,
                            selectedEpisodeId = null,
                            error = DanmakuText.noMatch,
                            loadedFor = null,
                        )
                    }
                    return@launch
                }
                _state.update { it.copy(matches = matches) }
                var chosen: DanmakuMatch? = null
                var chosenComments: List<DanmakuComment> = emptyList()
                for (match in matches) {
                    val comments = commentCache[match.episodeId]
                        ?: client.comments(config.apiBase, config.apiToken, match.episodeId).also {
                            commentCache[match.episodeId] = it
                        }
                    if (comments.isNotEmpty()) {
                        chosen = match
                        chosenComments = comments
                        break
                    }
                }
                if (query != currentQuery) return@launch
                if (chosen == null) {
                    _state.update {
                        it.copy(
                            loading = false,
                            track = null,
                            selectedEpisodeId = matches.first().episodeId,
                            error = DanmakuText.noComments,
                            loadedFor = null,
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            loading = false,
                            track = DanmakuTrack(chosenComments, chosen.title, chosen.episodeId),
                            selectedEpisodeId = chosen.episodeId,
                            error = null,
                            loadedFor = query,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (query == currentQuery) _state.update { it.copy(loading = false, error = errorMessage(e)) }
            }
        }
    }

    private fun <T> write(setting: AppSetting<T>, value: T) {
        scope.launch {
            try {
                settings.set(setting, value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = errorMessage(e)) }
            }
        }
    }

    private fun combineQuery(title: String, subtitle: String?): String {
        val cleanTitle = title.trim()
        val cleanSubtitle = subtitle?.trim().orEmpty()
        return when {
            cleanSubtitle.isEmpty() -> cleanTitle
            cleanTitle.contains(cleanSubtitle, ignoreCase = true) -> cleanTitle
            else -> "$cleanTitle $cleanSubtitle"
        }
    }

    private fun errorMessage(error: Exception): String {
        val message = (error.message ?: error::class.simpleName.orEmpty()).replace('\n', ' ').take(140)
        return DanmakuText.failed(message)
    }
}
