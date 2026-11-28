package com.rahatsharif.dalilapp

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.print.PrintAttributes
import android.print.PrintManager
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.rahatsharif.dalilapp.util.UpdateManager

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var webView: WebView
    private var printHostLayout: PrintHostLayout? = null
    private var printWebView: WebView? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activePrintToken: Int = 0
    private var printedToken: Int = -1
    private var pendingPrintOrientation: String = "portrait"
    private var pendingPrintJobTitle: String = "Dalil_Figure_Print"

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingBackupContent: String = "[]"

    private val fileChooserLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = filePathCallback
            filePathCallback = null
            if (callback == null) return@registerForActivityResult

            if (result.resultCode == RESULT_OK && result.data != null) {
                val data = result.data
                val uris = mutableListOf<Uri>()
                val clipData = data?.clipData
                if (clipData != null) {
                    for (i in 0 until clipData.itemCount) {
                        clipData.getItemAt(i)?.uri?.let { uris.add(it) }
                    }
                } else {
                    data?.data?.let { uris.add(it) }
                }
                callback.onReceiveValue(if (uris.isNotEmpty()) uris.toTypedArray() else null)
            } else {
                callback.onReceiveValue(null)
            }
        }

    private val createBackupLauncher: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) {
                try {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(pendingBackupContent.toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                    Toast.makeText(
                        this,
                        "ব্যাকআপ ফাইল সফলভাবে সংরক্ষিত হয়েছে!",
                        Toast.LENGTH_SHORT
                    ).show()
                } catch (e: Exception) {
                    Toast.makeText(
                        this,
                        "ব্যাকআপ সেভ করতে সমস্যা হয়েছে: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Dismiss Android 12+ system splash screen animation immediately with zero delay
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashScreenView ->
                splashScreenView.remove()
            }
        }

        configureSystemBars()

        val initialTopInset = getFallbackStatusBarHeight()

        rootContainer = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.WHITE)
            setPadding(0, initialTopInset, 0, 0)
        }

        webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#F2F2F7"))
            overScrollMode = View.OVER_SCROLL_NEVER
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
        }

        rootContainer.addView(webView)
        setContentView(rootContainer)

        applySafeWindowInsets(rootContainer)
        configureWebView(webView)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (::webView.isInitialized && webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })

        webView.loadUrl("file:///android_asset/www/index.html")
    }

    private fun configureSystemBars() {
        @Suppress("DEPRECATION")
        window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)

        // Explicitly manage system bar & cutout insets uniformly across Android 7–16+
        WindowCompat.setDecorFitsSystemWindows(window, false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    } else {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
            }
        }

        @Suppress("DEPRECATION")
        window.statusBarColor = Color.WHITE
        @Suppress("DEPRECATION")
        window.navigationBarColor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            Color.WHITE
        } else {
            Color.BLACK
        }

        WindowCompat.getInsetsController(window, window.decorView).apply {
            show(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
            isAppearanceLightStatusBars = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                isAppearanceLightNavigationBars = true
            }
        }
    }

    private fun applySafeWindowInsets(targetView: View) {
        ViewCompat.setOnApplyWindowInsetsListener(targetView) { view, windowInsets ->
            val visibleInsets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            val stableTopInsets = runCatching {
                windowInsets.getInsetsIgnoringVisibility(
                    WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()
                )
            }.getOrNull()

            var topInset = maxOf(visibleInsets.top, stableTopInsets?.top ?: 0)
            if (topInset <= 0 && !isInMultiWindowCompat()) {
                topInset = getFallbackStatusBarHeight()
            }

            view.setPadding(
                visibleInsets.left,
                topInset,
                visibleInsets.right,
                visibleInsets.bottom
            )
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(targetView)
    }

    private fun isInMultiWindowCompat(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInMultiWindowMode
    }

    private fun getFallbackStatusBarHeight(): Int {
        if (isInMultiWindowCompat()) return 0
        val resourceId = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resourceId > 0) {
            resources.getDimensionPixelSize(resourceId)
        } else {
            (24 * resources.displayMetrics.density).toInt()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(view: WebView) {
        val settings = view.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        @Suppress("DEPRECATION")
        settings.allowFileAccessFromFileURLs = true
        @Suppress("DEPRECATION")
        settings.allowUniversalAccessFromFileURLs = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            settings.offscreenPreRaster = true
        }
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            settings.forceDark = WebSettings.FORCE_DARK_OFF
        }

        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                wv: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url ?: return false
                val scheme = url.scheme?.lowercase() ?: ""
                if (scheme == "http" || scheme == "https") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, url))
                    } catch (_: Exception) {
                    }
                    return true
                }
                return false
            }
        }

        view.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                wv: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: FileChooserParams?
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback

                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "*/*"))
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }

                return try {
                    fileChooserLauncher.launch(Intent.createChooser(intent, "ব্যাকআপ ফাইল নির্বাচন করুন"))
                    true
                } catch (_: Exception) {
                    filePathCallback = null
                    false
                }
            }
        }

        view.setDownloadListener { url, _, _, _, _ ->
            if (!url.isNullOrBlank() && (url.startsWith("http://") || url.startsWith("https://"))) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: Exception) {
                }
            }
        }

        view.addJavascriptInterface(AndroidNativeBridge(), "AndroidNative")
    }

    /**
     * Lazily initializes a dedicated Chrome-identical A4 print WebView (`useWideViewPort = false`,
     * `loadWithOverviewMode = false`, `textZoom = 100`) so Android PDF / Print output matches
     * Desktop & Mobile Google Chrome pixel-for-pixel without disturbing the live UI WebView.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private fun ensurePrintWebView(): WebView {
        printWebView?.let { return it }

        val host = PrintHostLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(1, 1)
            alpha = 0f
            translationX = -20000f
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }

        val pWebView = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            settings.apply {
                javaScriptEnabled = true
                allowFileAccess = true
                allowContentAccess = true
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = true
                @Suppress("DEPRECATION")
                allowUniversalAccessFromFileURLs = true
                // Exact Desktop/Chrome print layout geometry (immune to mobile screen width & font zoom)
                useWideViewPort = false
                loadWithOverviewMode = false
                textZoom = 100
                builtInZoomControls = false
                displayZoomControls = false
                layoutAlgorithm = WebSettings.LayoutAlgorithm.NORMAL
                cacheMode = WebSettings.LOAD_DEFAULT
                if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                    WebSettingsCompat.setAlgorithmicDarkeningAllowed(this, false)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    @Suppress("DEPRECATION")
                    forceDark = WebSettings.FORCE_DARK_OFF
                }
            }
            addJavascriptInterface(PrintReadyBridge(), "AndroidPrintBridge")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    val tokenSnapshot = activePrintToken
                    // Safety fallback if document.fonts.ready callback hasn't fired within 350ms
                    mainHandler.postDelayed({
                        dispatchPrintJobForToken(tokenSnapshot)
                    }, 350)
                }
            }
        }

        host.addView(pWebView)
        // Add at index 0 behind the opaque main UI WebView
        rootContainer.addView(host, 0)

        printHostLayout = host
        printWebView = pWebView
        return pWebView
    }

    private fun dispatchPrintJobForToken(token: Int) {
        if (isFinishing || isDestroyed) return
        if (token != activePrintToken || printedToken == token) return
        printedToken = token

        val targetWebView = printWebView ?: webView
        launchSystemPrintSpooler(targetWebView, pendingPrintOrientation, pendingPrintJobTitle)
    }

    private fun launchSystemPrintSpooler(
        sourceWebView: WebView,
        orientation: String?,
        jobTitle: String?
    ) {
        try {
            val printManager = getSystemService(Context.PRINT_SERVICE) as? PrintManager
            if (printManager == null) {
                Toast.makeText(
                    this@MainActivity,
                    "প্রিন্ট সার্ভিস পাওয়া যায়নি",
                    Toast.LENGTH_SHORT
                ).show()
                return
            }

            val isLandscape = orientation.equals("landscape", ignoreCase = true)
            val mediaSize = if (isLandscape) {
                PrintAttributes.MediaSize.ISO_A4.asLandscape()
            } else {
                PrintAttributes.MediaSize.ISO_A4.asPortrait()
            }

            val printAttributes = PrintAttributes.Builder()
                .setMediaSize(mediaSize)
                .setResolution(PrintAttributes.Resolution("pdf", "pdf", 300, 300))
                .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                .build()

            val safeTitle = if (jobTitle.isNullOrBlank()) "Dalil_Figure_Print" else jobTitle
            val printAdapter = sourceWebView.createPrintDocumentAdapter(safeTitle)
            printManager.print(safeTitle, printAdapter, printAttributes)
        } catch (e: Exception) {
            Toast.makeText(
                this@MainActivity,
                "প্রিন্ট চালু করা যায়নি: ${e.message}",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    /**
     * Off-screen container that measures the dedicated print WebView at exact A4 CSS pixel width
     * (`794dp` portrait / `1123dp` landscape) regardless of mobile screen width.
     */
    private class PrintHostLayout(context: Context) : ViewGroup(context) {
        private var isLandscapeMode: Boolean = false

        fun setLandscape(landscape: Boolean) {
            if (isLandscapeMode != landscape) {
                isLandscapeMode = landscape
                requestLayout()
            }
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val density = resources.displayMetrics.density
            val pageW = ((if (isLandscapeMode) 1123 else 794) * density).toInt()
            val pageH = ((if (isLandscapeMode) 794 else 1123) * density).toInt()
            val childWSpec = MeasureSpec.makeMeasureSpec(pageW, MeasureSpec.EXACTLY)
            val childHSpec = MeasureSpec.makeMeasureSpec(pageH, MeasureSpec.EXACTLY)
            for (i in 0 until childCount) {
                getChildAt(i).measure(childWSpec, childHSpec)
            }
            setMeasuredDimension(1, 1)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                child.layout(0, 0, child.measuredWidth, child.measuredHeight)
            }
        }
    }

    inner class PrintReadyBridge {
        @JavascriptInterface
        fun onPrintDomReady() {
            mainHandler.post {
                dispatchPrintJobForToken(activePrintToken)
            }
        }
    }

    inner class AndroidNativeBridge {

        @JavascriptInterface
        fun getAppVersion(): String {
            return BuildConfig.VERSION_NAME
        }

        @JavascriptInterface
        fun printHtml(htmlContent: String?, orientation: String?, jobTitle: String?) {
            runOnUiThread {
                if (htmlContent.isNullOrBlank()) {
                    launchSystemPrintSpooler(webView, orientation, jobTitle)
                    return@runOnUiThread
                }

                val isLandscape = orientation.equals("landscape", ignoreCase = true)
                activePrintToken += 1
                val token = activePrintToken
                pendingPrintOrientation = if (isLandscape) "landscape" else "portrait"
                pendingPrintJobTitle = if (jobTitle.isNullOrBlank()) "Dalil_Figure_Print" else jobTitle

                val pWebView = ensurePrintWebView()
                printHostLayout?.setLandscape(isLandscape)
                pWebView.loadDataWithBaseURL(
                    "file:///android_asset/www/",
                    htmlContent,
                    "text/html",
                    "UTF-8",
                    null
                )

                // Ultimate safety timeout in case onPageFinished is delayed
                mainHandler.postDelayed({
                    dispatchPrintJobForToken(token)
                }, 800)
            }
        }

        @JavascriptInterface
        fun printPage(orientation: String?) {
            runOnUiThread {
                launchSystemPrintSpooler(webView, orientation, "Dalil_Figure_Print")
            }
        }

        @JavascriptInterface
        fun checkUpdate() {
            UpdateManager.checkForUpdate(this@MainActivity, BuildConfig.VERSION_NAME)
        }

        @JavascriptInterface
        fun saveJsonFile(filename: String?, content: String?) {
            runOnUiThread {
                pendingBackupContent = content ?: "[]"
                val targetName = if (filename.isNullOrBlank()) "Dalil_Backup.json" else filename
                createBackupLauncher.launch(targetName)
            }
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        printWebView?.destroy()
        printWebView = null
        printHostLayout = null
        super.onDestroy()
    }
}
