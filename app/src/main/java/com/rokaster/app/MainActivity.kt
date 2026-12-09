package com.rokaster.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import com.rokaster.app.cast.RokuCastController
import com.rokaster.app.discovery.RokuDiscoveryManager
import com.rokaster.app.model.MediaProbeResult
import com.rokaster.app.model.RokuDevice
import com.rokaster.app.model.SubtitleTrackInfo
import com.rokaster.app.model.TranscodeStrategy
import com.rokaster.app.server.LocalCastServer
import com.rokaster.app.transcode.MediaPreloaderAndTranscoder
import com.rokaster.app.ui.RoKasterApp
import kotlinx.coroutines.launch

data class IncomingMediaIntent(
    val uri: String,
    val title: String?,
    val headers: Map<String, String>,
    val sidecarSubtitles: List<SubtitleTrackInfo>
)

class MainActivity : ComponentActivity() {

    private lateinit var discoveryManager: RokuDiscoveryManager
    private lateinit var transcoder: MediaPreloaderAndTranscoder
    private lateinit var castController: RokuCastController
    private lateinit var localServer: LocalCastServer

    private val discoveredTvsState = mutableStateOf<List<RokuDevice>>(emptyList())
    private val selectedTvState = mutableStateOf<RokuDevice?>(null)
    private val preloadedMediaState = mutableStateOf<MediaProbeResult?>(null)
    private val isPreloadingState = mutableStateOf(false)
    private val isScanningState = mutableStateOf(false)
    private val castStatusState = mutableStateOf("Pronto para interceptar streams")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        discoveryManager = RokuDiscoveryManager(this)
        transcoder = MediaPreloaderAndTranscoder(this)
        castController = RokuCastController()
        localServer = LocalCastServer(this) { eventJson ->
            castStatusState.value = "Roku TV: $eventJson"
        }
        localServer.start()

        lifecycleScope.launch {
            selectedTvState.value = discoveryManager.getSavedDefaultTv()
            scanForTvs()
        }

        handleIncomingIntent(intent)

        setContent {
            RoKasterApp(
                discoveredTvs = discoveredTvsState.value,
                selectedTv = selectedTvState.value,
                preloadedMedia = preloadedMediaState.value,
                isPreloading = isPreloadingState.value,
                isScanning = isScanningState.value,
                castStatus = castStatusState.value,
                onScanTvs = { scanForTvs() },
                onSelectTv = { device ->
                    lifecycleScope.launch {
                        discoveryManager.saveDefaultTv(device)
                        selectedTvState.value = device
                        castStatusState.value = "TV padrao definida: ${device.friendlyName}"
                    }
                },
                onPreloadUrl = { url, title, headers, subs ->
                    preloadMedia(url, title, headers, subs)
                },
                onCastNow = { probe, audioIdx, subTrack ->
                    castPreparedMedia(probe, audioIdx, subTrack)
                },
                onRemoteCommand = { cmd, extras ->
                    val tv = selectedTvState.value ?: return@RoKasterApp
                    lifecycleScope.launch {
                        castController.sendCommand(tv, cmd, extras)
                    }
                }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val parsed = parseExternalPlayerIntent(intent) ?: return
        preloadMedia(parsed.uri, parsed.title, parsed.headers, parsed.sidecarSubtitles)
    }

    /**
     * Parses Stremio / Kodi / MX / Browser external player intents including headers and sidecar subtitles.
     */
    private fun parseExternalPlayerIntent(intent: Intent?): IncomingMediaIntent? {
        if (intent == null) return null
        val uri: Uri = intent.data ?: intent.getStringExtra(Intent.EXTRA_TEXT)?.let { Uri.parse(it.trim()) } ?: return null
        val title = intent.getStringExtra("title") ?: intent.getStringExtra(Intent.EXTRA_TITLE)

        val headers = mutableMapOf<String, String>()
        intent.getStringArrayExtra("headers")?.let { arr ->
            for (i in 0 until arr.size - 1 step 2) {
                headers[arr[i]] = arr[i + 1]
            }
        }

        val subs = mutableListOf<SubtitleTrackInfo>()
        val subUris = intent.getParcelableArrayExtra("subs")?.filterIsInstance<Uri>().orEmpty()
        val subNames = intent.getStringArrayExtra("subs.name").orEmpty()
        subUris.forEachIndexed { idx, subUri ->
            val label = subNames.getOrNull(idx) ?: "Legenda Externa ${idx + 1}"
            val ext = subUri.toString().substringAfterLast('.', "srt").lowercase()
            subs.add(
                SubtitleTrackInfo(
                    index = idx,
                    language = "por",
                    format = ext,
                    sourceUrl = subUri.toString(),
                    label = label
                )
            )
        }

        return IncomingMediaIntent(
            uri = uri.toString(),
            title = title,
            headers = headers,
            sidecarSubtitles = subs
        )
    }

    private fun scanForTvs() {
        lifecycleScope.launch {
            isScanningState.value = true
            val found = discoveryManager.discoverRokuTvs()
            discoveredTvsState.value = found
            isScanningState.value = false
        }
    }

    private fun preloadMedia(
        uri: String,
        title: String?,
        headers: Map<String, String>,
        subs: List<SubtitleTrackInfo>
    ) {
        lifecycleScope.launch {
            isPreloadingState.value = true
            castStatusState.value = "Pre-carregando faixas de video, audio e legendas..."
            val result = transcoder.preloadAndProbe(
                sourceUri = uri,
                titleHint = title,
                sidecarSubs = subs,
                headers = headers,
                targetDevice = selectedTvState.value
            )
            preloadedMediaState.value = result
            isPreloadingState.value = false
            castStatusState.value = if (selectedTvState.value != null) {
                "Pre-carregado! Pronto para enviar para ${selectedTvState.value!!.friendlyName}"
            } else {
                "Pre-carregado! Toque no icone de TV acima para escolher sua Roku TV."
            }
        }
    }

    private fun castPreparedMedia(
        probe: MediaProbeResult,
        audioIdx: Int,
        subTrack: SubtitleTrackInfo?
    ) {
        val tv = selectedTvState.value ?: run {
            castStatusState.value = "Selecione uma Roku TV primeiro pelo icone de TV."
            return
        }

        lifecycleScope.launch {
            castStatusState.value = "Preparando stream para ${tv.friendlyName}..."
            localServer.activeUpstreamUrl = probe.sourceUri
            localServer.activeUpstreamHeaders = probe.headers

            var hasSubtitle = false
            if (subTrack != null) {
                val vtt = transcoder.convertSubtitleToWebVtt(subTrack.sourceUrl)
                hasSubtitle = vtt != null
            }

            if (probe.strategy != TranscodeStrategy.DIRECT_PLAY) {
                transcoder.startHlsTranscodePipeline(probe, audioIdx)
            }

            val ok = castController.castToRoku(
                device = tv,
                probe = probe,
                localServerBaseUrl = localServer.getBaseUrl(),
                subtitleEnabled = hasSubtitle
            )
            castStatusState.value = if (ok) {
                "Transmitindo '${probe.title}' para ${tv.friendlyName}"
            } else {
                "Falha ao conectar em ${tv.ipAddress}:8060. Verifique se o RoKaster Receiver esta instalado."
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        localServer.stop()
    }
}
