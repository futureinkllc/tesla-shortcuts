package com.futureink.teslashortcuts.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import com.futureink.teslashortcuts.app
import java.util.UUID

/**
 * Tesla sign-in inside a WebView. When Tesla redirects to our callback URL we grab the
 * authorization code instead of loading the page, and hand it back to the caller.
 */
class LoginActivity : ComponentActivity() {
    private val state = UUID.randomUUID().toString()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val redirect = app.settings.redirectUri.trimEnd('/')
        CookieManager.getInstance().removeAllCookies(null)
        val web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                handle(request.url)

            private fun handle(url: Uri): Boolean {
                if (!url.toString().startsWith(redirect)) return false
                val result = Intent()
                url.getQueryParameter("code")?.let { result.putExtra(EXTRA_CODE, it) }
                url.getQueryParameter("error_description")?.let { result.putExtra(EXTRA_ERROR, it) }
                    ?: url.getQueryParameter("error")?.let { result.putExtra(EXTRA_ERROR, it) }
                if (url.getQueryParameter("state") != state && result.hasExtra(EXTRA_CODE)) {
                    result.removeExtra(EXTRA_CODE)
                    result.putExtra(EXTRA_ERROR, "Sign-in state mismatch, please try again")
                }
                setResult(RESULT_OK, result)
                finish()
                return true
            }
        }
        setContentView(web)
        web.loadUrl(app.tesla.authorizeUrl(state))
    }

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_ERROR = "error"
    }
}
