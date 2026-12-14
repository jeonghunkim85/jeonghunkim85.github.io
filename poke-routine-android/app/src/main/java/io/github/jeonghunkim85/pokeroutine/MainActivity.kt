package io.github.jeonghunkim85.pokeroutine

import android.app.Dialog
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.provider.MediaStore
import android.util.Base64
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebChromeClient.FileChooserParams
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder

/**
 * 포켓루틴 안드로이드 껍데기.
 * - 웹앱(https://jeonghunkim85.github.io/poke-routine/)을 WebView로 띄운다.
 * - Google Drive 동기화의 OAuth 팝업(accounts.google.com)이 열리도록 멀티윈도우를 지원한다.
 * - 현재 포켓몬 상태를 홈 화면 위젯에 밀어 준다(AndroidBridge).
 * - 세이브 불러오기(파일 선택)·내보내기(JSON 저장)를 네이티브로 처리한다.
 */
class MainActivity : ComponentActivity() {

    companion object {
        private const val START_URL = "https://jeonghunkim85.github.io/poke-routine/"
        private const val HOME_HOST = "jeonghunkim85.github.io"

        /** 앱 안에서 그대로 열 호스트 — 우리 사이트만 직접 나열한다 */
        private val IN_APP_HOSTS = listOf(HOME_HOST)

        /**
         * 앱 안에서 그대로 열 도메인 — Google 로그인·동의·계정·정적 리소스 전체.
         * v1.0.4 까지는 hosts 8개만 허용해서 consent.google.com·myaccount.google.com·ogs.google.com 같은
         * 동의 화면 호스트로 넘어가는 순간 팝업의 shouldOverrideUrlLoading 이 true 를 돌려주고
         * 아무것도 열지 않아 '잠시만 기다려 주세요' 화면에서 멈췄다. 하위 도메인 전체를 허용한다.
         */
        private val IN_APP_DOMAIN_SUFFIXES = listOf(
            "google.com",
            "google.co.kr",
            "googleapis.com",
            "gstatic.com",
            "googleusercontent.com",
            "ggpht.com",
            "gvt1.com",
            "gvt2.com",
            "youtube.com",
            "ytimg.com",
        )

        /** WebView 가 스스로 처리해야 하는 스킴 — 가로채면 로딩이 그대로 멈춘다 */
        private val WEBVIEW_SCHEMES = setOf(
            "http", "https", "about", "javascript", "data", "blob", "file", "content", "chrome-error",
        )
    }

    private lateinit var webView: WebView

    /** 열려 있는 OAuth 팝업들 — GIS 는 팝업 안에서 또 팝업을 열 수 있어 스택으로 관리한다 */
    private val popupDialogs = LinkedHashMap<WebView, Dialog>()
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = fileChooserCallback
            fileChooserCallback = null
            callback?.onReceiveValue(
                WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data),
            )
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        webView = findViewById(R.id.webView)
        setupWebView()

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    when {
                        popupDialogs.isNotEmpty() -> dismissPopup()
                        webView.canGoBack() -> webView.goBack()
                        else -> {
                            isEnabled = false
                            onBackPressedDispatcher.onBackPressed()
                        }
                    }
                }
            },
        )

        if (savedInstanceState == null) webView.loadUrl(START_URL)
    }

    // ── WebView 준비 ─────────────────────────────────────────────
    private fun setupWebView() {
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            allowFileAccess = false
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // 구글 로그인은 User-Agent 에 '; wv'·'Version/4.0'(WebView 표시)가 있으면 차단한다.
            userAgentString = chromeLikeUserAgent()
        }

        webView.addJavascriptInterface(AndroidBridge(this), "AndroidBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                val url = request?.url ?: return false
                // about:blank·javascript:·data:·blob: 등은 WebView 가 직접 처리해야 한다
                if (!isWebViewScheme(url)) return openExternal(url)
                // 앱 안에서 다룰 도메인(우리 사이트 + Google 인증 계열)은 WebView 안에서 그대로 연다
                if (isInAppUrl(url)) return false
                // 그 밖의 http(s) 링크는 기본 브라우저로 넘긴다
                return openExternal(url)
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
            ): Boolean {
                if (resultMsg == null) return false
                return openPopupWindow(resultMsg)
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?,
            ): Boolean {
                fileChooserCallback?.onReceiveValue(null)
                fileChooserCallback = filePathCallback
                val intent = try {
                    fileChooserParams?.createIntent()
                } catch (e: Exception) {
                    null
                }
                if (intent == null) {
                    fileChooserCallback = null
                    return false
                }
                return try {
                    fileChooserLauncher.launch(intent)
                    true
                } catch (e: Exception) {
                    fileChooserCallback = null
                    false
                }
            }
        }

        webView.setDownloadListener(
            DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                handleDownload(url, userAgent, contentDisposition, mimeType)
            },
        )
    }

    /**
     * 일반 Chrome 처럼 보이는 User-Agent.
     * WebView 표시인 '; wv', 'Version/4.0 ', 그리고 안드로이드 Chrome 에는 없는 ' Build/...' 토큰을 지운다.
     * (Google 로그인·동의 화면이 WebView 로 판단해 '잠시만 기다려 주세요'에서 멈추는 것을 막는다)
     */
    private fun chromeLikeUserAgent(): String = WebSettings.getDefaultUserAgent(this)
        .replace("; wv)", ")")
        .replace("; wv", "")
        .replace("Version/4.0 ", "")
        .replace(Regex(" Build/[^;)]+"), "")

    /** http(s) 이면서 우리 사이트이거나 Google 인증 계열 도메인이면 앱 안에서 연다 */
    private fun isInAppUrl(url: Uri): Boolean {
        val scheme = (url.scheme ?: "").lowercase()
        if (scheme != "http" && scheme != "https") return false
        val host = (url.host ?: return false).lowercase()
        if (IN_APP_HOSTS.any { host == it || host.endsWith(".$it") }) return true
        return IN_APP_DOMAIN_SUFFIXES.any { host == it || host.endsWith(".$it") }
    }

    private fun isWebViewScheme(url: Uri): Boolean =
        WEBVIEW_SCHEMES.contains((url.scheme ?: "").lowercase())

    /** intent://·market://·tel: 처럼 기기 앱으로 넘길 주소. 실패하면 WebView 가 직접 처리하게 둔다 */
    private fun openExternal(url: Uri): Boolean = try {
        startActivity(Intent(Intent.ACTION_VIEW, url))
        true
    } catch (e: Exception) {
        false
    }

    // ── OAuth 팝업 창 ────────────────────────────────────────────
    /**
     * Google Identity Services 는 동의 화면을 window.open 팝업으로 띄우고,
     * 끝나면 window.close() 로 닫힌다. WebView 에서는 onCreateWindow 로 받아
     * Dialog 안의 WebView 로 보여 주어야 로그인이 진행된다.
     */
    private fun openPopupWindow(resultMsg: Message): Boolean {
        val popup = WebView(this)
        with(popup.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            allowFileAccess = false
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            mediaPlaybackRequiresUserGesture = false
            userAgentString = chromeLikeUserAgent()
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(popup, true)

        popup.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                val url = request?.url ?: return false
                // OAuth 팝업은 흐름이 한 번 끊기면 '잠시만 기다려 주세요'에서 영원히 멈춘다.
                // http(s)는 어느 호스트든 이 팝업 안에서 계속 연다(구글 동의·계정·정적 리소스,
                // 약관 같은 바깥 링크까지). 웹 스킴은 WebView 가 직접 처리하게 false 를 돌려준다.
                if (isWebViewScheme(url)) return false
                // intent://·market://·tel: 같은 기기 앱 이동만 기본 앱으로 넘긴다
                return openExternal(url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                // 혹시 팝업이 우리 앱 주소로 되돌아왔다면(리다이렉트 마무리) 스스로 닫을 시간을 준 뒤 정리한다
                val landed = url?.let { Uri.parse(it) } ?: return
                if (landed.scheme?.lowercase()?.startsWith("http") != true) return
                if (landed.host?.lowercase() != HOME_HOST) return
                val webViewRef = view ?: return
                webViewRef.postDelayed({ closePopup(webViewRef) }, 1200)
            }
        }
        popup.webChromeClient = object : WebChromeClient() {
            /** 팝업 안에서 또 창을 여는 경우(계정 선택·추가 인증)도 같은 방식으로 띄운다 */
            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
            ): Boolean {
                if (resultMsg == null) return false
                return openPopupWindow(resultMsg)
            }

            override fun onCloseWindow(window: WebView?) {
                closePopup(window)
            }
        }

        val container = FrameLayout(this).apply {
            addView(
                popup,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }

        val dialog = Dialog(this, android.R.style.Theme_DeviceDefault_Light_NoActionBar)
        dialog.setContentView(container)
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnCancelListener { closePopup(popup) }
        dialog.setOnDismissListener {
            popupDialogs.remove(popup)
            try {
                popup.destroy()
            } catch (e: Exception) {
                // 이미 정리된 경우는 무시
            }
        }
        dialog.show()
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        popupDialogs[popup] = dialog

        val transport = resultMsg.obj as? WebView.WebViewTransport
        if (transport == null) {
            closePopup(popup)
            return false
        }
        transport.webView = popup
        resultMsg.sendToTarget()
        return true
    }

    /** 이 팝업(WebView) 하나만 닫는다 */
    private fun closePopup(popup: WebView?) {
        if (popup == null) return
        val dialog = popupDialogs.remove(popup) ?: return
        try {
            if (dialog.isShowing) dialog.dismiss()
        } catch (e: Exception) {
            // 정리 중 오류는 무시
        }
    }

    /** 맨 위에 뜬 팝업 하나를 닫는다(뒤로가기) */
    private fun dismissPopup() {
        closePopup(popupDialogs.keys.lastOrNull())
    }

    /** 열린 팝업을 모두 닫는다(앱 종료) */
    private fun dismissAllPopups() {
        popupDialogs.keys.toList().asReversed().forEach { closePopup(it) }
    }

    // ── 다운로드·파일 저장 ───────────────────────────────────────
    private fun handleDownload(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
    ) {
        val name = parseFileName(contentDisposition) ?: defaultFileName(mimeType)
        when {
            url.startsWith("data:") -> saveDataUri(url, name, mimeType)
            url.startsWith("blob:") -> fetchBlobAndSave(url, name)
            else -> downloadWithManager(url, userAgent, contentDisposition, mimeType, name)
        }
    }

    /** 세이브 JSON 저장 — 웹앱(settings.js)이 bridge.saveTextFile 로 직접 부른다. */
    fun saveTextFile(name: String, text: String) {
        saveBytes(name, "application/json", text.toByteArray(Charsets.UTF_8))
    }

    private fun saveDataUri(url: String, name: String, mimeType: String?) {
        try {
            val comma = url.indexOf(',')
            if (comma <= 0) return
            val meta = url.substring(5, comma)
            val payload = url.substring(comma + 1)
            val bytes = if (meta.endsWith(";base64")) {
                Base64.decode(payload, Base64.DEFAULT)
            } else {
                URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
            }
            saveBytes(name, mimeType ?: "application/octet-stream", bytes)
        } catch (e: Exception) {
            Toast.makeText(this, "파일을 저장하지 못했어요", Toast.LENGTH_SHORT).show()
        }
    }

    /** WebView 가 직접 내려받지 못하는 blob: 주소는 페이지 안에서 읽어 텍스트로 저장한다. */
    private fun fetchBlobAndSave(url: String, name: String) {
        val js = """
            (async () => {
              try {
                const res = await fetch(${JSONObject.quote(url)});
                const text = await res.text();
                window.AndroidBridge.saveTextFile(${JSONObject.quote(name)}, text);
              } catch (e) {
                window.AndroidBridge.toast('파일을 읽지 못했어요');
              }
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun saveBytes(name: String, mimeType: String, bytes: ByteArray) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("저장 위치를 만들지 못했습니다")
                try {
                    contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: throw IllegalStateException("파일을 열지 못했습니다")
                    val done = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    contentResolver.update(uri, done, null, null)
                    Toast.makeText(
                        this,
                        "다운로드 폴더에 저장했어요 ($name)",
                        Toast.LENGTH_LONG,
                    ).show()
                    return
                } catch (e: Exception) {
                    contentResolver.delete(uri, null, null)
                    throw e
                }
            } catch (e: Exception) {
                // 아래 앱 전용 폴더로 대신 저장한다
            }
        }
        try {
            val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
            val file = File(dir, name)
            file.writeBytes(bytes)
            Toast.makeText(this, "저장했어요: ${file.absolutePath}", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "파일을 저장하지 못했어요", Toast.LENGTH_SHORT).show()
        }
    }

    private fun downloadWithManager(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        name: String,
    ) {
        try {
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(name)
                if (!mimeType.isNullOrEmpty()) setMimeType(mimeType)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                if (!userAgent.isNullOrEmpty()) addRequestHeader("User-Agent", userAgent)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            }
            val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.enqueue(request)
            Toast.makeText(this, "내려받는 중이에요 ($name)", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "다운로드를 시작하지 못했어요", Toast.LENGTH_SHORT).show()
        }
    }

    private fun parseFileName(contentDisposition: String?): String? {
        if (contentDisposition.isNullOrEmpty()) return null
        val utf8 = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE)
            .find(contentDisposition)?.groupValues?.getOrNull(1)
        if (!utf8.isNullOrEmpty()) {
            return try {
                URLDecoder.decode(utf8.trim(), "UTF-8")
            } catch (e: Exception) {
                utf8.trim()
            }
        }
        val plain = Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE)
            .find(contentDisposition)?.groupValues?.getOrNull(1)
        return plain?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun defaultFileName(mimeType: String?): String {
        val stamp = System.currentTimeMillis()
        return if (mimeType?.contains("json") == true) {
            "poke-routine-save-$stamp.json"
        } else {
            "poke-routine-$stamp"
        }
    }

    // ── 생명주기 ─────────────────────────────────────────────────
    override fun onDestroy() {
        dismissAllPopups()
        try {
            webView.removeJavascriptInterface("AndroidBridge")
            webView.destroy()
        } catch (e: Exception) {
            // 이미 정리된 경우는 무시
        }
        super.onDestroy()
    }
}
