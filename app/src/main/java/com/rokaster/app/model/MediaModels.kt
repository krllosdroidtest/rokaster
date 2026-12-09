package com.rokaster.app.model

enum class TranscodeStrategy(val label: String) {
    DIRECT_PLAY("Envio Direto (Direct Play)"),
    REMUX_HLS("Remux Rapido para HLS/TS"),
    TRANSCODE_H264_AAC("Transcodificacao Completa (H.264 + AAC)")
}

data class RokuDevice(
    val id: String,
    val friendlyName: String,
    val modelName: String,
    val ipAddress: String,
    val ecpPort: Int = 8060,
    val receiverChannelId: String = "dev",
    val supportsHevc: Boolean = true,
    val supportsAv1: Boolean = false,
    val supportsVp9: Boolean = true
)

data class AudioTrackInfo(
    val index: Int,
    val language: String,
    val codec: String,
    val channels: String,
    val label: String
)

data class SubtitleTrackInfo(
    val index: Int,
    val language: String,
    val format: String,
    val sourceUrl: String,
    val label: String
)

data class MediaProbeResult(
    val sourceUri: String,
    val title: String,
    val container: String,
    val videoCodec: String,
    val audioCodec: String,
    val resolution: String,
    val durationSeconds: Long,
    val strategy: TranscodeStrategy,
    val audioTracks: List<AudioTrackInfo>,
    val subtitleTracks: List<SubtitleTrackInfo>,
    val headers: Map<String, String> = emptyMap(),
    val isPreloaded: Boolean = false
)

data class ExtractedWebStream(
    val url: String,
    val title: String,
    val format: String,
    val quality: String,
    val headers: Map<String, String>,
    val detectedSubtitles: List<SubtitleTrackInfo> = emptyList()
)

object SupportedFormatsCatalog {
    val videoFormats = listOf(
        "MP4 (H.264)",
        "MKV (H.264)",
        "MOV (H.264)",
        "MP4 / MKV / MOV com H.265 (HEVC)",
        "MKV / WEBM com VP9",
        "MP4 / MKV com AV1 (modelos compativeis / fallback H.264)",
        "AVI",
        "WMV",
        "FLV",
        "3GP",
        "M3U e M3U8"
    )

    val audioFormats = listOf(
        "MP3",
        "AAC",
        "FLAC",
        "ALAC",
        "WAV (PCM)"
    )

    val subtitleFormats = listOf(
        "SRT (SubRip -> WebVTT)",
        "VTT (WebVTT Nativo)",
        "ASS / SSA (Convertido via FFmpeg)",
        "SUB / IDX",
        "TTML / DFXP"
    )
}
