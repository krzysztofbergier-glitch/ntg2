package pl.naprawmytg.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.webkit.*
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.bottomnavigation.BottomNavigationView
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var splashOverlay: LinearLayout
    private lateinit var offlineView: LinearLayout
    private lateinit var bottomNav: BottomNavigationView

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var cameraImageUri: Uri? = null
    private var pendingGeoOrigin: String? = null
    private var pendingGeoCallback: GeolocationPermissions.Callback? = null
    private var splashDismissed = false

    private val startUrl = "https://naprawmytg.pl/"

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        pendingGeoCallback?.invoke(pendingGeoOrigin, granted, false)
        pendingGeoOrigin = null
        pendingGeoCallback = null
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback ?: return@registerForActivityResult
        filePathCallback = null

        if (result.resultCode != RESULT_OK) {
            callback.onReceiveValue(null)
            return@registerForActivityResult
        }

        val data = result.data
        val uris = mutableListOf<Uri>()

        if (data?.clipData != null) {
            val count = data.clipData!!.itemCount
            for (i in 0 until count) {
                uris.add(data.clipData!!.getItemAt(i).uri)
            }
        } else if (data?.data != null) {
            uris.add(data.data!!)
        } else if (cameraImageUri != null) {
            uris.add(cameraImageUri!!)
        }

        callback.onReceiveValue(if (uris.isNotEmpty()) uris.toTypedArray() else null)
    }

    private fun hideSplashOnce() {
        if (splashDismissed) return
        splashDismissed = true
        Handler(Looper.getMainLooper()).postDelayed({
            splashOverlay.animate()
                .alpha(0f)
                .setDuration(240)
                .withEndAction { splashOverlay.visibility = View.GONE }
                .start()
        }, 350)
    }

    private fun applyMobileAppUi() {
        val js = """(function() {
    if (document.getElementById('ntg-android-mobile-style')) return;
    var style = document.createElement('style');
    style.id = 'ntg-android-mobile-style';
    style.textContent = `
        .ntg-top-navbar, .ntg-steps-grid, .ntg-civic-footer, .ntg-commune-stats-section {
            display: none !important;
        }
        .ntg-hero-section {
            padding: 16px 14px 12px !important;
        }
        .ntg-hero-title {
            font-size: 1.25rem !important;
            line-height: 1.25 !important;
            margin-bottom: 6px !important;
        }
        .ntg-hero-lead {
            font-size: 0.84rem !important;
            line-height: 1.45 !important;
        }
        .ntg-emergency-banner {
            padding: 8px 10px !important;
            font-size: 0.76rem !important;
            margin-top: 8px !important;
        }
        .ntg-stats-bar {
            padding: 0 14px 12px !important;
        }
        .ntg-stats-inner {
            grid-template-columns: repeat(2, 1fr) !important;
            gap: 8px !important;
        }
        .ntg-stat-item {
            padding: 10px 12px !important;
        }
        .ntg-stat-num {
            font-size: 1.2rem !important;
        }
        .ntg-filters-bar {
            padding: 0 14px 12px !important;
        }
        .ntg-main-grid {
            padding: 0 14px 28px !important;
            gap: 14px !important;
        }
        #ntg-map {
            min-height: 320px !important;
            height: 320px !important;
        }
        .ntg-sidebar {
            max-height: none !important;
            padding: 14px !important;
        }
        .ntg-btn, .ntg-select, .ntg-input, .ntg-textarea {
            min-height: 44px;
        }
    `;
    document.head.appendChild(style);
})();""".trimIndent()
        webView.evaluateJavascript(js, null)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        swipeRefresh = findViewById(R.id.swipeRefresh)
        progressBar = findViewById(R.id.progressBar)
        splashOverlay = findViewById(R.id.splashOverlay)
        offlineView = findViewById(R.id.offlineView)
        bottomNav = findViewById(R.id.bottomNav)

        findViewById<TextView>(R.id.btnEmergency112).setOnClickListener {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")))
        }

        findViewById<Button>(R.id.retryButton).setOnClickListener {
            offlineView.visibility = View.GONE
            splashOverlay.alpha = 1f
            splashOverlay.visibility = View.VISIBLE
            splashDismissed = false
            webView.reload()
        }

        swipeRefresh.setColorSchemeColors(0xFF111111.toInt(), 0xFFFFD100.toInt())
        swipeRefresh.setOnRefreshListener {
            webView.reload()
        }
        swipeRefresh.setOnChildScrollUpCallback { _, _ ->
            webView.scrollY > 0
        }

        bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_map -> {
                    webView.evaluateJavascript(
                        "var m = document.getElementById('ntg-map'); if(m) m.scrollIntoView({behavior:'smooth', block:'center'});",
                        null
                    )
                    true
                }
                R.id.nav_add -> {
                    webView.evaluateJavascript(
                        "var b = document.getElementById('ntg-open-form-btn-2') || document.getElementById('ntg-nav-report-btn'); if(b) b.click(); var sb = document.getElementById('ntg-sidebar'); if(sb) sb.scrollIntoView({behavior:'smooth', block:'start'});",
                        null
                    )
                    true
                }
                R.id.nav_list -> {
                    webView.evaluateJavascript(
                        "var c = document.getElementById('ntg-close-form'); if(c && c.offsetParent !== null) c.click(); var sb = document.getElementById('ntg-sidebar'); if(sb) sb.scrollIntoView({behavior:'smooth', block:'start'});",
                        null
                    )
                    true
                }
                else -> false
            }
        }

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.setGeolocationEnabled(true)
        settings.allowFileAccess = true
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.builtInZoomControls = false
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.userAgentString = settings.userAgentString + " NaprawmyTGAndroid/2.0"

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme ?: return false

                if (scheme == "tel" || scheme == "mailto") {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    return true
                }

                val host = uri.host ?: ""
                if (host.endsWith("naprawmytg.pl")) {
                    return false
                }

                startActivity(Intent(Intent.ACTION_VIEW, uri))
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                offlineView.visibility = View.GONE
                progressBar.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                progressBar.visibility = View.GONE
                swipeRefresh.isRefreshing = false
                applyMobileAppUi()
                hideSplashOnce()
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    progressBar.visibility = View.GONE
                    swipeRefresh.isRefreshing = false
                    splashOverlay.visibility = View.GONE
                    offlineView.visibility = View.VISIBLE
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar.progress = newProgress
                if (newProgress >= 75) {
                    applyMobileAppUi()
                    hideSplashOnce()
                }
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                val fineOk = ContextCompat.checkSelfPermission(
                    this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val coarseOk = ContextCompat.checkSelfPermission(
                    this@MainActivity, Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED

                if (fineOk || coarseOk) {
                    callback?.invoke(origin, true, false)
                } else {
                    pendingGeoOrigin = origin
                    pendingGeoCallback = callback
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback

                val galleryIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }

                val cameraIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                cameraImageUri = try {
                    val tempFile = File.createTempFile("ntg_photo_", ".jpg", cacheDir)
                    FileProvider.getUriForFile(
                        this@MainActivity,
                        "${packageName}.fileprovider",
                        tempFile
                    )
                } catch (e: Exception) {
                    null
                }
                if (cameraImageUri != null) {
                    cameraIntent.putExtra(MediaStore.EXTRA_OUTPUT, cameraImageUri)
                }

                val chooser = Intent(Intent.ACTION_CHOOSER).apply {
                    putExtra(Intent.EXTRA_INTENT, galleryIntent)
                    putExtra(Intent.EXTRA_TITLE, "Wybierz zdjęcia lub zrób zdjęcie aparatem")
                    if (cameraImageUri != null) {
                        putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(cameraIntent))
                    }
                }

                try {
                    fileChooserLauncher.launch(chooser)
                } catch (e: Exception) {
                    this@MainActivity.filePathCallback = null
                    return false
                }
                return true
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })

        webView.loadUrl(startUrl)
    }
}
