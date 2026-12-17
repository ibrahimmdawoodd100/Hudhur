package com.hudhur.shell

import android.Manifest
import android.annotation.SuppressLint
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.view.ViewGroup
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.security.SecureRandom

/**
 * Hosts one of the original Basma web pages, unchanged, as a real Android app.
 * Pages are served from the APK at https://appassets.androidplatform.net/ (a secure
 * origin, so localStorage, IndexedDB and WebCrypto work as on the website), and the
 * libraries the pages load from the internet (Firebase, Leaflet, the Cairo font) are
 * served from copies inside the APK, so the app also opens without internet.
 */
abstract class ShellActivity : FragmentActivity() {
    /** Path of the page inside assets/web, e.g. "employee/index.html". */
    abstract val page: String
    /** "employee", "manager" or "seller". */
    abstract val flavor: String

    private lateinit var web: WebView
    private val host = "appassets.androidplatform.net"
    private var geoCallback: (() -> Unit)? = null
    private var pickCallback: String? = null
    private var bioPrompt: BiometricPrompt? = null
    private var preview: Dialog? = null
    private val prefs by lazy { getSharedPreferences("basma_shell", MODE_PRIVATE) }

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        geoCallback?.invoke(); geoCallback = null
    }
    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val cb = pickCallback ?: return@registerForActivityResult
        pickCallback = null
        val text = uri?.let { runCatching { contentResolver.openInputStream(it)!!.use { s -> s.readBytes().decodeToString() } }.getOrNull() }
        js("window['$cb'] && window['$cb'](${JSONObject.quote(text ?: "")})")
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#0a0c14")
        window.navigationBarColor = Color.parseColor("#0a0c14")
        web = newWebView(main = true)
        setContentView(web)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else moveTaskToBack(true)
            }
        })
        if (savedInstanceState == null) web.loadUrl("https://$host/web/$page") else web.restoreState(savedInstanceState)
        if (flavor != "employee") BackupWorker.schedule(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    private val loader by lazy {
        WebViewAssetLoader.Builder().setDomain(host)
            .addPathHandler("/", WebViewAssetLoader.AssetsPathHandler(this)).build()
    }

    /** Requests the pages make to the internet for libraries are answered from the APK. */
    private fun vendor(url: Uri): WebResourceResponse? {
        val h = url.host ?: return null
        val p = url.path ?: return null
        val file = when {
            h == "www.gstatic.com" && p.startsWith("/firebasejs/9.22.0/") -> "vendor/firebase/" + p.substringAfterLast('/')
            h == "unpkg.com" && p.startsWith("/leaflet@1.9.4/dist/") -> "vendor/leaflet/" + p.removePrefix("/leaflet@1.9.4/dist/")
            h == "fonts.googleapis.com" && p.startsWith("/css") && (url.getQueryParameter("family") ?: "").startsWith("Cairo") -> "vendor/cairo/cairo.css"
            else -> return null
        }
        val mime = when {
            file.endsWith(".js") -> "application/javascript"
            file.endsWith(".css") -> "text/css"
            file.endsWith(".png") -> "image/png"
            else -> "application/octet-stream"
        }
        return runCatching {
            WebResourceResponse(mime, "utf-8", assets.open(file)).apply {
                responseHeaders = mapOf("Access-Control-Allow-Origin" to "*")
            }
        }.getOrNull()
    }

    private fun assetText(name: String) = assets.open(name).use { it.readBytes().decodeToString() }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun newWebView(main: Boolean): WebView {
        val w = WebView(this)
        w.setBackgroundColor(Color.parseColor("#0a0c14"))
        w.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        with(w.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            setGeolocationEnabled(true)
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            allowFileAccess = false
            allowContentAccess = false
            textZoom = 100
            setSupportMultipleWindows(false)
        }
        w.addJavascriptInterface(Bridge(w), "BasmaNative")
        val start = assetText("shell/start.js")
        val docStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (docStart) WebViewCompat.addDocumentStartJavaScript(w, start, setOf("https://$host"))
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(request.url) ?: vendor(request.url)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if (u.host == host) return false
                openExternal(u.toString()); return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                if (!docStart) view.evaluateJavascript(start, null)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                view.evaluateJavascript(start, null)
                if (main && flavor != "employee") view.evaluateJavascript(assetText("shell/backup.js"), null)
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                val granted = ContextCompat.checkSelfPermission(this@ShellActivity, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                if (granted) callback.invoke(origin, true, false)
                else {
                    geoCallback = {
                        val ok = ContextCompat.checkSelfPermission(this@ShellActivity, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        callback.invoke(origin, ok, false)
                    }
                    askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }
            }

            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        }
        return w
    }

    private fun js(code: String) = runOnUiThread { web.evaluateJavascript(code, null) }

    private fun openExternal(url: String) = runOnUiThread {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "لا يوجد تطبيق لفتح الرابط", Toast.LENGTH_SHORT).show()
        }
    }

    /** Shows a report the page built with window.open + document.write, with printing. */
    private fun showHtml(html: String) = runOnUiThread {
        preview?.dismiss()
        val w = newWebView(main = false)
        val d = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        d.setContentView(w)
        d.setOnDismissListener { w.destroy(); if (preview === d) preview = null }
        preview = d
        w.loadDataWithBaseURL("https://$host/web/report.html", html, "text/html", "utf-8", null)
        d.show()
    }

    private fun print(view: WebView) = runOnUiThread {
        val pm = getSystemService(PRINT_SERVICE) as PrintManager
        val title = (view.title ?: "basma").ifBlank { "basma" }
        pm.print(title, view.createPrintDocumentAdapter(title), PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
    }

    // ---------------- fingerprint ----------------
    private fun bioCredIds(): MutableSet<String> = prefs.getStringSet("bio_creds", emptySet())!!.toMutableSet()

    private fun authenticators() = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    private fun bioAvailable() = BiometricManager.from(this).canAuthenticate(authenticators()) == BiometricManager.BIOMETRIC_SUCCESS

    private fun bio(view: WebView, id: Int, title: String, onOk: () -> String?) = runOnUiThread {
        fun done(ok: Boolean, payload: String) =
            view.evaluateJavascript("window.__basmaBio && window.__basmaBio($id, $ok, ${JSONObject.quote(payload)})", null)
        if (!bioAvailable()) { done(false, "NotSupportedError"); return@runOnUiThread }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                bioPrompt = null
                val r = onOk()
                if (r == null) done(false, "InvalidStateError") else done(true, r)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                bioPrompt = null
                done(false, "NotAllowedError")
            }
        })
        bioPrompt = prompt
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle(title).setSubtitle("ضع إصبعك على حسّاس البصمة")
                .setAllowedAuthenticators(authenticators()).build()
        )
    }

    inner class Bridge(private val view: WebView) {
        @JavascriptInterface fun flavor() = flavor
        @JavascriptInterface fun openExternal(url: String) = this@ShellActivity.openExternal(url)
        @JavascriptInterface fun showHtml(html: String) = this@ShellActivity.showHtml(html)
        @JavascriptInterface fun print() = this@ShellActivity.print(view)
        @JavascriptInterface fun bioAvailable() = this@ShellActivity.bioAvailable()
        @JavascriptInterface fun bioCancel() = runOnUiThread { bioPrompt?.cancelAuthentication() }

        @JavascriptInterface
        fun bioCreate(id: Int, @Suppress("UNUSED_PARAMETER") arg: String) = bio(view, id, "تسجيل البصمة") {
            val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val b64 = android.util.Base64.encodeToString(raw, android.util.Base64.NO_WRAP)
            prefs.edit().putStringSet("bio_creds", bioCredIds().apply { add(b64) }).apply()
            b64
        }

        @JavascriptInterface
        fun bioGet(id: Int, allowed: String) {
            val ids = runCatching { JSONArray(allowed).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
            val mine = bioCredIds()
            val match = if (ids.isEmpty()) mine.firstOrNull() else ids.firstOrNull { it in mine }
            if (match == null) {
                runOnUiThread { view.evaluateJavascript("window.__basmaBio && window.__basmaBio($id, false, 'InvalidStateError')", null) }
                return
            }
            bio(view, id, "تأكيد البصمة") { match }
        }

        // ---------------- backups ----------------
        @JavascriptInterface fun saveBackup(cid: String, name: String, text: String): String =
            Backups.save(this@ShellActivity, cid, name, text) ?: ""
        @JavascriptInterface fun lastBackup(cid: String): Double = Backups.last(this@ShellActivity, cid).toDouble()
        @JavascriptInterface fun setJobs(json: String) = Backups.setJobs(this@ShellActivity, json)
        @JavascriptInterface fun shareLatest(cid: String) = runOnUiThread { Backups.share(this@ShellActivity, cid) }
        @JavascriptInterface fun pickBackup(cb: String) = runOnUiThread {
            pickCallback = cb
            pickFile.launch(arrayOf("*/*"))
        }
    }
}
