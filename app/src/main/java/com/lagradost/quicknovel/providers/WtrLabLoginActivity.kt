package com.lagradost.quicknovel.providers

import android.annotation.SuppressLint
import android.content.Intent
import android.content.ClipboardManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.text.InputType
import android.util.TypedValue
import androidx.core.content.ContextCompat
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.lagradost.quicknovel.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

/**
 * First-party WTR-LAB login surface. The site performs its own authentication;
 * only its own cookies are bridged into QuickNovel's encrypted HTTP cookie jar.
 */
class WtrLabLoginActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private lateinit var accountStatus: TextView
    private lateinit var pageProgress: ProgressBar
    private lateinit var signOutButton: Button
    private lateinit var addressBar: android.widget.EditText
    private var sessionCheck: Job? = null
    private val sessionSyncHandler = Handler(Looper.getMainLooper())
    private var pendingSessionSync: Runnable? = null
    private val activityScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private fun isWtrLabHost(host: String?): Boolean =
        host == "wtr-lab.com" || host?.endsWith(".wtr-lab.com") == true

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun themedColor(attribute: Int, fallback: Int): Int {
        val value = TypedValue()
        if (!theme.resolveAttribute(attribute, value, true)) return fallback
        return if (value.resourceId != 0) {
            ContextCompat.getColorStateList(this, value.resourceId)?.defaultColor ?: value.data
        } else value.data
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(themedColor(android.R.attr.colorBackground, Color.WHITE))
        }
        val heading = TextView(this).apply {
            text = "WTR-LAB account"
            textSize = 20f
            setTextColor(themedColor(android.R.attr.textColorPrimary, Color.BLACK))
            setPadding(dp(16), dp(14), dp(16), dp(4))
        }
        accountStatus = TextView(this).apply {
            text = "Checking WTR-LAB session…"
            textSize = 14f
            setTextColor(themedColor(android.R.attr.textColorSecondary, Color.DKGRAY))
            setPadding(dp(16), dp(4), dp(16), dp(10))
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), 0, dp(8), dp(8))
        }
        val reload = Button(this).apply {
            text = "Reload"
            setOnClickListener { webView.reload() }
        }
        val verify = Button(this).apply {
            text = "Check account"
            setOnClickListener { syncAndVerifySession() }
        }
        signOutButton = Button(this).apply {
            text = "Sign out"
            visibility = View.GONE
            isEnabled = false
            setOnClickListener { confirmSignOut() }
        }
        actions.addView(reload, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(verify, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(signOutButton, LinearLayout.LayoutParams(0, -2, 1f))

        // Address bar keeps all navigation in this WebView. Users can paste the
        // complete one-time email link here instead of letting Android open Chrome.
        val addressActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), 0, dp(8), dp(8))
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        addressBar = android.widget.EditText(this).apply {
            hint = "https://wtr-lab.com/…"
            textSize = 13f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText("https://wtr-lab.com/en")
            setSelectAllOnFocus(true)
            setTextColor(themedColor(android.R.attr.textColorPrimary, Color.BLACK))
            setHintTextColor(themedColor(android.R.attr.textColorSecondary, Color.DKGRAY))
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val pasteAddress = Button(this).apply {
            text = "Paste"
            setOnClickListener {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                val pasted = clipboard.primaryClip
                    ?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)
                    ?.coerceToText(this@WtrLabLoginActivity)
                    ?.toString()
                    .orEmpty()
                if (pasted.isBlank()) {
                    Toast.makeText(this@WtrLabLoginActivity, "Clipboard is empty.", Toast.LENGTH_SHORT).show()
                } else {
                    addressBar.setText(pasted.trim())
                    addressBar.setSelection(addressBar.text.length)
                }
            }
        }
        val goAddress = Button(this).apply {
            text = "Go"
            setOnClickListener { loadAddressBarUrl() }
        }
        addressActions.addView(addressBar, LinearLayout.LayoutParams(0, dp(48), 1f))
        addressActions.addView(pasteAddress, LinearLayout.LayoutParams(-2, dp(48)))
        addressActions.addView(goAddress, LinearLayout.LayoutParams(-2, dp(48)))

        pageProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    pageProgress.progress = newProgress
                    pageProgress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    pendingSessionSync?.let(sessionSyncHandler::removeCallbacks)
                    pendingSessionSync = null
                    accountStatus.text = "WTR-LAB page loading · session not yet verified"
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    val pageUri = url?.let { runCatching { Uri.parse(it) }.getOrNull() }
                    if (isWtrLabHost(pageUri?.host)) {
                        // Never leave a one-time authentication token visible in the URL field.
                        val isMagicVerification = pageUri?.path.orEmpty()
                            .startsWith("/api/auth/magic-link/verify")
                        addressBar.setText(
                            if (isMagicVerification) "https://wtr-lab.com/en" else url
                        )
                    }
                    if (isWtrLabHost(pageUri?.host)) {
                        // WTR-LAB's email verification page finishes its three-second
                        // countdown in page JavaScript. Read cookies after that completes.
                        accountStatus.text = "Waiting for WTR-LAB email verification to finish…"
                        pendingSessionSync = Runnable {
                            pendingSessionSync = null
                            if (!isFinishing && !isDestroyed) syncAndVerifySession()
                        }.also { sessionSyncHandler.postDelayed(it, 4_000L) }
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    if (uri.scheme != "https") return true
                    if (isWtrLabHost(uri.host)) return false

                    val host = uri.host.orEmpty().lowercase()
                    val isOAuth = host == "accounts.google.com" ||
                        host == "github.com" || host.endsWith(".github.com") ||
                        host == "discord.com" || host.endsWith(".discord.com")
                    if (isOAuth) {
                        accountStatus.text = "This sign-in provider requires an external browser and cannot share its session with this embedded login. Use WTR-LAB email sign-in here."
                        Toast.makeText(this@WtrLabLoginActivity,
                            "Use WTR-LAB email sign-in inside QuickNovel. External OAuth sessions cannot be transferred safely.",
                            Toast.LENGTH_LONG).show()
                        return true
                    }
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    return true
                }
            }
        }

        root.addView(heading)
        root.addView(accountStatus)
        root.addView(actions)
        root.addView(addressActions)
        root.addView(pageProgress, LinearLayout.LayoutParams(-1, dp(4)))
        root.addView(webView, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        title = getString(R.string.app_name) + " · WTR-LAB"
        val incomingLink = intent?.data
        val safeIncomingLink = incomingLink?.takeIf {
            it.scheme == "https" && isWtrLabHost(it.host) &&
                it.path.orEmpty().startsWith("/api/auth/magic-link/verify")
        }
        webView.loadUrl(safeIncomingLink?.toString() ?: "https://wtr-lab.com/en")
        // onPageFinished schedules a post-countdown session check; avoid a duplicate early request.
    }

    private fun loadAddressBarUrl() {
        val rawUrl = addressBar.text.toString().trim()
        val uri = runCatching { Uri.parse(rawUrl) }.getOrNull()
        val allowed = uri != null && uri.scheme == "https" && isWtrLabHost(uri.host) &&
            (uri.port == -1 || uri.port == 443)
        val isVerificationLink = uri?.path.orEmpty().startsWith("/api/auth/magic-link/verify")
        if (!allowed || (isVerificationLink && uri?.getQueryParameter("token").isNullOrBlank())) {
            Toast.makeText(
                this,
                "Enter an HTTPS WTR-LAB address. Verification links must include their token.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        accountStatus.text = if (isVerificationLink) {
            "Opening WTR-LAB email verification inside QuickNovel…"
        } else {
            "Loading WTR-LAB page…"
        }
        webView.loadUrl(uri.toString())
    }

    private fun syncAndVerifySession() {
        val url = webView.url ?: return
        val pageUri = runCatching { Uri.parse(url) }.getOrNull() ?: return
        if (!isWtrLabHost(pageUri.host)) return
        CookieManager.getInstance().flush()
        val cookies = CookieManager.getInstance().getCookie("https://wtr-lab.com")
        WtrLabProvider.importWebViewCookies(applicationContext, cookies)
        refreshAccountStatus()
    }

    private fun refreshAccountStatus() {
        sessionCheck?.cancel()
        accountStatus.text = "Checking WTR-LAB account with the server…"
        sessionCheck = activityScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { WtrLabProvider.refreshSessionStatus(applicationContext) }
            }
            val label = result.getOrElse {
                "Could not verify QuickNovel session: ${it.message ?: "network error"}"
            }
            accountStatus.text = label
            val signedIn = label.startsWith("Signed in")
            signOutButton.isEnabled = signedIn
            signOutButton.visibility = if (signedIn) View.VISIBLE else View.GONE
        }
    }

    private fun clearOnlyWtrLabWebViewCookies() {
        val manager = CookieManager.getInstance()
        val current = manager.getCookie("https://wtr-lab.com").orEmpty()
        current.split(';').forEach { part ->
            val separator = part.indexOf('=')
            if (separator <= 0) return@forEach
            val name = part.substring(0, separator).trim()
            if (name.isBlank()) return@forEach
            // Clear both host-only and domain-scoped variants without touching other sites.
            manager.setCookie("https://wtr-lab.com", "$name=; Max-Age=0; Path=/; Secure")
            manager.setCookie("https://wtr-lab.com", "$name=; Max-Age=0; Domain=wtr-lab.com; Path=/; Secure")
        }
        manager.flush()
    }

    private fun confirmSignOut() {
        AlertDialog.Builder(this)
            .setTitle("Sign out of WTR-LAB?")
            .setMessage("This clears the WTR-LAB session stored by QuickNovel and this embedded browser.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Sign out") { _, _ ->
                WtrLabProvider.signOut(applicationContext)
                clearOnlyWtrLabWebViewCookies()
                accountStatus.text = "Not signed in"
                signOutButton.isEnabled = false
                signOutButton.visibility = View.GONE
                webView.clearHistory()
                webView.loadUrl("https://wtr-lab.com/en")
            }
            .show()
    }

    override fun onDestroy() {
        pendingSessionSync?.let(sessionSyncHandler::removeCallbacks)
        pendingSessionSync = null
        sessionCheck?.cancel()
        activityScope.cancel()
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.destroy()
        }
        super.onDestroy()
    }
}
