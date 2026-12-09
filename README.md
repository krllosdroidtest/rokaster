# RoKaster (Android)

App Android em Kotlin + Jetpack Compose que atua como **Player Externo** (Stremio, navegadores, gerenciadores de arquivos), pré-carrega faixas de vídeo, áudio e legenda, executa remux/transcodificação pesada localmente via FFmpegKit + NanoHTTPD e transmite pela rede Wi-Fi para o **RoKaster Receiver** na Roku TV.

## Recursos Implementados
- **Player Externo (Stremio / Kodi / Browser)**: `AndroidManifest.xml` registrado com `ACTION_VIEW` e `ACTION_SEND` para todos os containers e streams (`MP4`, `MKV`, `MOV`, `WEBM`, `AVI`, `WMV`, `FLV`, `3GP`, `M3U`, `M3U8`, `MP3`, `AAC`, `FLAC`, `ALAC`, `WAV`), capturando headers HTTP e legendas externas (`subs` / `subs.name`).
- **Pré-carregamento e Motor Pesado no Android**: `MediaPreloaderAndTranscoder.kt` analisa codecs (`H.264`, `H.265/HEVC`, `VP9`, `AV1`, `FLAC`, `ALAC`, `PCM`) antes da seleção da TV, converte legendas (`SRT`, `ASS`, `SSA`, `SUB`, `TTML`) para `WebVTT` e serve via `LocalCastServer.kt` (NanoHTTPD).
- **Ícone de TV na Barra Superior & TV Padrão Persistente**: `RokuDiscoveryManager.kt` faz varredura SSDP (`roku:ecp`) para encontrar múltiplas Roku TVs na rede local e salva a TV escolhida em `DataStore` para futuras transmissões automáticas.
- **Aba Extrator Web**: `WebVideoExtractor.kt` intercepta requisições `.m3u8`, `.mp4`, `.webm` e tags `<video>`/`<source>` em páginas da internet para extrair o link direto de reprodução.

## Como Gerar o Arquivo APK
1. Abra a pasta `android-rokaster/` no **Android Studio** (Ladybug ou mais recente) e clique em **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
2. Ou via terminal (com JDK 17 e Android SDK instalados):
   ```bash
   cd android-rokaster
   gradle wrapper
   ./gradlew assembleDebug
   ```
   O APK será gerado em `app/build/outputs/apk/debug/app-debug.apk`.
