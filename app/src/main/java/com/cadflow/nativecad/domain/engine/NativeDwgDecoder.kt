package com.cadflow.nativecad.domain.engine

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import com.cadflow.nativecad.domain.model.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * Headless, 100% offline binary AutoCAD .DWG decoder (AC1015–AC1032).
 * Streams raw DWG bytes via a local virtual URL directly into a bundled LibreDWG WASM worker
 * (zero Base64 bloat, zero UI WebView) and returns a native immutable CadDocument for
 * 120Hz Compose Canvas & OpenGL ES 3.0 rendering.
 */
object NativeDwgDecoder {

    private val decodeMutex = Mutex()
    private val tokenGen = AtomicInteger(1)

    @Volatile private var workerWebView: WebView? = null
    @Volatile private var workerReady = CompletableDeferred<Unit>()
    @Volatile private var servedBytes: ByteArray? = null

    private var activeDeferred: CompletableDeferred<String>? = null
    private val chunkBuffer = StringBuilder()

    suspend fun decodeDwgBytes(
        appContext: Context,
        fileName: String,
        bytes: ByteArray,
        dwgVersionLabel: String
    ): CadDocument = decodeMutex.withLock {
        ensureWorkerReady(appContext)

        val tok = tokenGen.incrementAndGet()
        servedBytes = bytes
        val resultDeferred = CompletableDeferred<String>()
        activeDeferred = resultDeferred
        chunkBuffer.setLength(0)

        val url = "https://appassets.androidplatform.net/dwg_input/$tok"
        withContext(Dispatchers.Main) {
            workerWebView?.evaluateJavascript("window.decodeDwgFromUrl('$url');", null)
        }

        val jsonStr = withTimeout(45_000L) { resultDeferred.await() }
        servedBytes = null

        withContext(Dispatchers.Default) {
            parseDecodedJson(fileName, dwgVersionLabel, jsonStr)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun ensureWorkerReady(appContext: Context) {
        if (workerWebView != null && workerReady.isCompleted) return
        val readySignal = CompletableDeferred<Unit>()
        workerReady = readySignal

        withContext(Dispatchers.Main) {
            if (workerWebView != null) {
                readySignal.complete(Unit)
                return@withContext
            }
            val assetLoader = WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(appContext))
                .build()

            val wv = WebView(appContext).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.cacheMode = WebSettings.LOAD_DEFAULT
                addJavascriptInterface(DwgJsBridge(), "DwgBridge")
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest
                    ): WebResourceResponse? {
                        val path = request.url.path ?: ""
                        if (path.startsWith("/dwg_input/")) {
                            val data = servedBytes ?: return null
                            return WebResourceResponse(
                                "application/octet-stream",
                                null,
                                200,
                                "OK",
                                mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store"),
                                ByteArrayInputStream(data)
                            )
                        }
                        val resp = assetLoader.shouldInterceptRequest(request.url) ?: return null
                        when {
                            path.endsWith(".wasm", ignoreCase = true) -> resp.mimeType = "application/wasm"
                            path.endsWith(".js", ignoreCase = true) -> resp.mimeType = "application/javascript"
                            path.endsWith(".html", ignoreCase = true) -> resp.mimeType = "text/html"
                        }
                        val headers = HashMap(resp.responseHeaders ?: emptyMap())
                        headers["Access-Control-Allow-Origin"] = "*"
                        resp.responseHeaders = headers
                        return resp
                    }

                    override fun onPageFinished(view: WebView, url: String) {
                        super.onPageFinished(view, url)
                        if (!readySignal.isCompleted) readySignal.complete(Unit)
                    }
                }
                loadUrl("https://appassets.androidplatform.net/assets/dwg_decoder/decoder.html")
            }
            workerWebView = wv
        }

        withTimeout(15_000L) { readySignal.await() }
    }

    private fun parseDecodedJson(fileName: String, dwgVersion: String, rawJson: String): CadDocument {
        val root = JSONObject(rawJson)
        val layersArr = root.optJSONArray("layers")
        val layers = ArrayList<CadLayer>()
        if (layersArr != null) {
            for (i in 0 until layersArr.length()) {
                val o = layersArr.getJSONObject(i)
                layers.add(
                    CadLayer(
                        name = o.optString("name", "0"),
                        colorArgb = o.optLong("color", 0xFFF1F5F9L),
                        visible = o.optBoolean("visible", true),
                        locked = o.optBoolean("locked", false)
                    )
                )
            }
        }
        if (layers.isEmpty()) layers.add(CadLayer("0"))
        if (layers.all { !it.visible }) {
            for (i in layers.indices) layers[i] = layers[i].copy(visible = true)
        }

        val entsArr = root.optJSONArray("entities")
        val entities = ArrayList<CadEntity>(entsArr?.length() ?: 0)
        if (entsArr != null) {
            for (i in 0 until entsArr.length()) {
                val o = entsArr.getJSONObject(i)
                val layer = o.optString("l", "0")
                val col: Long? = if (o.has("c") && !o.isNull("c")) o.optLong("c") else null
                val id = UUID.randomUUID().toString()
                when (o.optString("t")) {
                    "L" -> entities.add(
                        CadEntity.Line(
                            id = id, layer = layer, colorArgb = col,
                            start = Vec2(o.optDouble("x1").toFloat(), o.optDouble("y1").toFloat()),
                            end = Vec2(o.optDouble("x2").toFloat(), o.optDouble("y2").toFloat())
                        )
                    )
                    "C" -> entities.add(
                        CadEntity.Circle(
                            id = id, layer = layer, colorArgb = col,
                            center = Vec2(o.optDouble("cx").toFloat(), o.optDouble("cy").toFloat()),
                            radius = o.optDouble("r", 1.0).toFloat().coerceAtLeast(1e-4f)
                        )
                    )
                    "A" -> entities.add(
                        CadEntity.Arc(
                            id = id, layer = layer, colorArgb = col,
                            center = Vec2(o.optDouble("cx").toFloat(), o.optDouble("cy").toFloat()),
                            radius = o.optDouble("r", 1.0).toFloat().coerceAtLeast(1e-4f),
                            startAngleDeg = o.optDouble("sa").toFloat(),
                            sweepAngleDeg = o.optDouble("sw", 90.0).toFloat()
                        )
                    )
                    "P" -> {
                        val ptsArr = o.optJSONArray("p")
                        if (ptsArr != null && ptsArr.length() >= 4) {
                            val pts = ArrayList<Vec2>(ptsArr.length() / 2)
                            var k = 0
                            while (k + 1 < ptsArr.length()) {
                                pts.add(Vec2(ptsArr.optDouble(k).toFloat(), ptsArr.optDouble(k + 1).toFloat()))
                                k += 2
                            }
                            entities.add(
                                CadEntity.Polyline(
                                    id = id, layer = layer, colorArgb = col,
                                    points = pts, closed = o.optBoolean("cl", false)
                                )
                            )
                        }
                    }
                    "T" -> {
                        val txt = o.optString("tx", "")
                        if (txt.isNotBlank()) {
                            entities.add(
                                CadEntity.TextAnnotation(
                                    id = id, layer = layer, colorArgb = col,
                                    position = Vec2(o.optDouble("x").toFloat(), o.optDouble("y").toFloat()),
                                    text = txt,
                                    height = o.optDouble("h", 0.45).toFloat().coerceAtLeast(0.1f)
                                )
                            )
                        }
                    }
                }
            }
        }

        if (entities.isEmpty()) {
            error("Decoded $fileName ($dwgVersion), but no visible 2D/3D entities were found.")
        }

        return CadDocument(
            id = UUID.randomUUID().toString(),
            fileName = fileName,
            format = "DWG",
            layers = layers,
            entities = entities,
            metadata = mapOf(
                "Format" to dwgVersion,
                "Entities" to entities.size.toString(),
                "Layers" to layers.size.toString(),
                "Decoder" to "LibreDWG WASM (Offline)"
            )
        )
    }

    private class DwgJsBridge {
        @JavascriptInterface
        fun onChunk(part: String) {
            chunkBuffer.append(part)
        }

        @JavascriptInterface
        fun onComplete() {
            val payload = chunkBuffer.toString()
            chunkBuffer.setLength(0)
            activeDeferred?.complete(payload)
        }

        @JavascriptInterface
        fun onError(message: String) {
            chunkBuffer.setLength(0)
            activeDeferred?.completeExceptionally(IllegalStateException(message))
        }
    }
}
