package com.tunemind.app.ui.screens

import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.tunemind.app.domain.voice.ResearchAnswer
import com.tunemind.app.provider.RecordingLinks

@Composable
internal fun ResearchAnswerView(answer: ResearchAnswer, foreground: Color, accent: Color) {
    val browser = LocalUriHandler.current
    val context = androidx.compose.ui.platform.LocalContext.current
    fun visit(url: String) {
        if (RecordingLinks.safeHost(url) == null) return
        runCatching { browser.openUri(url) }.onFailure {
            android.widget.Toast.makeText(context, "Couldn’t open this link", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Google Search", color = accent, fontSize = 12.sp)
        Text(answer.text, color = foreground, fontSize = 16.sp, lineHeight = 24.sp)
        answer.links.forEachIndexed { i, url ->
            Text("[${i+1}]  ${RecordingLinks.safeHost(url)} ↗", color = accent, fontSize = 14.sp,
                modifier = Modifier.fillMaxWidth().clickable { visit(url) }.padding(vertical = 8.dp))
        }
        // Render Google's supplied markup intact. No Javascript, device access, cookies, or network subrequests.
        answer.suggestions.forEachIndexed { i, html ->
            key(i, html) {
                AndroidView(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            setBackgroundColor(android.graphics.Color.TRANSPARENT)
                            isSaveEnabled = false
                            settings.apply {
                                javaScriptEnabled = false
                                allowFileAccess = false
                                allowContentAccess = false
                                blockNetworkLoads = true
                                cacheMode = WebSettings.LOAD_NO_CACHE
                                domStorageEnabled = false
                                setSupportMultipleWindows(false)
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    if (request.isForMainFrame && request.hasGesture()) visit(request.url.toString())
                                    return true
                                }
                            }
                            loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                        }
                    },
                    onRelease = { it.destroy() },
                    update = {}
                )
            }
        }
    }
}
