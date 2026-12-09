package com.rokaster.app.ui

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.rokaster.app.extractor.WebVideoExtractor
import com.rokaster.app.model.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoKasterApp(
    discoveredTvs: List<RokuDevice>,
    selectedTv: RokuDevice?,
    preloadedMedia: MediaProbeResult?,
    isPreloading: Boolean,
    isScanning: Boolean,
    castStatus: String,
    onScanTvs: () -> Unit,
    onSelectTv: (RokuDevice) -> Unit,
    onPreloadUrl: (String, String?, Map<String, String>, List<SubtitleTrackInfo>) -> Unit,
    onCastNow: (MediaProbeResult, Int, SubtitleTrackInfo?) -> Unit,
    onRemoteCommand: (String, Map<String, String>) -> Unit
) {
    var activeTab by remember { mutableIntStateOf(0) }
    var showTvPicker by remember { mutableStateOf(false) }
    var webUrlInput by remember { mutableStateOf("https://") }
    var extractedStreams by remember { mutableStateOf<List<ExtractedWebStream>>(emptyList()) }
    var selectedAudioIdx by remember { mutableIntStateOf(0) }
    var selectedSubTrack by remember { mutableStateOf<SubtitleTrackInfo?>(null) }

    val darkBg = Color(0xFF090D16)
    val surfaceBg = Color(0xFF111827)
    val accentAmber = Color(0xFFF59E0B)

    Scaffold(
        containerColor = darkBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = surfaceBg,
                    titleContentColor = Color.White
                ),
                title = {
                    Column {
                        Text("RoKaster", fontWeight = FontWeight.Bold)
                        Text(
                            text = selectedTv?.friendlyName ?: "Nenhuma Roku TV selecionada",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (selectedTv != null) accentAmber else Color(0xFF94A3B8)
                        )
                    }
                },
                actions = {
                    // TV Discovery & Selection Icon (remembers chosen TV for all future casts)
                    IconButton(onClick = {
                        onScanTvs()
                        showTvPicker = true
                    }) {
                        Icon(
                            imageVector = if (selectedTv != null) Icons.Default.CastConnected else Icons.Default.Tv,
                            contentDescription = "Selecionar Roku TV",
                            tint = if (selectedTv != null) accentAmber else Color.White
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = surfaceBg) {
                NavigationBarItem(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    icon = { Icon(Icons.Default.Cast, contentDescription = null) },
                    label = { Text("Transmissao") }
                )
                NavigationBarItem(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    icon = { Icon(Icons.Default.Language, contentDescription = null) },
                    label = { Text("Extrator Web") }
                )
                NavigationBarItem(
                    selected = activeTab == 2,
                    onClick = { activeTab = 2 },
                    icon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                    label = { Text("Formatos") }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = castStatus,
                color = Color(0xFFCBD5E1),
                style = MaterialTheme.typography.bodySmall
            )

            when (activeTab) {
                0 -> {
                    if (isPreloading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = accentAmber)
                    }
                    if (preloadedMedia != null) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = surfaceBg),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(preloadedMedia.title, color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${preloadedMedia.container.uppercase()} · ${preloadedMedia.videoCodec.uppercase()} · ${preloadedMedia.audioCodec.uppercase()} · ${preloadedMedia.resolution}",
                                    color = Color(0xFF94A3B8),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    "Motor: ${preloadedMedia.strategy.label}",
                                    color = accentAmber,
                                    style = MaterialTheme.typography.labelMedium
                                )

                                Text("Faixas de Audio", color = Color.White, style = MaterialTheme.typography.labelLarge)
                                preloadedMedia.audioTracks.forEach { track ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { selectedAudioIdx = track.index }
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(
                                            selected = selectedAudioIdx == track.index,
                                            onClick = { selectedAudioIdx = track.index }
                                        )
                                        Text(track.label, color = Color(0xFFE2E8F0))
                                    }
                                }

                                Text("Legendas Pre-carregadas", color = Color.White, style = MaterialTheme.typography.labelLarge)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { selectedSubTrack = null }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = selectedSubTrack == null,
                                        onClick = { selectedSubTrack = null }
                                    )
                                    Text("Sem Legenda", color = Color(0xFFE2E8F0))
                                }
                                preloadedMedia.subtitleTracks.forEach { sub ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { selectedSubTrack = sub }
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(
                                            selected = selectedSubTrack == sub,
                                            onClick = { selectedSubTrack = sub }
                                        )
                                        Text(sub.label, color = Color(0xFFE2E8F0))
                                    }
                                }

                                Button(
                                    onClick = { onCastNow(preloadedMedia, selectedAudioIdx, selectedSubTrack) },
                                    colors = ButtonDefaults.buttonColors(containerColor = accentAmber, contentColor = Color.Black),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        if (selectedTv != null) "Transmitir para ${selectedTv.friendlyName}" else "Escolher Roku TV",
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(onClick = { onRemoteCommand("pause", emptyMap()) }, modifier = Modifier.weight(1f)) {
                                        Text("Pause")
                                    }
                                    OutlinedButton(onClick = { onRemoteCommand("play", emptyMap()) }, modifier = Modifier.weight(1f)) {
                                        Text("Play")
                                    }
                                    OutlinedButton(onClick = { onRemoteCommand("stop", emptyMap()) }, modifier = Modifier.weight(1f)) {
                                        Text("Parar")
                                    }
                                }
                            }
                        }
                    } else {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = surfaceBg),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Player Externo Pronto (Stremio / Navegadores)", color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Ao abrir um filme ou episodio no Stremio, toque em 'Abrir com Player Externo' e selecione o RoKaster. O pre-carregamento do video, audio e legendas iniciara automaticamente.",
                                    color = Color(0xFF94A3B8),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }

                1 -> {
                    val context = LocalContext.current
                    var loadedPageUrl by remember { mutableStateOf<String?>(null) }
                    var webViewRef by remember { mutableStateOf<android.webkit.WebView?>(null) }
                    val extractor = remember {
                        WebVideoExtractor(
                            context = context,
                            onStreamDetected = { found ->
                                extractedStreams = (extractedStreams + found).distinctBy { it.url }
                            },
                            onPageUrlChanged = { currentUrl ->
                                webUrlInput = currentUrl
                            }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = webUrlInput,
                            onValueChange = { webUrlInput = it },
                            label = { Text("Link do site com video") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = {
                            extractor.resetSession()
                            extractedStreams = emptyList()
                            val target = webUrlInput.trim().let {
                                if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it"
                            }
                            loadedPageUrl = target
                            webViewRef?.loadUrl(target)
                        }) {
                            Text("Abrir")
                        }
                    }

                    Text(
                        text = "Navegue na pagina e aperte Play no player. Streams capturados: ${extractedStreams.size}",
                        color = if (extractedStreams.isNotEmpty()) accentAmber else Color(0xFF94A3B8),
                        style = MaterialTheme.typography.labelMedium
                    )

                    if (loadedPageUrl != null) {
                        AndroidView(
                            factory = {
                                extractor.createSnifferWebView().apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    webViewRef = this
                                    loadUrl(loadedPageUrl!!)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(290.dp)
                        )
                    }

                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        items(extractedStreams) { stream ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = surfaceBg),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onPreloadUrl(stream.url, stream.title, stream.headers, stream.detectedSubtitles)
                                        activeTab = 0
                                    }
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(stream.title, color = Color.White, fontWeight = FontWeight.Medium)
                                    Text(
                                        "${stream.format.uppercase()} · ${stream.quality}",
                                        color = accentAmber,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    Text(
                                        stream.url,
                                        color = Color(0xFF94A3B8),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                2 -> {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            Text("Video Suportado", color = accentAmber, fontWeight = FontWeight.Bold)
                        }
                        items(SupportedFormatsCatalog.videoFormats) { fmt ->
                            Text("• $fmt", color = Color(0xFFE2E8F0))
                        }
                        item {
                            Spacer(Modifier.height(8.dp))
                            Text("Audio Suportado", color = accentAmber, fontWeight = FontWeight.Bold)
                        }
                        items(SupportedFormatsCatalog.audioFormats) { fmt ->
                            Text("• $fmt", color = Color(0xFFE2E8F0))
                        }
                        item {
                            Spacer(Modifier.height(8.dp))
                            Text("Legendas Suportadas", color = accentAmber, fontWeight = FontWeight.Bold)
                        }
                        items(SupportedFormatsCatalog.subtitleFormats) { fmt ->
                            Text("• $fmt", color = Color(0xFFE2E8F0))
                        }
                    }
                }
            }
        }
    }

    if (showTvPicker) {
        ModalBottomSheet(
            onDismissRequest = { showTvPicker = false },
            containerColor = surfaceBg
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Roku TVs na Rede Local", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = onScanTvs) {
                        Icon(Icons.Default.Refresh, contentDescription = "Buscar novamente", tint = accentAmber)
                    }
                }

                if (isScanning) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = accentAmber)
                }

                if (discoveredTvs.isEmpty() && !isScanning) {
                    Text(
                        "Nenhuma Roku TV encontrada. Verifique se o celular e a TV estao no mesmo Wi-Fi.",
                        color = Color(0xFF94A3B8)
                    )
                } else {
                    discoveredTvs.forEach { tv ->
                        val isCurrent = tv.id == selectedTv?.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isCurrent) Color(0xFF1E293B) else Color.Transparent,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    onSelectTv(tv)
                                    showTvPicker = false
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(tv.friendlyName, color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text("${tv.modelName} · ${tv.ipAddress}", color = Color(0xFF94A3B8), style = MaterialTheme.typography.bodySmall)
                            }
                            if (isCurrent) {
                                Text("Padrao", color = accentAmber, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
