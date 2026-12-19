package com.edde746.plezy.danmaku

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DanmakuClientTest {
    private fun client(body: String, onRequest: suspend (io.ktor.client.request.HttpRequestData) -> Unit = {}): HttpClient =
        HttpClient(
            MockEngine { request ->
                onRequest(request)
                respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )

    @Test
    fun commentsParseObjectsAndStrings() = runBlocking {
        val http = client(
            """{"comments":[{"p":"12.5,1,16711680,abc","m":"hello"},"1.5,5,255,0,top,bottom,text","2.0,1,0,0",{"p":"3.5,4,16777215,0","m":"bottom"},{"p":"bad,1,0","m":"x"},{"p":"4,1,0","m":"   "}]}""",
        )
        val comments = DanmakuClient(http).comments("http://danmaku.test/", "", 42)
        assertEquals(3, comments.size)
        assertEquals(DanmakuComment(1.5, "top,bottom,text", 255, 5), comments[0])
        assertEquals(DanmakuComment(3.5, "bottom", 0xFFFFFF, 4), comments[1])
        assertEquals(DanmakuComment(12.5, "hello", 0xFF0000, 1), comments[2])
    }

    @Test
    fun matchPostsFileNameAndUsesTokenPath() = runBlocking {
        var url = ""
        var method: HttpMethod? = null
        var body = ""
        val http = client(
            """{"isMatched":true,"matches":[{"episodeId":15,"animeTitle":"Show","episodeTitle":"Ep 1","type":0}]}""",
        ) { request ->
            url = request.url.toString()
            method = request.method
            body = request.body.toByteArray().decodeToString()
        }
        val matches = DanmakuClient(http).match("http://danmaku.test:9321/", "s3cret", "Show 01.mkv")
        assertEquals("http://danmaku.test:9321/s3cret/api/v2/match", url)
        assertEquals(HttpMethod.Post, method)
        assertTrue(body.contains("\"fileName\":\"Show 01.mkv\""))
        assertEquals(DanmakuMatch(15, "Show - Ep 1", "dandanplay"), matches.single())
    }

    @Test
    fun searchSplitsAnimeAndEpisodeAndDeduplicates() = runBlocking {
        var url = ""
        val http = client(
            """{"animes":[{"animeTitle":"Show from bilibili","type":1,"episodes":[{"episodeId":7,"episodeTitle":"【bilibili】第 1 集"},{"episodeId":7,"episodeTitle":"duplicate"}]}]}""",
        ) { request -> url = request.url.toString() }
        val matches = DanmakuClient(http).search("http://danmaku.test", "", "Show S02E05")
        assertTrue(url.contains("anime=Show"))
        assertTrue(url.contains("episode=5"))
        assertEquals(DanmakuMatch(7, "Show - 第 1 集", "bilibili"), matches.single())
    }

    @Test
    fun searchQuerySplitsCommonForms() {
        assertEquals("Show" to "5", splitSearchQuery("Show S02E05"))
        assertEquals("Show" to "5", splitSearchQuery("Show EP05"))
        assertEquals("Show" to "5", splitSearchQuery("Show S2E5: Episode Name"))
        assertEquals("番剧" to "12", splitSearchQuery("番剧 第12集"))
        assertEquals("番剧" to "3", splitSearchQuery("番剧 03"))
        assertEquals("Plain Title" to null, splitSearchQuery("Plain Title"))
    }
}
