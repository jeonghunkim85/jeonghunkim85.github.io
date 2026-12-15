package io.github.jeonghunkim85.pokeroutine.data

import android.content.Context
import java.io.File

/**
 * 세이브 저장소 — 웹앱의 localStorage 자리에 앱 내부 파일 한 개를 쓴다.
 * 저장은 임시 파일에 쓴 뒤 바꿔치기해서, 쓰는 도중 앱이 죽어도 이전 세이브가 남는다.
 */
object SaveStore {
    private const val FILE_NAME = "poke-routine-save.local.json"

    fun file(context: Context): File = File(context.applicationContext.filesDir, FILE_NAME)

    fun load(context: Context): SaveState? {
        val f = file(context)
        if (!f.exists() || f.length() == 0L) return null
        return try {
            val raw = SaveCodec.parse(f.readText())
            if (raw == null) null else SaveCodec.normalizeState(raw)
        } catch (e: Exception) {
            null
        }
    }

    fun save(context: Context, state: SaveState): Boolean = try {
        state.meta.savedAt = Util.nowIso()
        val f = file(context)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, "$FILE_NAME.tmp")
        tmp.writeText(SaveCodec.storageText(state))
        if (f.exists()) f.delete()
        val ok = tmp.renameTo(f)
        if (!ok) {
            f.writeText(SaveCodec.storageText(state))
            tmp.delete()
        }
        true
    } catch (e: Exception) {
        println("[포켓루틴] 세이브 저장 실패: ${e.message}")
        false
    }

    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }

    fun exportFileName(): String = "poke-routine-save-${Util.dateKey()}.json"
}
