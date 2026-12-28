package io.github.bxiidn.andwindow.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.bxiidn.andwindow.R
import io.github.bxiidn.andwindow.download.Catalog

/** Microsoft's download page. Its links are made per visit, so the page itself has to be shown. */
@SuppressLint("SetJavaScriptEnabled") // the page builds its form with JavaScript, and nothing but microsoft.com loads here
@Composable
fun WebDownload(url: String, onDownload: (url: String, size: Long) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(Room.Wall).safeDrawingPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), tint = Room.Cream) }
            Text(stringResource(R.string.web_hint), Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium, color = Room.Cream)
        }
        AndroidView({ context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                // Phones are sent to an upgrade page without the ISO form; a desktop browser gets it.
                settings.userAgentString = DESKTOP_AGENT
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = !allowed(request.url)
                }
                setDownloadListener { link, _, _, _, length ->
                    if (allowed(Uri.parse(link))) onDownload(link, length)
                    else Toast.makeText(context, R.string.web_blocked, Toast.LENGTH_LONG).show()
                }
                loadUrl(url)
            }
        }, Modifier.fillMaxSize(), onRelease = { it.destroy() })
    }
}

private fun allowed(uri: Uri) = uri.scheme == "https" && Catalog.isMicrosoft(uri.host)

private const val DESKTOP_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"
