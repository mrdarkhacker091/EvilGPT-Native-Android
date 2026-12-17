package com.evilgpt.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.Environment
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
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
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
    private var updateRequired = false
    private val networkExecutor = Executors.newSingleThreadExecutor()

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
                    if (path == "/auth" || path.startsWith("/auth/")) {
                        // Keep the authentication page visible after the user taps Get Started.
                        // Only show the native welcome screen when the initial /chat auth guard
                        // redirects a logged-out user to /auth.
                        if (openedFromWelcome) showWebApp() else showWelcome()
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

        checkMandatoryUpdate { update ->
            if (update != null && currentVersionCode() < update.minimumVersionCode) {
                updateRequired = true
                showMandatoryUpdate(update)
            } else {
                launchMainExperience(savedInstanceState)
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (updateRequired) {
                    // The old app remains locked until the required version is installed.
                    return
                } else if (welcome.visibility == View.VISIBLE) { finish() }
                else if (webView.canGoBack()) webView.goBack() else showWelcome()
            }
        })
    }


    private data class UpdateInfo(
        val latestVersionName: String,
        val minimumVersionCode: Long,
        val apkUrl: String,
        val releaseNotes: String
    )

    @Suppress("DEPRECATION")
    private fun currentVersionCode(): Long {
        return try {
            val info = packageManager.getPackageInfo(packageName, 0)
            if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        } catch (_: Exception) { 1L }
    }

    private fun checkMandatoryUpdate(done: (UpdateInfo?) -> Unit) {
        networkExecutor.execute {
            var result: UpdateInfo? = null
            try {
                val connection = (URL("$SITE_URL/update/version.json").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 7000
                    readTimeout = 7000
                    requestMethod = "GET"
                    setRequestProperty("Cache-Control", "no-cache")
                }
                try {
                    if (connection.responseCode in 200..299) {
                        val body = connection.inputStream.bufferedReader().use { it.readText() }
                        val json = JSONObject(body)
                        result = UpdateInfo(
                            json.optString("latestVersionName", "Latest"),
                            json.optLong("minimumVersionCode", 1L),
                            json.optString("apkUrl", "$SITE_URL/evilgpt.apk"),
                            json.optString("releaseNotes", "A newer version of Evil GPT is ready.")
                        )
                    }
                } finally { connection.disconnect() }
            } catch (_: Exception) {
                // A temporary network/server problem must not lock users out of the app.
            }
            runOnUiThread { done(result) }
        }
    }

    private fun launchMainExperience(savedInstanceState: Bundle?) {
        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
            webView.postDelayed({ if (webView.url?.contains("/chat") == true) showWebApp() }, 350)
        } else {
            webView.loadUrl("$SITE_URL/chat")
        }
    }

    private fun showMandatoryUpdate(info: UpdateInfo) {
        val prefs = getSharedPreferences("evilgpt_update", MODE_PRIVATE)
        val hasSeen = prefs.getBoolean("has_seen_required_update", false)
        prefs.edit().putBoolean("has_seen_required_update", true).apply()

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(30), dp(28), dp(24))
            setBackgroundColor(Color.rgb(3, 8, 7))
        }
        val logo = ImageView(this).apply {
            setImageResource(com.evilgpt.app.R.mipmap.ic_launcher)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Evil GPT Christmas logo"
        }
        page.addView(logo, LinearLayout.LayoutParams(dp(148), dp(148)).apply { bottomMargin = dp(18) })
        page.addView(label("EVIL GPT", 28, Color.rgb(0, 224, 164), true).apply {
            gravity = Gravity.CENTER
            letterSpacing = .12f
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        page.addView(label("A newer version is ready.", 24, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        page.addView(label("This version is out of date. Update Evil GPT to continue using the app.", 15, Color.rgb(169, 188, 181), false).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1f)
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        page.addView(label("Version ${info.latestVersionName}", 13, Color.rgb(0, 224, 164), true).apply {
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        page.addView(label(info.releaseNotes, 13, Color.rgb(151, 168, 162), false).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(2).toFloat(), 1f)
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(24) })

        val updateButton = Button(this).apply {
            text = "Update Now"
            isAllCaps = false
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(0, 25, 19))
            background = rounded(Color.rgb(0, 224, 164), 100)
            setOnClickListener { downloadLatestApk(info.apkUrl) }
        }
        page.addView(updateButton, LinearLayout.LayoutParams(-1, dp(56)).apply { bottomMargin = dp(12) })
        val websiteButton = TextView(this).apply {
            text = "Open update page"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(0, 224, 164))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { openExternal(Uri.parse("$SITE_URL/update")) }
        }
        page.addView(websiteButton, LinearLayout.LayoutParams(-1, -2))
        page.addView(label("EVIL GPT  •  CREATED BY MR DARK HACKER", 10, Color.rgb(103, 126, 117), true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(28), 0, 0)
        }, LinearLayout.LayoutParams(-1, -2))

        root.removeAllViews()
        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        if (hasSeen) {
            val reminder = TextView(this).apply {
                text = "Dude.... Just upgrade"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setPadding(dp(18), dp(11), dp(18), dp(11))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(25, 38, 34))
                    setStroke(dp(1), Color.rgb(0, 224, 164))
                    cornerRadius = dp(24).toFloat()
                }
                elevation = dp(8).toFloat()
            }
            val params = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(28)
            }
            root.addView(reminder, params)
            reminder.postDelayed({ (reminder.parent as? ViewGroup)?.removeView(reminder) }, 5000)
        }
    }

    private fun downloadLatestApk(apkUrl: String) {
        try {
            val request = DownloadManager.Request(Uri.parse(apkUrl))
                .setTitle("EvilGPT update")
                .setDescription("Downloading the latest Evil GPT APK")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "evilgpt.apk")
            (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            Toast.makeText(this, "Download started. Open the completed download to install.", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            openExternal(Uri.parse("$SITE_URL/evilgpt.apk"))
        }
    }

    private fun buildWelcomeScreen(): View {
        val bg = if (isLightShell) Color.rgb(246, 250, 248) else Color.rgb(4, 7, 7)
        val fg = if (isLightShell) Color.rgb(15, 28, 25) else Color.WHITE
        val muted = if (isLightShell) Color.rgb(103, 119, 113) else Color.rgb(157, 173, 168)
        val accent = Color.rgb(0, 224, 164)
        val line = if (isLightShell) Color.rgb(205, 224, 216) else Color.rgb(28, 68, 57)

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(12))
            setBackgroundColor(bg)
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(18))
            minimumHeight = resources.displayMetrics.heightPixels - dp(88)
        }

        val logo = ImageView(this).apply {
            setImageResource(com.evilgpt.app.R.mipmap.ic_launcher)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Evil GPT logo"
            elevation = dp(5).toFloat()
        }
        content.addView(logo, LinearLayout.LayoutParams(dp(124), dp(124)).apply { bottomMargin = dp(10) })
        android.animation.ObjectAnimator.ofFloat(logo, View.ALPHA, 0.88f, 1f).apply {
            duration = 1500
            repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
            start()
        }

        content.addView(label("EVIL GPT", 28, accent, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = .10f
        }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(18) })

        content.addView(label("Your AI. Your ideas.\nOne powerful workspace.", 27, fg, true).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1f)
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        content.addView(label("Your creative and technical workspace — from first thought to finished project.", 15, muted, false).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1f)
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(22) })

        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        listOf("Write & Code", "Research", "Create").forEachIndexed { index, text ->
            val chip = TextView(this).apply {
                this.text = text
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(if (isLightShell) Color.rgb(0, 112, 82) else Color.rgb(133, 255, 218))
                setPadding(dp(10), dp(9), dp(10), dp(9))
                background = GradientDrawable().apply {
                    setColor(if (isLightShell) Color.rgb(231, 247, 240) else Color.rgb(10, 24, 21))
                    setStroke(dp(1), line)
                    cornerRadius = dp(24).toFloat()
                }
            }
            chips.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (index > 0) marginStart = dp(6)
                if (index < 2) marginEnd = dp(6)
            })
        }
        content.addView(chips, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(25) })

        val valueCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(if (isLightShell) Color.rgb(237, 247, 242) else Color.rgb(12, 20, 18))
                setStroke(dp(1), line)
                cornerRadius = dp(18).toFloat()
            }
        }
        valueCard.addView(label("One workspace. More ways to get things done.", 14, fg, true))
        valueCard.addView(label("Turn questions into ideas, ideas into projects, and projects into results.", 12, muted, false).apply {
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1f)
        })
        content.addView(valueCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(24) })

        val getStarted = Button(this).apply {
            text = "Get Started"
            textSize = 16f
            isAllCaps = false
            setTextColor(Color.rgb(0, 25, 19))
            typeface = Typeface.DEFAULT_BOLD
            background = rounded(accent, 100)
            setOnClickListener {
                openedFromWelcome = true
                welcome.visibility = View.GONE
                webView.visibility = View.VISIBLE
                webView.loadUrl("$SITE_URL/auth")
            }
        }
        content.addView(getStarted, LinearLayout.LayoutParams(-1, dp(56)).apply { bottomMargin = dp(12) })

        val login = label("Already have an account?  Log in", 14, fg, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(10), dp(10), dp(14))
            setOnClickListener {
                openedFromWelcome = true
                welcome.visibility = View.GONE
                webView.visibility = View.VISIBLE
                webView.loadUrl("$SITE_URL/auth")
            }
        }
        content.addView(login, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) })

        val legalRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        listOf(
            "Privacy" to "$SITE_URL/privacy-policy",
            "Terms" to "$SITE_URL/terms-of-service",
            "Cookies" to "$SITE_URL/cookie-policy",
            "Contact" to "$SITE_URL/contact"
        ).forEachIndexed { index, pair ->
            val link = label(pair.first, 11, muted, false).apply {
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(5), dp(4), dp(5))
                setOnClickListener { openExternal(Uri.parse(pair.second)) }
            }
            legalRow.addView(link, LinearLayout.LayoutParams(0, -2, 1f))
            if (index < 3) legalRow.addView(label("·", 12, muted, false).apply { gravity = Gravity.CENTER })
        }
        content.addView(legalRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        content.addView(label("EVIL GPT  •  AI WORKSPACE", 10, muted, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = .08f
        })
        content.addView(label("Created by Mr Dark Hacker  ·  Contact", 10, muted, false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
            setOnClickListener { openExternal(Uri.parse("https://wa.me/2349014764711")) }
        })

        scroll.addView(content, FrameLayout.LayoutParams(-1, -1))
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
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
            // Never place a native floating control over the website's own chat header.
            root.findViewWithTag<View>("evil-native-menu")?.let { root.removeView(it) }
            welcome.visibility = View.GONE
            webView.visibility = View.VISIBLE
        }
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
    override fun onDestroy() { networkExecutor.shutdownNow(); filePathCallback?.onReceiveValue(null); filePathCallback = null; webView.destroy(); super.onDestroy() }

    companion object {
        private const val SITE_URL = "https://www.evilgpt.cv"
        private const val SITE_HOST = "www.evilgpt.cv"
    }
}
