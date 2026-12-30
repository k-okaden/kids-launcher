package jp.kidslauncher

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.WindowManager
import android.webkit.*
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** あそびのひろば を表示する。このサイトの外へは出られない。 */
class GameActivity : Activity() {
    private lateinit var web: WebView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    @Volatile private var inject: String? = null
    private val h = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        web = WebView(this)
        setContentView(web)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(false)
        }
        tts = TextToSpeech(this) { ttsReady = it == TextToSpeech.SUCCESS }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = emit(id, "start")
            override fun onDone(id: String) = emit(id, "end")
            override fun onStop(id: String, interrupted: Boolean) = emit(id, "end")
            @Deprecated("") override fun onError(id: String) = emit(id, "error")
        })
        web.addJavascriptInterface(Speech(), "AndroidSpeech")
        val js = assets.open("speech.js").bufferedReader().readText()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
            WebViewCompat.addDocumentStartJavaScript(web, js, setOf("https://k-okaden.github.io"))
        else inject = "<script>$js</script>" // 古い WebView：ページの HTML を取りに行くときに、先頭へ差し込む
        run {
            ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() {
                override fun shouldInterceptRequest(r: WebResourceRequest) = emoji(r) ?: injected(r)
            })
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest) = emoji(r) ?: injected(r)
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) =
                r.isForMainFrame && !Rules.gameUrlAllowed(r.url.toString())
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (r.isForMainFrame) offline()
            }
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { finish(); return true }
        }
        web.webChromeClient = object : WebChromeClient() {
            // おとなメニューの QR 読み取り用。カメラだけ許可し、マイクは許可しない
            override fun onPermissionRequest(r: PermissionRequest) {
                val cam = r.resources.filter { it == PermissionRequest.RESOURCE_VIDEO_CAPTURE }
                if (r.origin.host == "k-okaden.github.io" && cam.isNotEmpty()) r.grant(cam.toTypedArray()) else r.deny()
            }
        }
        web.loadUrl(Rules.GAME_URL)
    }

    /** speech.js が読みこむ絵文字フォント。端末に入っている標準の絵文字を渡す（ドコモの絵文字の代わり） */
    private fun emoji(r: WebResourceRequest): WebResourceResponse? {
        if (r.url.toString() != Rules.GAME_URL + "__emoji.ttf" || !EMOJI_FONT.canRead()) return null
        return WebResourceResponse("font/ttf", null, 200, "OK", mapOf("Cache-Control" to "max-age=604800"), EMOJI_FONT.inputStream())
    }

    /** 裏のスレッドから呼ばれる。ページ以外や失敗時は null を返し、WebView に任せる。 */
    private fun injected(r: WebResourceRequest): WebResourceResponse? {
        val add = inject ?: return null
        val path = r.url.path ?: return null
        if (r.method != "GET" || !Rules.gameUrlAllowed(r.url.toString()) || !(path.endsWith("/") || path.endsWith(".html"))) return null
        return runCatching {
            val c = URL(r.url.toString()).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 8000; c.useCaches = false
            if (c.responseCode != 200) return null
            val html = c.inputStream.bufferedReader().readText()
            val at = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(html)?.range?.last ?: return null
            WebResourceResponse("text/html", "utf-8",
                (html.substring(0, at + 1) + add + html.substring(at + 1)).byteInputStream())
        }.getOrNull()
    }

    private fun offline() {
        web.loadDataWithBaseURL(null, """<meta name=viewport content="width=device-width">
            <body style="margin:0;height:100vh;display:grid;place-content:center;text-align:center;font:bold 32px sans-serif;background:#FFF6E5;color:#4A3B2A">
            <div style="font-size:96px">📡</div>ネットに つながらないよ<br>すこし まってね""", "text/html", "utf-8", null)
        h.postDelayed({ if (!isFinishing) web.loadUrl(Rules.GAME_URL) }, 10_000)
    }

    private fun emit(id: String, type: String) {
        h.post { if (id.toIntOrNull() != null) web.evaluateJavascript("window.__speechEvent&&__speechEvent($id,'$type')", null) }
    }

    inner class Speech {
        @JavascriptInterface fun speak(id: Int, text: String, lang: String, rate: Float, pitch: Float, volume: Float) {
            h.post {
                val t = tts
                if (t == null || !ttsReady) { emit("$id", "error"); return@post }
                t.language = Locale.forLanguageTag(lang.replace('_', '-').ifEmpty { "ja-JP" })
                t.setSpeechRate(rate.coerceIn(0.3f, 2f)); t.setPitch(pitch.coerceIn(0.5f, 2f))
                val p = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume.coerceIn(0f, 1f)) }
                if (t.speak(text.take(500), TextToSpeech.QUEUE_ADD, p, "$id") != TextToSpeech.SUCCESS) emit("$id", "error")
            }
        }
        @JavascriptInterface fun cancel() { h.post { tts?.stop() } }
    }

    override fun onResume() {
        super.onResume()
        if (Ctl.isParent || Ctl.decision().block != Block.NONE) { finish(); return }
        Ctl.current = "game"
        immersive(this)
        web.onResume()
    }
    override fun onPause() { super.onPause(); web.onPause(); tts?.stop() }
    override fun onDestroy() { h.removeCallbacksAndMessages(null); tts?.shutdown(); web.destroy(); super.onDestroy() }
    @Deprecated("") override fun onBackPressed() { if (web.canGoBack()) web.goBack() else finish() }
}
