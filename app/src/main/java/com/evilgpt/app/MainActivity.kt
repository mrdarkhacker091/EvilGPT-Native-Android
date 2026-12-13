package com.evilgpt.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : ComponentActivity() {
    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private lateinit var welcome: View
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var isLightShell = false
    private var openedFromWelcome = false

    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = filePathCallback
        filePathCallback = null
        if (callback != null) {
            val data = result.data
            val results = if (result.resultCode == RESULT_OK && data != null)
                WebChromeClient.FileChooserParams.parseResult(result.resultCode, data) else null
            callback.onReceiveValue(results)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        applySystemTheme()

        root = FrameLayout(this)
        webView = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.INVISIBLE
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = true
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.mediaPlaybackRequiresUserGesture = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = false
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            settings.safeBrowsingEnabled = true
            settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    super.onPageFinished(view, url)
                    injectDarkNotificationStyles(view)
                    val path = Uri.parse(url).path.orEmpty().trimEnd('/')
                    if (path == "/auth") {
                        if (!openedFromWelcome) showWelcome() else showWelcome()
                    } else if (path == "/chat" || path.startsWith("/chat/")) {
                        showWebApp()
                        openedFromWelcome = false
                    } else if (url.startsWith(SITE_URL)) {
                        // Keep the live website as the source of truth for all other routes.
                        showWebApp()
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    val scheme = uri.scheme ?: return true
                    if (scheme == "https" && uri.host == SITE_HOST) return false
                    if (scheme == "http" || scheme == "https") { openExternal(uri); return true }
                    if (scheme == "mailto" || scheme == "tel") {
                        try { startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (_: ActivityNotFoundException) { }
                        return true
                    }
                    return true
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(v: WebView?, callback: ValueCallback<Array<Uri>>?, params: FileChooserParams?): Boolean {
                    filePathCallback?.onReceiveValue(null)
                    filePathCallback = callback
                    val intent = params?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
                    }
                    return try { filePicker.launch(intent); true } catch (_: ActivityNotFoundException) {
                        filePathCallback = null; Toast.makeText(this@MainActivity, "No file picker available", Toast.LENGTH_SHORT).show(); false
                    }
                }
            }
            setDownloadListener(DownloadListener { url, userAgent, _, mimeType, _ ->
                try {
                    val request = android.app.DownloadManager.Request(Uri.parse(url)).setMimeType(mimeType)
                        .addRequestHeader("User-Agent", userAgent)
                        .addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
                        .setTitle("EvilGPT download").setDescription("Downloading file")
                        .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, "EvilGPT-download")
                    (getSystemService(DOWNLOAD_SERVICE) as android.app.DownloadManager).enqueue(request)
                } catch (_: Exception) { Toast.makeText(this@MainActivity, "Unable to start download", Toast.LENGTH_SHORT).show() }
            })
        }
        root.addView(webView, FrameLayout.LayoutParams(-1, -1))
        welcome = buildWelcomeScreen()
        root.addView(welcome, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        // Probe /chat first: the website's existing auth guard sends logged-out users to /auth.
        // A valid saved WebView session remains on /chat and skips the welcome screen.
        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
            webView.postDelayed({ if (webView.url?.contains("/chat") == true) showWebApp() }, 350)
        } else {
            webView.loadUrl("$SITE_URL/chat")
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (welcome.visibility == View.VISIBLE) { finish() }
                else if (webView.canGoBack()) webView.goBack() else showWelcome()
            }
        })
    }

    private fun buildWelcomeScreen(): View {
        val bg = if (isLightShell) Color.rgb(246, 250, 248) else Color.rgb(5, 8, 8)
        val fg = if (isLightShell) Color.rgb(15, 28, 25) else Color.WHITE
        val muted = if (isLightShell) Color.rgb(85, 103, 97) else Color.rgb(164, 180, 174)
        val accent = Color.rgb(0, 224, 164)
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(26), dp(28), dp(26), dp(18)); setBackgroundColor(bg) }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val logo = ImageView(this).apply {
            setImageResource(com.evilgpt.app.R.mipmap.ic_launcher)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        content.addView(logo, LinearLayout.LayoutParams(dp(112), dp(112)).apply { bottomMargin = dp(18) })
        content.addView(label("EVIL GPT", 30, accent, true).apply { letterSpacing = .06f }, LinearLayout.LayoutParams(-2, -2))
        content.addView(label("Your AI. Your ideas.\nOne powerful workspace.", 27, fg, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, dp(12)) })
        content.addView(label("Explore ideas, write, code, research and create with Evil GPT.", 15, muted, false).apply { gravity = Gravity.CENTER; setLineSpacing(dp(4).toFloat(), 1f) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(30) })
        val signIn = Button(this).apply {
            text = "Log in or Sign up"; textSize = 16f; isAllCaps = false; setTextColor(Color.rgb(0, 25, 19)); typeface = Typeface.DEFAULT_BOLD
            background = rounded(accent, 100)
            setOnClickListener { openedFromWelcome = true; webView.visibility = View.VISIBLE; welcome.visibility = View.GONE; webView.loadUrl("$SITE_URL/auth") }
        }
        content.addView(signIn, LinearLayout.LayoutParams(-1, dp(56)).apply { bottomMargin = dp(14) })
        content.addView(label("Use your existing Evil GPT account", 13, muted, false).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(26) })
        content.addView(label("LEGAL", 11, accent, true).apply { letterSpacing = .18f; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val legal = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        listOf("Privacy Policy" to "$SITE_URL/privacy-policy", "Terms of Service" to "$SITE_URL/terms-of-service", "Cookie Policy" to "$SITE_URL/cookie-policy", "Contact" to "$SITE_URL/contact").forEach { (name, url) ->
            val item = label(name, 14, muted, false).apply { gravity = Gravity.CENTER; setPadding(dp(8), dp(7), dp(8), dp(7)); setOnClickListener { openExternal(Uri.parse(url)) } }
            legal.addView(item, LinearLayout.LayoutParams(-1, -2))
        }
        content.addView(legal)
        scroll.addView(content)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(label("EVIL GPT  •  AI WORKSPACE", 10, muted, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) })
        return page
    }

    private fun showWelcome() {
        runOnUiThread {
            root.findViewWithTag<View>("evil-native-menu")?.let { root.removeView(it) }
            webView.visibility = View.INVISIBLE
            welcome.visibility = View.VISIBLE
        }
    }

    private fun showWebApp() {
        runOnUiThread {
            welcome.visibility = View.GONE
            webView.visibility = View.VISIBLE
            installMenuButton()
        }
    }

    private fun installMenuButton() {
        if (root.findViewWithTag<View>("evil-native-menu") != null) return
        val menu = TextView(this).apply {
            tag = "evil-native-menu"; text = "☰"; textSize = 22f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); background = rounded(Color.rgb(35, 42, 40), 100)
            elevation = dp(8).toFloat(); setOnClickListener { showSettings() }
        }
        val params = FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END).apply { topMargin = dp(10); marginEnd = dp(14) }
        root.addView(menu, params)
    }

    private fun showSettings() {
        val entries = arrayOf("Appearance / Theme", "Account", "Upgrade / Billing", "Legal & Privacy", "Contact", "Guides & Comparisons")
        AlertDialog.Builder(this).setTitle("Evil GPT Settings").setItems(entries) { _, which ->
            when (which) {
                0 -> toggleTheme()
                1 -> webView.loadUrl("$SITE_URL/auth")
                2 -> webView.loadUrl("$SITE_URL/chat")
                3 -> showLinkList("Legal & Privacy", listOf(
                    "Privacy Policy" to "$SITE_URL/privacy-policy",
                    "Terms of Service" to "$SITE_URL/terms-of-service",
                    "Cookie Policy" to "$SITE_URL/cookie-policy"
                ))
                4 -> openExternal(Uri.parse("$SITE_URL/contact"))
                5 -> showLinkList("Guides & Comparisons", listOf(
                    "EvilGPT vs Venice AI" to "$SITE_URL/blog/evilgpt-vs-venice-ai-comparison",
                    "EvilGPT vs Character AI" to "$SITE_URL/blog/evilgpt-vs-character-ai-comparison",
                    "EvilGPT vs ChatGPT" to "$SITE_URL/blog/evilgpt-vs-chatgpt-comparison",
                    "EvilGPT vs FreedomGPT" to "$SITE_URL/blog/evilgpt-vs-freedomgpt-comparison",
                    "Open-source AI models" to "$SITE_URL/blog/best-open-source-uncensored-ai-models"
                ))
            }
        }.setNegativeButton("Close", null).show()
    }

    private fun showLinkList(title: String, links: List<Pair<String, String>>) {
        AlertDialog.Builder(this).setTitle(title).setItems(links.map { it.first }.toTypedArray()) { _, which -> openExternal(Uri.parse(links[which].second)) }
            .setNegativeButton("Back") { _, _ -> showSettings() }.show()
    }

    private fun toggleTheme() {
        isLightShell = !isLightShell
        getSharedPreferences("evilgpt", MODE_PRIVATE).edit().putBoolean("light_shell", isLightShell).apply()
        applySystemTheme()
        Toast.makeText(this, if (isLightShell) "Light app shell enabled" else "Dark app shell enabled", Toast.LENGTH_SHORT).show()
        // The website retains its own appearance controls; this toggle changes the native app shell.
        showSettings()
    }

    private fun applySystemTheme() {
        isLightShell = getSharedPreferences("evilgpt", MODE_PRIVATE).getBoolean("light_shell", false)
        val color = if (isLightShell) Color.rgb(246, 250, 248) else Color.BLACK
        window.statusBarColor = color; window.navigationBarColor = color
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightShell
            isAppearanceLightNavigationBars = isLightShell
        }
    }

    private fun label(text: String, size: Int, color: Int, bold: Boolean): TextView = TextView(this).apply {
        this.text = text; textSize = size.toFloat(); setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun injectDarkNotificationStyles(view: WebView) {
        val css = "[data-sonner-toast],.Toastify__toast,[data-radix-toast-root],[role=\"status\"].toast,[role=\"alert\"].toast{background:#101b18!important;color:#f7fffc!important;border:1px solid #174d3e!important;box-shadow:0 8px 28px rgba(0,0,0,.45)!important}[data-sonner-toast] *,.Toastify__toast *,[data-radix-toast-root] *{color:#f7fffc!important}"
        val escaped = css.replace("\\", "\\\\").replace("'", "\\'")
        view.evaluateJavascript("(function(){var id='evilgpt-android-dark-notifications';var old=document.getElementById(id);if(old)old.remove();var s=document.createElement('style');s.id=id;s.textContent='$escaped';(document.head||document.documentElement).appendChild(s);})();", null)
    }

    private fun openExternal(uri: Uri) {
        try { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        catch (_: ActivityNotFoundException) { Toast.makeText(this, "No app can open this link", Toast.LENGTH_SHORT).show() }
    }

    override fun onSaveInstanceState(outState: Bundle) { webView.saveState(outState); super.onSaveInstanceState(outState) }
    override fun onDestroy() { filePathCallback?.onReceiveValue(null); filePathCallback = null; webView.destroy(); super.onDestroy() }

    companion object {
        private const val SITE_URL = "https://www.evilgpt.cv"
        private const val SITE_HOST = "www.evilgpt.cv"
    }
}
