package com.rokaster.app.cast

import com.rokaster.app.model.MediaProbeResult
import com.rokaster.app.model.RokuDevice
import com.rokaster.app.model.TranscodeStrategy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder

class RokuCastController {

    private val client = OkHttpClient()

    suspend fun castToRoku(
        device: RokuDevice,
        probe: MediaProbeResult,
        localServerBaseUrl: String,
        subtitleEnabled: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        val streamUrl = when (probe.strategy) {
            TranscodeStrategy.DIRECT_PLAY -> "$localServerBaseUrl/stream/proxy"
            else -> "$localServerBaseUrl/hls/live.m3u8"
        }
        val streamFormat = if (probe.strategy == TranscodeStrategy.DIRECT_PLAY) {
            if (probe.container == "m3u8") "hls" else "mp4"
        } else {
            "hls"
        }

        val params = buildList {
            add("contentUrl=${enc(streamUrl)}")
            add("title=${enc(probe.title)}")
            add("streamFormat=${enc(streamFormat)}")
            add("codecSummary=${enc("${probe.container.uppercase()} · ${probe.videoCodec.uppercase()} / ${probe.audioCodec.uppercase()}")}")
            add("callbackUrl=${enc(localServerBaseUrl)}")
            if (subtitleEnabled) {
                add("subtitleUrl=${enc("$localServerBaseUrl/stream/subtitle.vtt")}")
            }
        }.joinToString("&")

        val launchUrl = "http://${device.ipAddress}:${device.ecpPort}/launch/${device.receiverChannelId}?$params"
        val req = Request.Builder().url(launchUrl).post("".toRequestBody()).build()

        runCatching {
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun sendCommand(
        device: RokuDevice,
        command: String,
        extras: Map<String, String> = emptyMap()
    ): Boolean = withContext(Dispatchers.IO) {
        val extraParams = extras.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
        val query = if (extraParams.isNotEmpty()) "command=${enc(command)}&$extraParams" else "command=${enc(command)}"
        val url = "http://${device.ipAddress}:${device.ecpPort}/input?$query"
        val req = Request.Builder().url(url).post("".toRequestBody()).build()

        runCatching {
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
