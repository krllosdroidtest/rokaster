package com.rokaster.app.transcode

import android.content.Context
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFprobeKit
import com.rokaster.app.model.AudioTrackInfo
import com.rokaster.app.model.MediaProbeResult
import com.rokaster.app.model.RokuDevice
import com.rokaster.app.model.SubtitleTrackInfo
import com.rokaster.app.model.TranscodeStrategy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class MediaPreloaderAndTranscoder(private val context: Context) {

    private val workDir = File(context.cacheDir, "rokaster_hls").apply { mkdirs() }

    /**
     * Pre-loads incoming video/audio/subtitle metadata before TV selection.
     * Uses FFprobeKit to inspect codecs (H.264, H.265/HEVC, VP9, AV1, FLAC, ALAC, WAV, AVI, WMV, FLV, 3GP, M3U8).
     */
    suspend fun preloadAndProbe(
        sourceUri: String,
        titleHint: String?,
        sidecarSubs: List<SubtitleTrackInfo>,
        headers: Map<String, String>,
        targetDevice: RokuDevice?
    ): MediaProbeResult = withContext(Dispatchers.IO) {
        val lower = sourceUri.lowercase()
        val container = inferContainer(lower)

        val session = FFprobeKit.getMediaInformation(sourceUri)
        val info = session.mediaInformation

        val videoStream = info?.streams?.firstOrNull { it.type == "video" }
        val audioStreams = info?.streams?.filter { it.type == "audio" }.orEmpty()
        val subStreams = info?.streams?.filter { it.type == "subtitle" }.orEmpty()

        val vCodec = videoStream?.codec ?: inferVideoCodec(container)
        val aCodec = audioStreams.firstOrNull()?.codec ?: inferAudioCodec(container)
        val width = videoStream?.width ?: 1920
        val height = videoStream?.height ?: 1080
        val duration = info?.duration?.toDoubleOrNull()?.toLong() ?: 0L

        val strategy = decideStrategy(container, vCodec, aCodec, targetDevice)

        val parsedAudio = if (audioStreams.isNotEmpty()) {
            audioStreams.mapIndexed { idx, s ->
                val lang = s.getStringProperty("tags.language") ?: "und"
                AudioTrackInfo(
                    index = idx,
                    language = lang,
                    codec = s.codec ?: "aac",
                    channels = "${s.channelLayout ?: "stereo"}",
                    label = "Faixa ${idx + 1} (${lang.uppercase()} · ${(s.codec ?: "aac").uppercase()})"
                )
            }
        } else {
            listOf(AudioTrackInfo(0, "por", aCodec, "stereo", "Faixa Principal (${aCodec.uppercase()})"))
        }

        val embeddedSubs = subStreams.mapIndexed { idx, s ->
            val lang = s.getStringProperty("tags.language") ?: "por"
            SubtitleTrackInfo(
                index = idx,
                language = lang,
                format = s.codec ?: "srt",
                sourceUrl = "embedded://$idx",
                label = "Embutida ${idx + 1} (${lang.uppercase()} · ${(s.codec ?: "SRT").uppercase()})"
            )
        }

        MediaProbeResult(
            sourceUri = sourceUri,
            title = titleHint?.takeIf { it.isNotBlank() } ?: Uri.parse(sourceUri).lastPathSegment ?: "Stream RoKaster",
            container = container,
            videoCodec = vCodec,
            audioCodec = aCodec,
            resolution = "${width}x${height}",
            durationSeconds = duration,
            strategy = strategy,
            audioTracks = parsedAudio,
            subtitleTracks = (sidecarSubs + embeddedSubs),
            headers = headers,
            isPreloaded = true
        )
    }

    private fun decideStrategy(
        container: String,
        videoCodec: String,
        audioCodec: String,
        device: RokuDevice?
    ): TranscodeStrategy {
        val v = videoCodec.lowercase()
        val a = audioCodec.lowercase()
        val c = container.lowercase()

        val rokuNativeContainers = setOf("mp4", "mov", "mkv", "m3u8", "m3u", "webm")
        val legacyContainers = setOf("avi", "wmv", "flv", "3gp")
        val losslessOrUncommonAudio = setOf("flac", "alac", "pcm", "wav", "dts", "truehd")

        if (c in legacyContainers) return TranscodeStrategy.TRANSCODE_H264_AAC
        if (v.contains("av1") && device?.supportsAv1 != true) return TranscodeStrategy.TRANSCODE_H264_AAC
        if (v.contains("hevc") && device?.supportsHevc != true) return TranscodeStrategy.TRANSCODE_H264_AAC
        if (v.contains("vp9") && c == "webm") return TranscodeStrategy.REMUX_HLS
        if (a in losslessOrUncommonAudio) return TranscodeStrategy.REMUX_HLS
        if (c in rokuNativeContainers && (v.contains("h264") || v.contains("avc") || c == "m3u8")) {
            return TranscodeStrategy.DIRECT_PLAY
        }
        return TranscodeStrategy.REMUX_HLS
    }

    /**
     * Converts any subtitle (SRT, ASS, SSA, SUB, TTML) into Roku-ready WebVTT.
     */
    suspend fun convertSubtitleToWebVtt(inputPathOrUrl: String): File? = withContext(Dispatchers.IO) {
        val outFile = File(workDir, "active_sub.vtt")
        if (outFile.exists()) outFile.delete()
        val cmd = "-y -i \"$inputPathOrUrl\" -c:s webvtt \"${outFile.absolutePath}\""
        val session = FFmpegKit.execute(cmd)
        if (session.returnCode.isValueSuccess && outFile.exists()) outFile else null
    }

    /**
     * Starts heavy-lifting remux or full H.264/AAC transcode to local HLS segments served by NanoHTTPD.
     */
    fun startHlsTranscodePipeline(
        probe: MediaProbeResult,
        audioTrackIndex: Int = 0
    ): File {
        workDir.listFiles()?.forEach { if (it.name.endsWith(".ts") || it.name == "live.m3u8") it.delete() }
        val playlist = File(workDir, "live.m3u8")

        val videoArgs = when (probe.strategy) {
            TranscodeStrategy.REMUX_HLS -> "-c:v copy"
            else -> "-c:v libx264 -preset ultrafast -tune zerolatency -pix_fmt yuv420p"
        }

        val cmd = buildString {
            append("-y -i \"${probe.sourceUri}\" ")
            append("-map 0:v:0? -map 0:a:$audioTrackIndex? ")
            append("$videoArgs ")
            append("-c:a aac -ac 2 -b:a 192k ")
            append("-f hls -hls_time 4 -hls_list_size 0 -hls_flags delete_segments+append_list ")
            append("\"${playlist.absolutePath}\"")
        }

        FFmpegKit.executeAsync(cmd) { }
        return playlist
    }

    private fun inferContainer(uri: String): String = when {
        ".m3u8" in uri -> "m3u8"
        ".m3u" in uri -> "m3u"
        ".mkv" in uri -> "mkv"
        ".mov" in uri -> "mov"
        ".webm" in uri -> "webm"
        ".avi" in uri -> "avi"
        ".wmv" in uri -> "wmv"
        ".flv" in uri -> "flv"
        ".3gp" in uri -> "3gp"
        ".flac" in uri -> "flac"
        ".alac" in uri -> "alac"
        ".wav" in uri -> "wav"
        ".mp3" in uri -> "mp3"
        ".aac" in uri -> "aac"
        else -> "mp4"
    }

    private fun inferVideoCodec(container: String): String = when (container) {
        "webm" -> "vp9"
        "avi", "flv", "wmv" -> "mpeg4"
        else -> "h264"
    }

    private fun inferAudioCodec(container: String): String = when (container) {
        "flac", "alac", "wav", "mp3", "aac" -> container
        else -> "aac"
    }
}
