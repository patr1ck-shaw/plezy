package com.edde746.plezy.danmaku

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Client for the dandanplay v2 endpoints a danmu_api-compatible service exposes. The wire shapes follow what
 * tiny-player's danmaku client reads: `/api/v2/match`, `/api/v2/search/episodes` and `/api/v2/comment/{episodeId}`.
 * A non-empty token is placed as a path segment after the base URL, as danmu_api expects for its optional token.
 */
class DanmakuClient(private val http: HttpClient) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun endpoint(base: String, token: String, path: String): String {
        val cleanBase = DanmakuSettings.normalizeBase(base)
        val cleanToken = DanmakuSettings.normalizeToken(token)
        return if (cleanToken.isEmpty()) "$cleanBase$path" else "$cleanBase/$cleanToken$path"
    }

    /** Automatic match by file name. Empty when there is no match. */
    suspend fun match(base: String, token: String, fileName: String): List<DanmakuMatch> = withTimeout(20_000) {
        val response = http.post(endpoint(base, token, "/api/v2/match")) {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("fileName", fileName)
                put("fileHash", "")
            }.toString())
        }
        val root = response.readJson()
        if ((root["isMatched"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() == false) {
            return@withTimeout emptyList()
        }
        (root["matches"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::parseMatch) }
    }

    /** Search by title; the reply groups episodes under anime entries. */
    suspend fun search(base: String, token: String, query: String): List<DanmakuMatch> = withTimeout(20_000) {
        val (anime, episode) = splitSearchQuery(query)
        val response = http.get(endpoint(base, token, "/api/v2/search/episodes")) {
            parameter("anime", anime)
            if (!episode.isNullOrEmpty()) parameter("episode", episode)
        }
        val root = response.readJson()
        val animes = root["animes"] as? JsonArray ?: return@withTimeout emptyList()
        val result = LinkedHashMap<Long, DanmakuMatch>()
        for (animeElement in animes) {
            val anime = animeElement as? JsonObject ?: continue
            val (animeTitle, animeFrom) = splitAnimeSource(anime.str("animeTitle").orEmpty().trim())
            val animeSource = animeFrom.ifBlank { sourceOf(anime) }
            val episodes = anime["episodes"] as? JsonArray ?: continue
            for (episodeElement in episodes) {
                val episode = episodeElement as? JsonObject ?: continue
                val id = episode.episodeId() ?: continue
                val (episodeTitle, episodeSource) = splitEpisodeSource(episode.str("episodeTitle").orEmpty().trim())
                val title = listOf(animeTitle, episodeTitle)
                    .filter { it.isNotBlank() }
                    .joinToString(" - ")
                    .ifBlank { "Episode $id" }
                if (id !in result) {
                    result[id] = DanmakuMatch(id, title, episodeSource.ifBlank { animeSource })
                }
            }
        }
        result.values.toList()
    }

    /** All comments of [episodeId]. No `duration` parameter: some services filter the whole list by it. */
    suspend fun comments(base: String, token: String, episodeId: Long): List<DanmakuComment> = withTimeout(30_000) {
        val response = http.get(endpoint(base, token, "/api/v2/comment/$episodeId"))
        val root = response.readJson()
        val comments = root["comments"] as? JsonArray ?: return@withTimeout emptyList()
        comments.mapNotNull(::parseComment)
            .filter { it.text.isNotBlank() && it.timeSeconds >= 0.0 }
            .sortedBy { it.timeSeconds }
    }

    private suspend fun HttpResponse.readJson(): JsonObject {
        if (!status.isSuccess()) throw IllegalStateException("HTTP ${status.value}")
        val element = json.parseToJsonElement(bodyAsText())
        return element as? JsonObject ?: throw IllegalStateException("Invalid danmaku response")
    }

    private fun parseMatch(obj: JsonObject): DanmakuMatch? {
        val id = obj.episodeId() ?: return null
        val title = listOf(
            obj.str("animeTitle").orEmpty().trim(),
            obj.str("episodeTitle").orEmpty().trim(),
        ).filter { it.isNotBlank() }.joinToString(" - ").ifBlank { "Episode $id" }
        return DanmakuMatch(id, title, sourceOf(obj))
    }

    private fun parseComment(element: JsonElement): DanmakuComment? = when (element) {
        is JsonObject -> {
            val p = element.str("p") ?: return null
            val text = element.str("m")?.trim().orEmpty()
            parseCommentFields(p, text)
        }
        is JsonPrimitive -> {
            val parts = element.contentOrNull.orEmpty().split(",", limit = 5)
            if (parts.size < 5) return null
            parseCommentFields(parts.take(3).joinToString(","), parts[4].trim())
        }
        else -> null
    }

    /**
     * `p` is `time,mode,color,user`; mode and color fall back to the defaults when malformed. The color is a decimal
     * RGB integer (e.g. 16777215).
     */
    private fun parseCommentFields(parameters: String, text: String): DanmakuComment? {
        if (text.isBlank()) return null
        val parts = parameters.split(",", limit = 4)
        val time = parts.getOrNull(0)?.trim()?.toDoubleOrNull() ?: return null
        val mode = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 1
        val color = parts.getOrNull(2)?.trim()?.toIntOrNull() ?: 0xFFFFFF
        return DanmakuComment(time, text, color, mode)
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.episodeId(): Long? = str("episodeId")?.toLongOrNull()

    private fun sourceOf(obj: JsonObject): String {
        obj.str("source")?.takeIf { it.isNotBlank() }?.let { return it }
        obj.str("sourceName")?.takeIf { it.isNotBlank() }?.let { return it }
        val type = obj.str("type")?.trim().orEmpty()
        return if (type == "0") "dandanplay" else type
    }

    private fun splitAnimeSource(raw: String): Pair<String, String> {
        val match = FROM_REGEX.matchEntire(raw) ?: return raw to ""
        return match.groupValues[1].trim() to match.groupValues[2].trim()
    }

    private fun splitEpisodeSource(raw: String): Pair<String, String> {
        val match = BRACKET_REGEX.matchEntire(raw) ?: return raw to ""
        return match.groupValues[2].trim() to match.groupValues[1].trim()
    }

    private companion object {
        val FROM_REGEX = Regex("""(?i)^(.+?)\s+from\s+(.+)$""")
        val BRACKET_REGEX = Regex("""^【([^】]+)】(.*)$""")
    }
}

/**
 * Splits a manual query into the show keyword and an optional episode hint, matching tiny-player's conventions:
 * `S02E05`, `EP05`/`E05`, `第5集`/`第5话`/`第5期`, or a trailing number after whitespace or `-`/`_`.
 */
internal fun splitSearchQuery(raw: String): Pair<String, String?> {
    val original = raw.trim()
    if (original.isEmpty()) return original to null

    fun clean(text: String): String = text.trim().trimEnd(' ', '-', '_', ':', '：', ',', '，')

    fun admit(prefix: String, number: String): Pair<String, String?>? {
        val anime = clean(prefix)
        if (anime.isEmpty()) return null
        return anime to number.trimStart('0').ifEmpty { "0" }
    }

    val markerRegexes = listOf(
        Regex("""(?i)(?:^|[\s._\-])(?:S\d{1,2})?\s*(?:EP|E)\s*(\d{1,4})(?=$|[\s:：\-_,.])"""),
        Regex("""第\s*(\d{1,4})\s*[集话話期]"""),
    )
    for (regex in markerRegexes) {
        val match = regex.find(original) ?: continue
        admit(original.substring(0, match.range.first), match.groupValues[1])?.let { return it }
    }
    val trailing = Regex("""^(.*?)[\s_\-](\d{1,4})$""").matchEntire(original)
    if (trailing != null) {
        admit(trailing.groupValues[1], trailing.groupValues[2])?.let { return it }
    }
    return original to null
}
