package com.rokaster.app.server

import android.content.Context
import android.net.wifi.WifiManager
import fi.iki.elonen.NanoHTTPD
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.math.BigInteger
import java.net.InetAddress

class LocalCastServer(
    private val context: Context,
    port: Int = 8899,
    private val onRokuEvent: (String) -> Unit
) : NanoHTTPD(port) {

    private val client = OkHttpClient()
    private val hlsDir = File(context.cacheDir, "rokaster_hls")

    @Volatile
    var activeUpstreamUrl: String? = null

    @Volatile
    var activeUpstreamHeaders: Map<String, String> = emptyMap()

    fun getLocalWifiIp(): String {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val ipInt = wm.connectionInfo.ipAddress
        val bytes = BigInteger.valueOf(ipInt.toLong()).toByteArray().reversedArray()
        return runCatching { InetAddress.getByAddress(bytes).hostAddress ?: "127.0.0.1" }
            .getOrDefault("127.0.0.1")
    }

    fun getBaseUrl(): String = "http://${getLocalWifiIp()}:$listeningPort"

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri
        return when {
            uri == "/roku-event" && session.method == Method.POST -> {
                val files = HashMap<String, String>()
                session.parseBody(files)
                val body = files["postData"].orEmpty()
                onRokuEvent(body)
                newFixedLengthResponse(Response.Status.OK, "application/json", "{\"ok\":true}")
            }

            uri == "/stream/subtitle.vtt" -> {
                val vtt = File(hlsDir, "active_sub.vtt")
                if (!vtt.exists()) {
                    newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "No subtitle")
                } else {
                    newChunkedResponse(Response.Status.OK, "text/vtt", FileInputStream(vtt))
                }
            }

            uri.startsWith("/hls/") -> {
                val fileName = uri.removePrefix("/hls/")
                val file = File(hlsDir, fileName)
                if (!file.exists()) {
                    newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Segment pending")
                } else {
                    val mime = if (fileName.endsWith(".m3u8")) "application/vnd.apple.mpegurl" else "video/MP2T"
                    newChunkedResponse(Response.Status.OK, mime, FileInputStream(file))
                }
            }

            uri == "/stream/proxy" -> proxyRemoteOrContentStream(session)

            else -> newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, "RoKaster LAN Server Online")
        }
    }

    private fun proxyRemoteOrContentStream(session: IHTTPSession): Response {
        val target = activeUpstreamUrl ?: return newFixedLengthResponse(
            Response.Status.NOT_FOUND,
            MIME_PLAINTEXT,
            "No active media"
        )

        val rangeHeader = session.headers["range"]
        val reqBuilder = Request.Builder().url(target)
        activeUpstreamHeaders.forEach { (k, v) -> reqBuilder.addHeader(k, v) }
        if (rangeHeader != null) reqBuilder.addHeader("Range", rangeHeader)

        val upstreamResp = client.newCall(reqBuilder.build()).execute()
        val status = if (upstreamResp.code == 206) Response.Status.PARTIAL_CONTENT else Response.Status.OK
        val mime = upstreamResp.header("Content-Type") ?: "video/mp4"
        val bodyStream = upstreamResp.body?.byteStream()
            ?: return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Empty stream")

        return newChunkedResponse(status, mime, bodyStream).apply {
            upstreamResp.header("Content-Range")?.let { addHeader("Content-Range", it) }
            addHeader("Accept-Ranges", "bytes")
        }
    }
}
