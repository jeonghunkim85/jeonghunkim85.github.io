package io.github.jeonghunkim85.pokeroutine.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.random.Random

/** util.js 의 날짜·문자열·숫자 도우미를 그대로 옮긴 것. */
object Util {
    val WEEKDAYS = listOf("일", "월", "화", "수", "목", "금", "토")
    private val DATE_KEY = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val TIME_KEY = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

    fun pad2(n: Int): String = n.toString().padStart(2, '0')

    fun dateKey(d: LocalDate = LocalDate.now()): String = "${d.year}-${pad2(d.monthValue)}-${pad2(d.dayOfMonth)}"

    /** 웹의 new Date().toISOString() 과 같은 ISO-8601(UTC) 문자열 */
    fun nowIso(): String = LocalDateTime.now(java.time.ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"))

    fun isoOf(d: LocalDateTime): String = d.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"))

    fun parseDateKey(key: String): LocalDate? = try {
        if (!DATE_KEY.matches(key)) null else LocalDate.parse(key)
    } catch (e: Exception) {
        null
    }

    fun isDateKey(key: String?): Boolean = key != null && parseDateKey(key) != null

    fun addDays(key: String, n: Long): String {
        val d = parseDateKey(key) ?: LocalDate.now()
        return dateKey(d.plusDays(n))
    }

    /** 0=일 … 6=토 (JS Date.getDay 와 같다) */
    fun weekdayOf(key: String): Int {
        val d = parseDateKey(key) ?: LocalDate.now()
        return d.dayOfWeek.value % 7
    }

    fun formatDateLong(key: String): String {
        val d = parseDateKey(key) ?: LocalDate.now()
        return "${d.year}년 ${d.monthValue}월 ${d.dayOfMonth}일 (${WEEKDAYS[weekdayOf(key)]})"
    }

    fun formatDateShort(key: String): String {
        val d = parseDateKey(key) ?: LocalDate.now()
        return "${d.monthValue}월 ${d.dayOfMonth}일 (${WEEKDAYS[weekdayOf(key)]})"
    }

    fun isTimeString(s: String?): Boolean = s != null && TIME_KEY.matches(s)

    fun hhmmToMin(hhmm: String?): Int {
        val parts = (hhmm ?: "00:00").split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: 0
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return h * 60 + m
    }

    fun minToHHMM(min: Int): String {
        val v = ((min % 1440) + 1440) % 1440
        return "${pad2(v / 60)}:${pad2(v % 60)}"
    }

    fun nowMinutes(t: LocalTime = LocalTime.now()): Int = t.hour * 60 + t.minute

    fun nowHHMM(t: LocalTime = LocalTime.now()): String = "${pad2(t.hour)}:${pad2(t.minute)}"

    fun minutesLeft(hhmm: String?, t: LocalTime = LocalTime.now()): Int = hhmmToMin(hhmm) - nowMinutes(t)

    fun humanLeft(min: Int): String {
        val m = maxOf(0, min)
        if (m < 60) return "${m}분"
        val h = m / 60
        val r = m % 60
        return if (r != 0) "${h}시간 ${r}분" else "${h}시간"
    }

    fun uid(prefix: String = "id", rnd: Random = Random.Default): String {
        val stamp = System.currentTimeMillis().toString(36)
        val tail = buildString {
            val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
            repeat(5) { append(chars[rnd.nextInt(chars.length)]) }
        }
        return "${prefix}_$stamp$tail"
    }

    fun clamp(v: Double, min: Double, max: Double): Double = minOf(max, maxOf(min, v))

    fun clamp(v: Int, min: Int, max: Int): Int = minOf(max, maxOf(min, v))

    /** 웹의 round1 — 소수 한 자리 */
    fun round1(n: Double): Double = Math.round(n * 10.0) / 10.0

    fun generationOf(id: Int): Int = when {
        id <= 151 -> 1
        id <= 251 -> 2
        id <= 386 -> 3
        id <= 493 -> 4
        else -> 5
    }

    fun daysLabel(days: List<Int>?): String {
        val arr = (days ?: emptyList()).sorted()
        if (arr.size == 7) return "매일"
        if (arr.size == 5 && listOf(1, 2, 3, 4, 5).all { arr.contains(it) }) return "평일"
        if (arr.size == 2 && arr.contains(0) && arr.contains(6)) return "주말"
        if (arr.isEmpty()) return "없음"
        return arr.joinToString("·") { WEEKDAYS[it] }
    }

    fun dexNoText(dexNo: Int): String = "No.${dexNo.toString().padStart(3, '0')}"

    /**
     * JSON 으로 쓸 숫자 — 웹의 JSON.stringify 와 같이 정수는 소수점 없이 쓴다.
     * (28.0 → 28, 14.7 → 14.7)
     */
    fun jsonNum(d: Double): Number {
        if (d.isNaN() || d.isInfinite()) return 0
        return if (abs(d - floor(d)) < 1e-9 && abs(d) < 1e15) d.roundToLong() else d
    }
}
