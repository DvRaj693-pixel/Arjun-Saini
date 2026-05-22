package com.example.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebSandbox(
    url: String,
    jsPayload: String?,
    onConsoleLog: (String) -> Unit,
    onJsFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isLoading by remember { mutableStateOf(false) }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }

    // Track URLs and trigger loads
    LaunchedEffect(url) {
        webViewInstance?.loadUrl(url)
    }

    // Monitor for automated click payloads
    LaunchedEffect(jsPayload) {
        if (!jsPayload.isNullOrBlank()) {
            webViewInstance?.let { webView ->
                val escapedPayload = jsPayload.replace("'", "\\'")
                val script = """
                    (function() {
                        const candidates = document.querySelectorAll('a, button, input[type="submit"], input[type="button"], [role="button"], span, div, p');
                        const query = '$escapedPayload'.trim().toLowerCase();
                        let clickedElement = null;
                        
                        for (let element of candidates) {
                            const trimmedText = (element.textContent || element.value || "").trim().toLowerCase();
                            if (trimmedText === query || (query.length > 2 && trimmedText.includes(query))) {
                                clickedElement = element;
                                break;
                            }
                        }
                        
                        if (clickedElement) {
                            clickedElement.scrollIntoView({ behavior: 'smooth', block: 'center' });
                            clickedElement.style.outline = '5px solid #00FF66';
                            clickedElement.style.backgroundColor = 'rgba(0, 255, 102, 0.2)';
                            clickedElement.style.boxShadow = '0 0 20px #00FF66';
                            
                            // Visual click confirmation flashing
                            setTimeout(() => {
                                clickedElement.style.backgroundColor = 'rgba(0, 229, 255, 0.4)';
                                clickedElement.click();
                            }, 800);
                            return "SUCCESS: Core automation clicked target text content.";
                        }
                        return "ALERT: Click text element not matched in DOM hierarchy.";
                    })()
                """.trimIndent()

                // Execute script injection
                webView.evaluateJavascript(script) { response ->
                    val cleanResponse = response?.trim()?.removePrefix("\"")?.removeSuffix("\"") ?: "no response"
                    onConsoleLog("[WebAutomation] $cleanResponse")
                    onJsFinished()
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    // Set software layer type to prevent hardware acceleration renderer crashes in emulator
                    setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
                    
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            super.onPageStarted(view, url, favicon)
                            isLoading = true
                            onConsoleLog("[Web Sandbox] Fetching page: $url ...")
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            isLoading = false
                            onConsoleLog("[Web Sandbox] Load finished: ${view?.title ?: "Website"}")
                        }
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                            consoleMessage?.let {
                                onConsoleLog("[Page JS Log] Line ${it.lineNumber()}: ${it.message()}")
                            }
                            return true
                        }
                    }

                    loadUrl(url)
                    webViewInstance = this
                }
            },
            update = { /* handled via LaunchedEffect */ },
            modifier = Modifier.fillMaxSize()
        )

        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.4f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = Color(0xFF00FF66))
            }
        }
    }
}
