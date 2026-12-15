package io.github.jeonghunkim85.pokeroutine.drive

import android.app.PendingIntent
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Drive 동기화 실행부 — 웹앱 `js/sync.js` 의 흐름(찾기 → 만들기/덮어쓰기, 내려받기, 충돌 판단)을 그대로 옮겼다.
 *
 * 토큰은 [DriveAuth] 가 받아 여기(메모리)에만 둔다. 앱을 다시 켜면 Google 이 "이미 승인됨"으로 답해
 * 사용자 조작 없이 새 토큰을 주므로 자동 동기화가 이어진다. (기기에 토큰을 저장하지 않는다.)
 *
 * 동기화 파일은 웹앱과 같은 `appDataFolder`(앱 전용 숨김 공간)의 `poke-routine-save.json` 하나다.
 */
object DriveSync {

    const val FILE_NAME = GoogleDrive.FILE_NAME

    /** 자동 동기화가 조용히 실패했을 때 화면에 남길 이유 */
    var lastError: String? by mutableStateOf(null)
        private set

    var busy: Boolean by mutableStateOf(false)
        private set

    private var token: String? = null
    private var tokenAt: Long = 0L
    private var pushedHash: String = ""

    /** Google 액세스 토큰 수명(보수적으로 50분) */
    private const val TOKEN_TTL_MS = 50 * 60 * 1000L

    class Failed(message: String) : Exception(message)

    /** 처음 승인이라 화면(인텐트)이 필요한 경우 */
    class ApprovalRequired(val pendingIntent: PendingIntent) : Exception("Google 승인이 필요해요")

    data class Upload(val fileId: String, val modifiedTime: String)

    data class Check(val action: String, val payload: SaveState? = null, val file: GoogleDrive.DriveFile? = null)

    fun hasToken(): Boolean = token != null && System.currentTimeMillis() - tokenAt < TOKEN_TTL_MS

    fun adoptToken(accessToken: String) {
        token = accessToken
        tokenAt = System.currentTimeMillis()
    }

    fun clearToken() {
        token = null
        tokenAt = 0L
        pushedHash = ""
    }

    fun noteError(message: String?) {
        lastError = message
    }

    /** 이 기기 세이브가 마지막으로 올린 내용과 같은지(자동 백업 건너뛰기) — exportedAt 은 빼고 비교한다. */
    fun alreadyPushed(state: SaveState): Boolean = pushedHash.isNotEmpty() && pushedHash == hashOf(state)

    fun markPushed(state: SaveState) {
        pushedHash = hashOf(state)
    }

    private fun hashOf(state: SaveState): String =
        DriveSyncLogic.hashOf(SaveCodec.buildExport(state, exportedAt = "").toString())

    /** 조용히(사용자 조작 없이) 액세스 토큰 확보. 처음 승인이면 [ApprovalRequired]. */
    suspend fun accessToken(context: Context): String {
        val cur = token
        if (cur != null && System.currentTimeMillis() - tokenAt < TOKEN_TTL_MS) return cur
        return when (val r = DriveAuth.authorize(context)) {
            is DriveAuth.Result.Token -> {
                adoptToken(r.accessToken)
                r.accessToken
            }
            is DriveAuth.Result.NeedApproval -> throw ApprovalRequired(r.pendingIntent)
            is DriveAuth.Result.Failed -> throw Failed(r.message)
        }
    }

    /** Drive 의 sync 파일 — 없으면 null. 통신 오류면 [Failed]. */
    suspend fun remoteFile(context: Context): GoogleDrive.DriveFile? = withContext(Dispatchers.IO) {
        withToken(context) { tok ->
            val file = GoogleDrive.findFile(tok)
            if (file == null && GoogleDrive.lastError != null) throw Failed(GoogleDrive.lastError ?: "Drive 조회 실패")
            file
        }
    }

    /** 이 기기 세이브를 올린다(파일이 없으면 만들고, 있으면 덮어쓴다). */
    suspend fun upload(context: Context, state: SaveState): Upload = withContext(Dispatchers.IO) {
        val json = SaveCodec.exportText(state)
        withToken(context) { tok ->
            val file = GoogleDrive.findFile(tok)
            if (file == null && GoogleDrive.lastError != null) throw Failed(GoogleDrive.lastError ?: "Drive 조회 실패")
            val saved = if (file != null) GoogleDrive.updateOnDrive(tok, file.id, json) else GoogleDrive.createOnDrive(tok, json)
            if (saved == null) throw Failed(GoogleDrive.lastError ?: "Drive 업로드 실패")
            markPushed(state)
            Upload(saved.id, saved.modifiedTime ?: io.github.jeonghunkim85.pokeroutine.data.Util.nowIso())
        }
    }

    /** Drive 파일을 내려받아 원본 텍스트로 돌려준다(화면 미리보기용). */
    suspend fun downloadText(context: Context, fileId: String): String = withContext(Dispatchers.IO) {
        withToken(context) { tok ->
            GoogleDrive.downloadFile(tok, fileId) ?: throw Failed(GoogleDrive.lastError ?: "Drive 내려받기 실패")
        }
    }

    /** Drive 파일을 내려받아 검증된 세이브로 돌려준다. */
    suspend fun download(context: Context, fileId: String): SaveState {
        val text = downloadText(context, fileId)
        val v = SaveCodec.validateSave(SaveCodec.parse(text))
        if (!v.ok || v.normalized == null) {
            throw Failed("Drive 백업 파일이 올바르지 않아요: ${v.errors.firstOrNull() ?: "형식 오류"}")
        }
        return v.normalized
    }

    /**
     * 웹 `checkDrive` 와 같은 판단: 파일이 없거나 이 기기가 최신이면 올리고, Drive 가 최신이면 내려받고,
     * 양쪽 다 바뀌었으면 [DriveSyncLogic.ACT_CONFLICT] 로 돌려줘 화면이 물어보게 한다.
     */
    suspend fun check(context: Context, state: SaveState): Check {
        val file = remoteFile(context)
        val action = DriveSyncLogic.planSync(
            remoteTime = file?.modifiedTime,
            lastSyncAt = state.sync.lastSyncAt,
            localSaved = state.meta.savedAt,
        )
        return when (action) {
            DriveSyncLogic.ACT_PULL -> {
                val id = file?.id ?: throw Failed("Drive 파일을 찾지 못했어요.")
                Check(action, payload = download(context, id), file = file)
            }
            DriveSyncLogic.ACT_UPLOAD, DriveSyncLogic.ACT_PUSH -> {
                val up = upload(context, state)
                Check(action, file = GoogleDrive.DriveFile(up.fileId, up.modifiedTime, null))
            }
            else -> Check(action, file = file)
        }
    }

    /** 연결 해제 — 이 앱에 준 권한을 Google 쪽에서도 거둔다(실패해도 기기 쪽 연결은 해제). */
    suspend fun revokeToken() {
        val tok = token ?: return
        runCatching { withContext(Dispatchers.IO) { GoogleDrive.revoke(tok) } }
        clearToken()
    }

    /**
     * 토큰이 만료돼 401 이 오면 한 번만 새로 받아 다시 시도한다.
     * (Google 은 액세스 토큰을 1시간쯤 주는데, 앱이 오래 떠 있으면 중간에 만료될 수 있다.)
     */
    private suspend fun <T> withToken(context: Context, block: suspend (String) -> T): T {
        val tok = accessToken(context)
        return try {
            block(tok)
        } catch (e: Failed) {
            val msg = e.message.orEmpty()
            if (msg.contains("HTTP 401")) {
                clearToken()
                block(accessToken(context))
            } else {
                throw e
            }
        } catch (e: IOException) {
            throw Failed("네트워크 오류로 Drive 에 연결하지 못했어요. (${e.message ?: "연결 실패"})")
        }
    }

    fun setError(message: String?) {
        lastError = message
    }
}
