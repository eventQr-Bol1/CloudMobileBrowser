package com.cloudbrowser.mobile

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import java.io.ByteArrayInputStream

class MainActivity : AppCompatActivity() {

    private lateinit var webContainer: FrameLayout
    private lateinit var urlInput: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var btnTabs: TextView
    private lateinit var modeBadge: TextView

    private val tabs = mutableListOf<WebView>()
    private var currentTabIndex = 0
    private var adBlockEnabled = true
    private var desktopMode = false
    private var isCloudMode = false

    private val adHosts = listOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "adservice.google.com", "ads.yahoo.com", "adnxs.com",
        "taboola.com", "outbrain.com", "popads.net", "zedo.com", "moatads.com"
    )

    private val prefs by lazy { getSharedPreferences("cloud_browser_prefs", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webContainer = findViewById(R.id.webContainer)
        urlInput = findViewById(R.id.urlInput)
        progressBar = findViewById(R.id.progressBar)
        btnTabs = findViewById(R.id.btnTabs)
        modeBadge = findViewById(R.id.modeBadge)

        createNewTab("https://duckduckgo.com", false)
        setupControls()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val wv = currentWebView()
                if (wv.canGoBack()) {
                    wv.goBack()
                } else if (tabs.size > 1) {
                    closeCurrentTab()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun setupControls() {
        urlInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                loadFromInput(urlInput.text.toString().trim())
                hideKeyboard()
                true
            } else {
                false
            }
        }

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener {
            if (currentWebView().canGoBack()) currentWebView().goBack()
        }
        findViewById<ImageButton>(R.id.btnForward).setOnClickListener {
            if (currentWebView().canGoForward()) currentWebView().goForward()
        }
        findViewById<ImageButton>(R.id.btnReload).setOnClickListener {
            currentWebView().reload()
        }
        findViewById<ImageButton>(R.id.btnHomeCloud).setOnClickListener {
            showCloudDialog()
        }
        btnTabs.setOnClickListener {
            showTabsDialog()
        }
        findViewById<ImageButton>(R.id.btnMenu).setOnClickListener { view ->
            showMoreMenu(view)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createNewTab(initialUrl: String, cloud: Boolean) {
        val webView = WebView(this).apply {
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            isFocusable = true
            isFocusableInTouchMode = true
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                cacheMode = WebSettings.LOAD_DEFAULT
            }

            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
                try {
                    val request = DownloadManager.Request(Uri.parse(url)).apply {
                        setMimeType(mimetype)
                        addRequestHeader("User-Agent", userAgent)
                        setTitle(URLUtil.guessFileName(url, contentDisposition, mimetype))
                        setDescription("Descargando archivo...")
                        setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        setDestinationInExternalPublicDir(
                            Environment.DIRECTORY_DOWNLOADS,
                            URLUtil.guessFileName(url, contentDisposition, mimetype)
                        )
                    }
                    val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    dm.enqueue(request)
                    Toast.makeText(this@MainActivity, "Descarga iniciada", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "No se pudo descargar: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (view === currentWebView()) {
                        progressBar.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
                        progressBar.progress = newProgress
                    }
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    if (adBlockEnabled && !isCloudMode) {
                        val host = request?.url?.host ?: return null
                        if (adHosts.any { host.contains(it, ignoreCase = true) }) {
                            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        }
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    if (view === currentWebView() && !url.isNullOrEmpty()) {
                        urlInput.setText(url)
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (view === currentWebView() && !url.isNullOrEmpty()) {
                        urlInput.setText(url)
                    }
                }
            }
        }

        tabs.add(webView)
        switchToTab(tabs.lastIndex)
        isCloudMode = cloud
        updateModeBadge()
        webView.loadUrl(initialUrl)
    }

    private fun currentWebView(): WebView = tabs[currentTabIndex]

    private fun switchToTab(index: Int) {
        currentTabIndex = index.coerceIn(0, tabs.lastIndex)
        webContainer.removeAllViews()
        webContainer.addView(
            tabs[currentTabIndex],
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        urlInput.setText(tabs[currentTabIndex].url ?: "")
        btnTabs.text = "[${tabs.size}]"
    }

    private fun closeCurrentTab() {
        if (tabs.size <= 1) return
        val wv = tabs.removeAt(currentTabIndex)
        wv.destroy()
        switchToTab((currentTabIndex - 1).coerceAtLeast(0))
    }

    private fun loadFromInput(input: String) {
        if (input.isEmpty()) return
        val url = when {
            input.startsWith("http://") || input.startsWith("https://") -> input
            input.contains(".") && !input.contains(" ") -> "https://$input"
            else -> "https://duckduckgo.com/?q=${Uri.encode(input)}"
        }
        currentWebView().loadUrl(url)
    }

    private fun showCloudDialog() {
        val savedUrl = prefs.getString("cloud_url", "") ?: ""
        val input = EditText(this).apply {
            hint = "https://tu-servidor-kasm-o-novnc.com"
            setText(savedUrl)
            setPadding(48, 32, 48, 32)
        }
        AlertDialog.Builder(this)
            .setTitle("Conectar Navegador en la Nube")
            .setMessage("Ingresa la URL de tu servidor Kasm, Neko, noVNC o WebRTC:")
            .setView(input)
            .setPositiveButton("Conectar") { _, _ ->
                val url = input.text.toString().trim()
                if (url.isNotEmpty()) {
                    val finalUrl = if (url.startsWith("http")) url else "https://$url"
                    prefs.edit().putString("cloud_url", finalUrl).apply()
                    isCloudMode = true
                    updateModeBadge()
                    currentWebView().settings.userAgentString = null
                    currentWebView().loadUrl(finalUrl)
                }
            }
            .setNeutralButton("Modo Local") { _, _ ->
                isCloudMode = false
                updateModeBadge()
                currentWebView().loadUrl("https://duckduckgo.com")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showTabsDialog() {
        val titles = tabs.mapIndexed { idx, wv ->
            val t = wv.title?.take(28) ?: wv.url ?: "Pestaña ${idx + 1}"
            if (idx == currentTabIndex) "● $t" else t
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Pestañas (${tabs.size})")
            .setItems(titles) { _, which -> switchToTab(which) }
            .setPositiveButton("Nueva") { _, _ -> createNewTab("https://duckduckgo.com", false) }
            .setNegativeButton("Cerrar actual") { _, _ -> closeCurrentTab() }
            .show()
    }

    private fun showMoreMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menuInflater.inflate(R.menu.menu_more, menu)
            menu.findItem(R.id.action_toggle_adblock).title =
                "Bloqueador de anuncios: ${if (adBlockEnabled) "ON" else "OFF"}"
            menu.findItem(R.id.action_toggle_desktop).title =
                "Sitio de escritorio: ${if (desktopMode) "ON" else "OFF"}"
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    R.id.action_cloud_connect -> showCloudDialog()
                    R.id.action_local_mode -> {
                        isCloudMode = false
                        updateModeBadge()
                        currentWebView().loadUrl("https://duckduckgo.com")
                    }
                    R.id.action_new_tab -> createNewTab("https://duckduckgo.com", false)
                    R.id.action_toggle_adblock -> {
                        adBlockEnabled = !adBlockEnabled
                        Toast.makeText(
                            this@MainActivity,
                            "AdBlock ${if (adBlockEnabled) "activado" else "desactivado"}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    R.id.action_toggle_desktop -> {
                        desktopMode = !desktopMode
                        currentWebView().settings.userAgentString = if (desktopMode) {
                            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
                        } else null
                        currentWebView().reload()
                    }
                }
                true
            }
            show()
        }
    }

    private fun updateModeBadge() {
        if (isCloudMode) {
            modeBadge.text = "NUBE"
            modeBadge.setBackgroundColor(Color.parseColor("#188038"))
        } else {
            modeBadge.text = "LOCAL"
            modeBadge.setBackgroundColor(Color.parseColor("#1A73E8"))
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(urlInput.windowToken, 0)
        urlInput.clearFocus()
    }
}
