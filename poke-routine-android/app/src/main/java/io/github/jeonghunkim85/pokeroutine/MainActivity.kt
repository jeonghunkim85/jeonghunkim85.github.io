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
        private val IN_APP_HOSTS = listOf(
            HOME_HOST,
            "accounts.google.com",
            "accounts.youtube.com",
            "www.googleapis.com",
            "oauth2.googleapis.com",
            "content.googleapis.com",
            "ssl.gstatic.com",
            "www.gstatic.com",
        )
    }

    private lateinit var webView: WebView
    private var popupDialog: Dialog? = null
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
                        popupDialog != null -> dismissPopup()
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
            // 구글 로그인은 User-Agent 에 '; wv'(WebView 표시)가 있으면 차단한다.
            userAgentString = userAgentString.replace("; wv", "")
        }

        webView.addJavascriptInterface(AndroidBridge(this), "AndroidBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                val url = request?.url ?: return false
                // 앱 안에서 다룰 도메인은 WebView 안에서 그대로 연다
                if (isInAppUrl(url)) return false
                // 그 밖의 링크는 기본 브라우저로 넘긴다
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, url))
                    true
                } catch (e: Exception) {
                    false
                }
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

    private fun isInAppUrl(url: Uri): Boolean {
        val host = url.host ?: return false
        return IN_APP_HOSTS.any { host == it || host.endsWith(".$it") }
    }

    // ── OAuth 팝업 창 ────────────────────────────────────────────
    /**
     * Google Identity Services 는 동의 화면을 window.open 팝업으로 띄우고,
     * 끝나면 window.close() 로 닫힌다. WebView 에서는 onCreateWindow 로 받아
     * Dialog 안의 WebView 로 보여 주어야 로그인이 진행된다.
     */
    private fun openPopupWindow(resultMsg: Message): Boolean {
        dismissPopup()

        val popup = WebView(this)
        with(popup.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            userAgentString = webView.settings.userAgentString
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(popup, true)

        popup.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                val url = request?.url ?: return false
                return !isInAppUrl(url)
            }
        }
        popup.webChromeClient = object : WebChromeClient() {
            override fun onCloseWindow(window: WebView?) {
                dismissPopup()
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
        dialog.setOnCancelListener { dialog.dismiss() }
        dialog.setOnDismissListener {
            popupDialog = null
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
        popupDialog = dialog

        val transport = resultMsg.obj as? WebView.WebViewTransport ?: run {
            dismissPopup()
            return false
        }
        transport.webView = popup
        resultMsg.sendToTarget()
        return true
    }

    private fun dismissPopup() {
        val dialog = popupDialog ?: return
        popupDialog = null
        try {
            if (dialog.isShowing) dialog.dismiss()
        } catch (e: Exception) {
            // 정리 중 오류는 무시
        }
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
        dismissPopup()
        try {
            webView.removeJavascriptInterface("AndroidBridge")
            webView.destroy()
        } catch (e: Exception) {
            // 이미 정리된 경우는 무시
        }
        super.onDestroy()
    }
}
