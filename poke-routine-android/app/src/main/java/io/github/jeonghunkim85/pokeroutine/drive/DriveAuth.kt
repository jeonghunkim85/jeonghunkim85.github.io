package io.github.jeonghunkim85.pokeroutine.drive

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Google 계정 승인 — Google 이 지금 권장하는 Android 방식(`AuthorizationClient`)을 쓴다.
 *
 * 왜 OAuth PKCE + 커스텀 URI 스킴이 아니라 이쪽인가:
 * Cloud Console 에서 만든 **Android 유형 OAuth 클라이언트**는 기본적으로 커스텀 URI 스킴
 * (`com.googleusercontent.apps.…:/oauth2redirect`) 리디렉션이 꺼져 있어서, 그 방식으로 승인 URL 을 열면
 * Google 이 `400 invalid_request — Custom URI scheme is not enabled for your Android client` 로 거절한다.
 * 켜려면 콘솔에서 'Enable custom URI scheme' 을 직접 눌러야 하고, Google 은 그 설정을 권장하지 않으며
 * Android 지원도 끝났다고 적고 있다. `AuthorizationClient` 는 패키지 이름 + 서명 SHA-1(정확히 Android
 * 클라이언트를 만들 때 등록한 그 값)만으로 동작해서 **콘솔을 더 건드릴 필요가 없다**.
 *
 * 동작:
 * - 이미 승인된 적이 있으면 사용자 조작 없이 액세스 토큰을 바로 준다(자동 동기화·앱 재시작 때 사용).
 * - 처음이면 `NeedApproval(인텐트)` 을 주고, 화면이 그 인텐트를 띄워 승인을 받은 뒤 [resultFromIntent] 로 토큰을 받는다.
 * - Play 서비스가 없거나 기기에 Google 계정이 없으면 [Failed] 로 이유를 알려 준다.
 */
object DriveAuth {

    val SCOPES: List<Scope> = listOf(
        Scope("https://www.googleapis.com/auth/drive.appdata"),
        Scope("https://www.googleapis.com/auth/userinfo.email"),
        Scope("https://www.googleapis.com/auth/userinfo.profile"),
    )

    sealed class Result {
        data class Token(val accessToken: String) : Result()
        data class NeedApproval(val pendingIntent: PendingIntent) : Result()
        data class Failed(val message: String) : Result()
    }

    private fun request(): AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(SCOPES).build()

    /** 사용자 조작 없이 시도(이미 승인된 경우 토큰, 아니면 NeedApproval). */
    suspend fun authorize(context: Context): Result = suspendCancellableCoroutine { cont ->
        val client = try {
            Identity.getAuthorizationClient(context.applicationContext)
        } catch (e: Exception) {
            cont.resume(Result.Failed("Google Play 서비스를 사용할 수 없어요. (${e.message ?: "알 수 없는 오류"})"))
            return@suspendCancellableCoroutine
        }
        client.authorize(request())
            .addOnSuccessListener { res ->
                val pi = res.pendingIntent
                if (res.hasResolution() && pi != null) {
                    cont.resume(Result.NeedApproval(pi))
                } else {
                    val token = res.accessToken
                    if (!token.isNullOrBlank()) cont.resume(Result.Token(token))
                    else cont.resume(Result.Failed("Google 액세스 토큰을 받지 못했어요."))
                }
            }
            .addOnFailureListener { e -> cont.resume(Result.Failed(humanMessage(e))) }
    }

    /** 승인 화면에서 돌아온 결과 인텐트 → 액세스 토큰 */
    fun resultFromIntent(context: Context, data: Intent?): Result {
        if (data == null) return Result.Failed("Google 승인을 받지 못했어요.")
        return try {
            val res: AuthorizationResult = Identity.getAuthorizationClient(context.applicationContext)
                .getAuthorizationResultFromIntent(data)
            val token = res.accessToken
            if (!token.isNullOrBlank()) Result.Token(token) else Result.Failed("Google 액세스 토큰을 받지 못했어요.")
        } catch (e: ApiException) {
            Result.Failed(humanMessage(e))
        } catch (e: Exception) {
            Result.Failed("Google 승인 결과를 읽지 못했어요. (${e.message ?: "알 수 없는 오류"})")
        }
    }

    /** 실패 이유를 아이가 읽어도 되는 짧은 한국어로 */
    fun humanMessage(e: Throwable): String {
        val code = (e as? ApiException)?.statusCode
        val detail = e.message ?: ""
        return when (code) {
            4 -> "이 기기에 Google 계정이 로그인돼 있지 않아요. 태블릿 설정 → 계정에서 Google 계정을 추가해 주세요."
            8 -> "Google 내부 오류가 났어요. 잠시 뒤 다시 시도해 주세요."
            10 -> "앱 서명이나 패키지가 OAuth 클라이언트와 맞지 않아요. (개발자 확인 필요)"
            12500, 12501, 12502 -> "Google 승인을 취소했어요."
            16 -> "네트워크에 연결하지 못했어요. 연결을 확인해 주세요."
            else -> if (detail.isNotBlank()) "Google 오류: $detail" else "Google 연결에 실패했어요. (${code ?: "알 수 없음"})"
        }
    }
}
