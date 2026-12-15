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
 * ## 지금 상태 (v2.0.0)
 * 네이티브에서 Google OAuth 토큰을 받으려면 **Android 유형 OAuth 클라이언트**가 필요하다
 * (패키지 이름 + 서명 SHA-1 을 Google Cloud Console 에 등록). 웹앱용 '웹 애플리케이션' 클라이언트는
 * 토큰 교환에 client secret 을 요구하고 승인된 리디렉션 URI 도 브라우저 원본이라 네이티브에서 쓸 수 없다.
 * 이 빌드를 만든 환경에서는 Google Cloud Console 화면이 열리지 않아(콘솔 JS 차단) 클라이언트를 만들지 못했다.
 *
 * 그래서 v2.0.0 은 **동작하지 않는 동기화 버튼을 두지 않고**, 로컬 저장 + 세이브 JSON 내보내기/불러오기를
 * 기본 경로로 쓴다. 아래 코드는 콘솔에서 클라이언트를 만든 뒤 ANDROID_CLIENT_ID 만 채우면 바로 쓰도록
 * OAuth(PKCE)·Drive REST 를 구현해 둔 것이다(토큰은 기기에만, 메모리 보관).
 *
 * ## 켜는 방법 (한 번만)
 * 1. Google Cloud Console → API 및 서비스 → 사용자 인증 정보 → OAuth 클라이언트 ID 만들기
 * 2. 애플리케이션 유형 **Android**, 패키지 이름 `io.github.jeonghunkim85.pokeroutine`,
 *    SHA-1 `A6:2C:EB:5D:83:E6:4C:99:08:9B:12:C4:CF:40:F3:54:0F:72:E9:26` (debug.keystore)
 * 3. 만들어진 클라이언트 ID(`...apps.googleusercontent.com`)를 아래 ANDROID_CLIENT_ID 에 넣고 다시 빌드.
 *    AndroidManifest 에 그 클라이언트의 리디렉션 스킴
 *    `<클라이언트ID앞부분>:/oauth2redirect` intent-filter 를 함께 넣는다.
 * 4. OAuth 동의 화면 테스트 사용자에 shockshot@gmail.com 이 이미 들어 있어야 한다(웹앱 설정 때 등록).
 */
object GoogleDrive {
    /** v2.0.0: 아직 비어 있다 — 콘솔에서 Android 클라이언트를 만든 뒤 채운다. */
    const val ANDROID_CLIENT_ID = ""

    const val FILE_NAME = "poke-routine-save.json"
    private const val DRIVE = "https://www.googleapis.com/drive/v3"
    private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
    private const val USERINFO = "https://www.googleapis.com/oauth2/v3/userinfo"
    const val SCOPE = "https://www.googleapis.com/auth/drive.appdata https://www.googleapis.com/auth/userinfo.email https://www.googleapis.com/auth/userinfo.profile"

    private val json = Json { ignoreUnknownKeys = true }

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
                println("[포켓루틴] Drive 오류 HTTP $code $err")
                return@withContext null
            }
            conn.inputStream.bufferedReader().readText()
        } catch (e: Exception) {
            println("[포켓루틴] Drive 요청 실패: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }
}
