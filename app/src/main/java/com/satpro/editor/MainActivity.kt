package com.satpro.editor

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.io.File
import java.io.IOException

class MainActivity : AppCompatActivity() {

    companion object {
        private const val SITE_HOST = "ibra244him.pythonanywhere.com"
        private const val SITE_URL = "https://ibra244him.pythonanywhere.com/upload"
        private const val BRIDGE_NAME = "SatProNative"

        /*
         * Runs inside the site page. The site saves its export through a temporary
         * blob: link; WebView ignores that kind of download, so this script catches the
         * click, reads the file and hands its bytes to the app, which saves it to Downloads.
         */
        private val DOWNLOAD_SHIM = """
            (function () {
              if (window.__satproShimInstalled) return;
              window.__satproShimInstalled = true;

              function blobToBase64(blob) {
                return new Promise(function (resolve, reject) {
                  var reader = new FileReader();
                  reader.onload = function () {
                    var text = String(reader.result || '');
                    resolve(text.substring(text.indexOf(',') + 1));
                  };
                  reader.onerror = function () { reject(reader.error); };
                  reader.readAsDataURL(blob);
                });
              }

              function saveUrl(url, name) {
                return fetch(url)
                  .then(function (response) {
                    if (!response.ok) throw new Error('HTTP ' + response.status);
                    return response.blob();
                  })
                  .then(function (blob) {
                    return blobToBase64(blob).then(function (data) {
                      window.SatProNative.saveBase64(data, String(name || 'download.bin'),
                        blob.type || 'application/octet-stream');
                    });
                  })
                  .catch(function () {
                    if (window.SatProNative) window.SatProNative.reportDownloadFailed();
                  });
              }

              window.__satproSave = saveUrl;

              document.addEventListener('click', function (event) {
                var target = event.target;
                var link = target && target.closest ? target.closest('a[download]') : null;
                if (!link) return;
                var href = link.href || '';
                if (href.indexOf('blob:') !== 0 && href.indexOf('data:') !== 0) return;
                event.preventDefault();
                event.stopPropagation();
                saveUrl(href, link.getAttribute('download') || 'download.bin');
              }, true);
            })();
        """.trimIndent()
    }

    private lateinit var webView: WebView
    private lateinit var offlineView: View
    private lateinit var progressBar: ProgressBar

    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var pageLoadFailed = false

    @Volatile
    private var currentPageIsSite = false

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = pendingFileCallback
            pendingFileCallback = null
            callback?.onReceiveValue(
                WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            )
        }

    private val storagePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            toast(getString(if (granted) R.string.permission_granted else R.string.permission_needed))
        }

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (webView.canGoBack()) webView.goBack() else finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        offlineView = findViewById(R.id.offlineView)
        progressBar = findViewById(R.id.progress)

        onBackPressedDispatcher.addCallback(this, backCallback)
        findViewById<Button>(R.id.retryButton).setOnClickListener { loadSite() }

        configureWebView()

        val restored = savedInstanceState?.let { webView.restoreState(it) } != null
        if (!restored) loadSite()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        webView.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onDestroy() {
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
        super.onDestroy()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.allowFileAccess = false
        settings.setSupportMultipleWindows(false)
        settings.mediaPlaybackRequiresUserGesture = true
        // The site checks for the WebView marker and, when it finds it, asks the user to tap
        // a special link instead of saving the file. Dropping the marker keeps the normal
        // save path, which the download script above catches.
        settings.userAgentString = settings.userAgentString.orEmpty().replace("; wv", "")

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(webView, false)

        webView.addJavascriptInterface(NativeSaver(), BRIDGE_NAME)
        webView.webViewClient = SiteWebViewClient()
        webView.webChromeClient = SiteChromeClient()
        webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            handleDownload(url, userAgent, contentDisposition, mimeType)
        })
    }

    private fun loadSite() {
        if (!isOnline()) {
            showOfflineScreen()
            return
        }
        showWebScreen()
        webView.loadUrl(SITE_URL)
    }

    private fun showWebScreen() {
        offlineView.visibility = View.GONE
        webView.visibility = View.VISIBLE
    }

    private fun showOfflineScreen() {
        progressBar.visibility = View.GONE
        webView.visibility = View.GONE
        offlineView.visibility = View.VISIBLE
    }

    private fun isOnline(): Boolean {
        val manager = getSystemService(ConnectivityManager::class.java) ?: return false
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun isSiteUrl(uri: Uri?): Boolean =
        uri != null && uri.scheme == "https" && uri.host.equals(SITE_HOST, ignoreCase = true)

    private fun openExternally(uri: Uri) {
        val scheme = uri.scheme?.lowercase() ?: return
        if (scheme !in setOf("http", "https", "mailto", "tel")) return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            toast(getString(R.string.open_external_failed))
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    // ---- Downloads -------------------------------------------------------

    private fun handleDownload(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
        val fileName = sanitizeFileName(URLUtil.guessFileName(url, contentDisposition, mimeType))
        when {
            url.startsWith("data:", ignoreCase = true) -> saveDataUrl(url, fileName)
            url.startsWith("blob:", ignoreCase = true) -> webView.evaluateJavascript(
                "window.__satproSave && window.__satproSave(${JSONObject.quote(url)}, ${JSONObject.quote(fileName)});",
                null
            )
            else -> startManagerDownload(url, userAgent, fileName, mimeType)
        }
    }

    private fun startManagerDownload(url: String, userAgent: String?, fileName: String, mimeType: String?) {
        if (!hasStorageAccess()) {
            requestStorageAccess()
            return
        }
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(fileName)
            .setDescription(getString(R.string.app_name))
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
        if (!mimeType.isNullOrBlank()) request.setMimeType(mimeType)
        if (!userAgent.isNullOrBlank()) request.addRequestHeader("User-Agent", userAgent)
        CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }?.let {
            request.addRequestHeader("Cookie", it)
        }
        getSystemService(DownloadManager::class.java).enqueue(request)
        toast(getString(R.string.download_started, fileName))
    }

    private fun saveDataUrl(url: String, fileName: String) {
        try {
            val comma = url.indexOf(',')
            if (comma < 0) throw IOException("bad data url")
            val header = url.substring(5, comma)
            val mime = header.substringBefore(';').ifBlank { "application/octet-stream" }
            val payload = url.substring(comma + 1)
            val bytes = if (header.endsWith(";base64", ignoreCase = true)) {
                Base64.decode(payload, Base64.DEFAULT)
            } else {
                Uri.decode(payload).toByteArray(Charsets.UTF_8)
            }
            if (!hasStorageAccess()) {
                requestStorageAccess()
                return
            }
            val saved = saveToDownloads(bytes, fileName, mime)
            toast(getString(if (saved) R.string.download_saved else R.string.download_failed, fileName))
        } catch (e: Exception) {
            toast(getString(R.string.download_failed))
        }
    }

    private fun hasStorageAccess(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    // Safe to call from any thread.
    private fun requestStorageAccess() {
        runOnUiThread {
            toast(getString(R.string.permission_needed))
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    /** Saves bytes into the public Downloads folder. Returns true when the file was written. */
    private fun saveToDownloads(bytes: ByteArray, fileName: String, mimeType: String): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveWithMediaStore(bytes, fileName, mimeType)
        } else {
            saveLegacy(bytes, fileName, mimeType)
        }

    private fun saveWithMediaStore(bytes: ByteArray, fileName: String, mimeType: String): Boolean {
        val resolver = contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: throw IOException("cannot open output")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(bytes: ByteArray, fileName: String, mimeType: String): Boolean {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists() && !dir.mkdirs()) return false
        val plain = File(dir, fileName)
        val target = if (plain.exists()) File(dir, "${System.currentTimeMillis()}_$fileName") else plain
        target.writeBytes(bytes)
        getSystemService(DownloadManager::class.java).addCompletedDownload(
            target.name, target.name, true, mimeType, target.absolutePath, bytes.size.toLong(), true
        )
        return true
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimStart('.')
        return cleaned.ifBlank { "download_${System.currentTimeMillis()}.bin" }
    }

    // ---- WebView callbacks -----------------------------------------------

    private inner class SiteWebViewClient : WebViewClient() {

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            if (isSiteUrl(uri)) return false
            openExternally(uri)
            return true
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            pageLoadFailed = false
            currentPageIsSite = isSiteUrl(url?.let { Uri.parse(it) })
            progressBar.progress = 0
            progressBar.visibility = View.VISIBLE
        }

        override fun onPageFinished(view: WebView, url: String?) {
            progressBar.visibility = View.GONE
            if (!pageLoadFailed && currentPageIsSite) {
                showWebScreen()
                view.evaluateJavascript(DOWNLOAD_SHIM, null)
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) {
                pageLoadFailed = true
                showOfflineScreen()
            }
        }
    }

    private inner class SiteChromeClient : WebChromeClient() {

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            progressBar.progress = newProgress
        }

        override fun onShowFileChooser(
            view: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: WebChromeClient.FileChooserParams
        ): Boolean {
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = filePathCallback
            val pick = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            return try {
                fileChooserLauncher.launch(Intent.createChooser(pick, getString(R.string.choose_file)))
                true
            } catch (e: ActivityNotFoundException) {
                pendingFileCallback = null
                filePathCallback.onReceiveValue(null)
                toast(getString(R.string.no_file_app))
                false
            }
        }
    }

    /** Called by the download script inside the site page only. */
    inner class NativeSaver {

        @JavascriptInterface
        fun saveBase64(base64: String, fileName: String, mimeType: String) {
            if (!currentPageIsSite) return
            try {
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                val name = sanitizeFileName(fileName)
                if (!hasStorageAccess()) {
                    requestStorageAccess()
                    return
                }
                val saved = saveToDownloads(bytes, name, mimeType.ifBlank { "application/octet-stream" })
                runOnUiThread {
                    toast(getString(if (saved) R.string.download_saved else R.string.download_failed, name))
                }
            } catch (e: Exception) {
                reportDownloadFailed()
            }
        }

        @JavascriptInterface
        fun reportDownloadFailed() {
            runOnUiThread { toast(getString(R.string.download_failed)) }
        }
    }
}
