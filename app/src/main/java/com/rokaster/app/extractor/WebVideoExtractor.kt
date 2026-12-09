package com.rokaster.app.extractor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.rokaster.app.model.ExtractedWebStream
import com.rokaster.app.model.SubtitleTrackInfo

/**
 * Interactive WebView + deep network & DOM sniffer (compatible with iframe/Cloudflare video sites
 * like DooPlay/anime portals, Blogger/GoogleVideo, HLS/M3U8, MP4, and sidecar VTT/SRT subtitles).
 */
class WebVideoExtractor(
    private val context: Context,
    private val onStreamDetected: (ExtractedWebStream) -> Unit,
    private val onPageUrlChanged: ((String) -> Unit)? = null
) {
    private val detectedUrls = linkedSetOf<String>()

    private val mediaExtensionRegex = Regex(
        ".*\\.(m3u8|m3u|mpd|mp4|mkv|mov|webm|avi|wmv|flv|3gp|mp3|aac|flac|alac|wav)(\\?.*)?$",
        RegexOption.IGNORE_CASE
    )
    private val extensionlessVideoHintRegex = Regex(
        "(videoplayback|googlevideo\\.com|blogger\\.com/video|mime=video|type=m3u8|/hls/|/manifest|master\\.txt)",
        RegexOption.IGNORE_CASE
    )
    private val subRegex = Regex(".*\\.(vtt|srt|ass|ssa|ttml)(\\?.*)?$", RegexOption.IGNORE_CASE)

    // Common ad/tracker hosts ignored during media sniffing
    private val blockedAdHosts = setOf(
        "doubleclick.net", "googlesyndication.com", "adservice.google.com",
        "popads.net", "popcash.net", "exoclick.com", "trafficjunky.net",
        "propellerads.com", "acscdn.com", "onclickalgo.com"
    )

    fun resetSession() {
        detectedUrls.clear()
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun createSnifferWebView(): WebView {
        CookieManager.getInstance().setAcceptCookie(true)

        return WebView(context).apply {
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.userAgentString =
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

            addJavascriptInterface(object {
                @JavascriptInterface
                fun onMediaCandidate(rawUrl: String, pageTitle: String, pageUrl: String, kind: String) {
                    val url = rawUrl.trim()
                    if (!url.startsWith("http") || !detectedUrls.add(url)) return

                    val cookies = runCatching { CookieManager.getInstance().getCookie(pageUrl) }.getOrNull().orEmpty()
                    val headers = buildMap {
                        put("Referer", pageUrl.ifBlank { url })
                        put("User-Agent", settings.userAgentString)
                        if (cookies.isNotBlank()) put("Cookie", cookies)
                    }

                    if (kind == "subtitle" || subRegex.matches(url)) {
                        val fmt = inferFormat(url, "vtt")
                        val sub = SubtitleTrackInfo(
                            index = 0,
                            language = "por",
                            format = fmt,
                            sourceUrl = url,
                            label = "Legenda Web (${fmt.uppercase()})"
                        )
                        onStreamDetected(
                            ExtractedWebStream(
                                url = url,
                                title = "Legenda Detectada (${fmt.uppercase()})",
                                format = fmt,
                                quality = "Legenda",
                                headers = headers,
                                detectedSubtitles = listOf(sub)
                            )
                        )
                    } else {
                        val fmt = inferFormat(url, if (".m3u8" in url.lowercase()) "m3u8" else "mp4")
                        onStreamDetected(
                            ExtractedWebStream(
                                url = url,
                                title = pageTitle.ifBlank { "Vídeo Extraído da Web" },
                                format = fmt,
                                quality = if (fmt == "m3u8") "HLS Adaptativo" else "Stream Direto",
                                headers = headers
                            )
                        )
                    }
                }
            }, "RoKasterBridge")

            webChromeClient = WebChromeClient()

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val host = request?.url?.host?.lowercase().orEmpty()
                    if (blockedAdHosts.any { host == it || host.endsWith(".$it") }) {
                        return true // Block popup ad redirects while staying on the episode page
                    }
                    return false
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (!url.isNullOrBlank()) onPageUrlChanged?.invoke(url)
                }

                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val reqUrl = request?.url?.toString().orEmpty()
                    val host = request?.url?.host?.lowercase().orEmpty()

                    if (blockedAdHosts.any { host == it || host.endsWith(".$it") }) {
                        return WebResourceResponse("text/plain", "utf-8", null)
                    }

                    val isMedia = mediaExtensionRegex.matches(reqUrl) || extensionlessVideoHintRegex.containsMatchIn(reqUrl)
                    val isSubtitle = subRegex.matches(reqUrl)

                    if ((isMedia || isSubtitle) && !reqUrl.endsWith(".ts", ignoreCase = true) && detectedUrls.add(reqUrl)) {
                        val pageUrl = view?.url ?: reqUrl
                        val pageTitle = view?.title ?: "Stream Interceptado"
                        val cookies = runCatching { CookieManager.getInstance().getCookie(reqUrl) }.getOrNull().orEmpty()
                        val mergedHeaders = LinkedHashMap<String, String>().apply {
                            request?.requestHeaders?.let { putAll(it) }
                            putIfAbsent("Referer", pageUrl)
                            if (cookies.isNotBlank()) putIfAbsent("Cookie", cookies)
                        }

                        if (isSubtitle) {
                            val fmt = inferFormat(reqUrl, "vtt")
                            val sub = SubtitleTrackInfo(0, "por", fmt, reqUrl, "Legenda Web (${fmt.uppercase()})")
                            onStreamDetected(
                                ExtractedWebStream(
                                    url = reqUrl,
                                    title = "Legenda Detectada",
                                    format = fmt,
                                    quality = "Legenda",
                                    headers = mergedHeaders,
                                    detectedSubtitles = listOf(sub)
                                )
                            )
                        } else {
                            val fmt = inferFormat(reqUrl, if ("m3u8" in reqUrl.lowercase()) "m3u8" else "mp4")
                            onStreamDetected(
                                ExtractedWebStream(
                                    url = reqUrl,
                                    title = pageTitle,
                                    format = fmt,
                                    quality = if (fmt == "m3u8") "HLS Adaptativo" else "Interceptado Rede",
                                    headers = mergedHeaders
                                )
                            )
                        }
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.evaluateJavascript(buildDeepSnifferScript(), null)
                }
            }
        }
    }

    /**
     * Hooks HTMLMediaElement, fetch, XHR, JWPlayer/Plyr configs, and scans nested iframes.
     */
    private fun buildDeepSnifferScript(): String = """
        (function() {
          if (window.__rokasterHooked) return;
          window.__rokasterHooked = true;

          var mediaRx = /\.(m3u8|m3u|mpd|mp4|mkv|mov|webm|avi|wmv|flv|3gp)(\?.*)?$|videoplayback|googlevideo\.com|blogger\.com\/video/i;
          var subRx = /\.(vtt|srt|ass|ssa|ttml)(\?.*)?$/i;

          function report(u, kind) {
            if (!u || typeof u !== 'string') return;
            if (u.startsWith('//')) u = window.location.protocol + u;
            if (!u.startsWith('http')) return;
            if (kind === 'subtitle' || subRx.test(u)) {
              RoKasterBridge.onMediaCandidate(u, document.title || 'Legenda', window.location.href, 'subtitle');
            } else if (mediaRx.test(u)) {
              RoKasterBridge.onMediaCandidate(u, document.title || 'Vídeo Web', window.location.href, 'video');
            }
          }

          function scanDom(doc) {
            try {
              doc.querySelectorAll('video, video source, audio, audio source').forEach(function(el) {
                report(el.currentSrc || el.src, 'video');
              });
              doc.querySelectorAll('track').forEach(function(tr) {
                report(tr.src, 'subtitle');
              });
              doc.querySelectorAll('iframe').forEach(function(fr) {
                try {
                  if (fr.contentDocument) scanDom(fr.contentDocument);
                } catch (e) {}
              });
            } catch (e) {}
          }

          var origFetch = window.fetch;
          window.fetch = function(input) {
            try {
              var u = typeof input === 'string' ? input : (input && input.url);
              report(u, 'video');
            } catch (e) {}
            return origFetch.apply(this, arguments);
          };

          var origOpen = XMLHttpRequest.prototype.open;
          XMLHttpRequest.prototype.open = function(method, url) {
            try { report(url, 'video'); } catch (e) {}
            return origOpen.apply(this, arguments);
          };

          var origPlay = HTMLMediaElement.prototype.play;
          HTMLMediaElement.prototype.play = function() {
            try { report(this.currentSrc || this.src, 'video'); } catch (e) {}
            return origPlay.apply(this, arguments);
          };

          scanDom(document);
          var obs = new MutationObserver(function() { scanDom(document); });
          if (document.body) obs.observe(document.body, { childList: true, subtree: true, attributes: true });
        })();
    """.trimIndent()

    private fun inferFormat(url: String, fallback: String): String {
        val clean = url.substringBefore('?').lowercase()
        val ext = clean.substringAfterLast('.', "")
        return if (ext in setOf("m3u8", "m3u", "mpd", "mp4", "mkv", "mov", "webm", "avi", "wmv", "flv", "3gp", "mp3", "aac", "flac", "alac", "wav", "vtt", "srt", "ass", "ssa", "ttml")) {
            ext
        } else {
            fallback
        }
    }
}
