package io.github.jeonghunkim85.pokeroutine.drive

import io.github.jeonghunkim85.pokeroutine.data.SyncUser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Google Drive(appDataFolder) 동기화 — 웹앱 js/sync.js 와 같은 파일(poke-routine-save.json)을 쓴다.
 *
 * ## v2.0.1 — 토큰은 DriveAuth(AuthorizationClient)가 받고, 이 파일은 Drive REST 만 담당한다
 * Cloud Console 의 프로젝트 `poke-routine`(번호 153898637235)에 Android 유형 OAuth 클라이언트가 등록돼 있다:
 * 패키지 `io.github.jeonghunkim85.pokeroutine` · 서명 SHA-1
 * `A6:2C:EB:5D:83:E6:4C:99:08:9B:12:C4:CF:40:F3:54:0F:72:E9:26` · 클라이언트 ID 는 아래 [ANDROID_CLIENT_ID].
 *
 * 토큰은 [DriveAuth] 가 Google 이 권장하는 Android 방식(`AuthorizationClient` — 패키지 이름 + 서명으로 앱을 확인)으로 받는다.
 * 아래 PKCE 함수들([newAuthRequest]·[exchangeCode])은 **커스텀 URI 스킴**을 쓰는 예전 경로로, Android 유형 클라이언트는
 * 그 스킴이 기본 비활성이라(Google: `Custom URI scheme is not enabled for your Android client`) 지금은 쓰지 않는다.
 * 콘솔에서 'Enable custom URI scheme' 을 켜는 경우를 위해 구현만 남겨 둔다.
 */
object GoogleDrive {
    /** Cloud Console 에 등록된 Android 유형 OAuth 클라이언트 ID (비밀값 아님 — 앱에 공개되는 식별자) */
    const val ANDROID_CLIENT_ID = "153898637235-k460i1tt9s1dpv3jspvimthql9780mpk.apps.googleusercontent.com"
    /** Android 클라이언트에 등록된 앱 서명 SHA-1 (debug.keystore) */
    const val ANDROID_SHA1 = "A6:2C:EB:5D:83:E6:4C:99:08:9B:12:C4:CF:40:F3:54:0F:72:E9:26"
    const val PACKAGE_NAME = "io.github.jeonghunkim85.pokeroutine"

    const val FILE_NAME = "poke-routine-save.json"
    private const val DRIVE = "https://www.googleapis.com/drive/v3"
    private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
    private const val USERINFO = "https://www.googleapis.com/oauth2/v3/userinfo"
    const val SCOPE = "https://www.googleapis.com/auth/drive.appdata https://www.googleapis.com/auth/userinfo.email https://www.googleapis.com/auth/userinfo.profile"

    private val json = Json { ignoreUnknownKeys = true }

    /** 마지막 REST 실패 이유 — 설정 화면의 '자세히'에 보여 준다. */
    @Volatile
    var lastError: String? = null
        private set

    data class DriveFile(val id: String, val modifiedTime: String?, val size: Long?)
    data class Tokens(val accessToken: String, val expiresAt: Long)
    data class AuthRequest(val url: String, val codeVerifier: String, val state: String)

    val configured: Boolean get() = ANDROID_CLIENT_ID.isNotBlank()

    fun redirectUri(clientId: String = ANDROID_CLIENT_ID): String {
        val prefix = clientId.substringBefore(".apps.googleusercontent.com")
        return "com.googleusercontent.apps.$prefix:/oauth2redirect"
    }

    private fun b64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    /** PKCE(S256) — 비밀값 없이 네이티브 앱이 토큰을 받는 표준 방법 */
    fun newAuthRequest(clientId: String = ANDROID_CLIENT_ID): AuthRequest {
        val rnd = ByteArray(48).also { SecureRandom().nextBytes(it) }
        val verifier = b64(rnd)
        val challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        val state = b64(ByteArray(16).also { SecureRandom().nextBytes(it) })
        val url = buildString {
            append("https://accounts.google.com/o/oauth2/v2/auth?")
            append("client_id=").append(enc(clientId))
            append("&redirect_uri=").append(enc(redirectUri(clientId)))
            append("&response_type=code")
            append("&scope=").append(enc(SCOPE))
            append("&code_challenge=").append(enc(challenge))
            append("&code_challenge_method=S256")
            append("&state=").append(enc(state))
            append("&prompt=consent")
        }
        return AuthRequest(url, verifier, state)
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    suspend fun exchangeCode(code: String, codeVerifier: String, clientId: String = ANDROID_CLIENT_ID): Tokens? {
        val body = listOf(
            "client_id" to clientId,
            "code" to code,
            "code_verifier" to codeVerifier,
            "grant_type" to "authorization_code",
            "redirect_uri" to redirectUri(clientId),
        ).joinToString("&") { "${enc(it.first)}=${enc(it.second)}" }
        val res = request("https://oauth2.googleapis.com/token", "POST", body, contentType = "application/x-www-form-urlencoded") ?: return null
        val o = runCatching { json.parseToJsonElement(res).jsonObject }.getOrNull() ?: return null
        val token = o["access_token"]?.jsonPrimitive?.content ?: return null
        val expiresIn = o["expires_in"]?.jsonPrimitive?.content?.toLongOrNull() ?: 3600L
        return Tokens(token, System.currentTimeMillis() + expiresIn * 1000)
    }

    suspend fun userInfo(token: String): SyncUser? {
        val res = request(USERINFO, "GET", null, token = token) ?: return null
        val o = runCatching { json.parseToJsonElement(res).jsonObject }.getOrNull() ?: return null
        val sub = o["sub"]?.jsonPrimitive?.content ?: return null
        return SyncUser().apply {
            this.sub = sub
            email = o["email"]?.jsonPrimitive?.content ?: ""
            name = o["name"]?.jsonPrimitive?.content ?: ""
            picture = o["picture"]?.jsonPrimitive?.content ?: ""
        }
    }

    suspend fun findFile(token: String): DriveFile? {
        val q = enc("name='$FILE_NAME' and trashed=false")
        val fields = enc("files(id,name,modifiedTime,size)")
        val res = request("$DRIVE/files?spaces=appDataFolder&q=$q&fields=$fields&orderBy=modifiedTime desc&pageSize=10", "GET", null, token) ?: return null
        val o = runCatching { json.parseToJsonElement(res).jsonObject }.getOrNull() ?: return null
        val first = (o["files"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        return DriveFile(
            id = first["id"]?.jsonPrimitive?.content ?: return null,
            modifiedTime = first["modifiedTime"]?.jsonPrimitive?.content,
            size = first["size"]?.jsonPrimitive?.content?.toLongOrNull(),
        )
    }

    fun buildMultipart(meta: JsonObject, payload: String): Pair<String, String> {
        val boundary = "pokeboundary_" + System.currentTimeMillis().toString(36) + SecureRandom().nextInt(1_000_000).toString(36)
        val body = listOf(
            "--$boundary",
            "Content-Type: application/json; charset=UTF-8",
            "",
            meta.toString(),
            "--$boundary",
            "Content-Type: application/json; charset=UTF-8",
            "",
            payload,
            "--$boundary--",
            "",
        ).joinToString("\r\n")
        return boundary to body
    }

    suspend fun createOnDrive(token: String, payload: String): DriveFile? {
        val meta = buildJsonObject {
            put("name", FILE_NAME)
            put("parents", JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive("appDataFolder"))))
            put("mimeType", "application/json")
        }
        val (boundary, body) = buildMultipart(meta, payload)
        val res = request("$UPLOAD/files?uploadType=multipart", "POST", body, token, "multipart/related; boundary=$boundary") ?: return null
        val o = runCatching { json.parseToJsonElement(res).jsonObject }.getOrNull() ?: return null
        return DriveFile(
            id = o["id"]?.jsonPrimitive?.content ?: return null,
            modifiedTime = o["modifiedTime"]?.jsonPrimitive?.content,
            size = null,
        )
    }

    suspend fun updateOnDrive(token: String, fileId: String, payload: String): DriveFile? {
        val res = request("$UPLOAD/files/${enc(fileId)}?uploadType=media", "PATCH", payload, token, "application/json; charset=UTF-8") ?: return null
        val o = runCatching { json.parseToJsonElement(res).jsonObject }.getOrNull() ?: return null
        return DriveFile(
            id = o["id"]?.jsonPrimitive?.content ?: fileId,
            modifiedTime = o["modifiedTime"]?.jsonPrimitive?.content,
            size = null,
        )
    }

    suspend fun downloadFile(token: String, fileId: String): String? =
        request("$DRIVE/files/${enc(fileId)}?alt=media", "GET", null, token)

    /** 연결 해제 — 이 앱에 준 권한을 Google 쪽에서도 거둔다(다음 연결 때 다시 승인 화면). */
    suspend fun revoke(token: String): Boolean {
        val body = "token=${enc(token)}"
        val res = request("https://oauth2.googleapis.com/revoke", "POST", body, null, "application/x-www-form-urlencoded")
        return res != null
    }

    private suspend fun request(
        url: String,
        method: String,
        body: String?,
        token: String? = null,
        contentType: String = "application/json; charset=UTF-8",
    ): String? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15000
                readTimeout = 20000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
                if (token != null) setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", contentType)
                    outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.readText() ?: ""
                lastError = "HTTP $code $err"
                println("[포켓루틴] Drive 오류 HTTP $code $err")
                return@withContext null
            }
            lastError = null
            conn.inputStream.bufferedReader().readText()
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            println("[포켓루틴] Drive 요청 실패: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }
}
