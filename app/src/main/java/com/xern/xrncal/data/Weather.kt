package com.xern.xrncal.data

import android.content.Context
import android.database.Cursor
import android.net.Uri
import java.time.LocalDate

/** A day's weather: its WMO code, and the high and low in degrees. */
data class DayWeather(val code: Int?, val high: Double?, val low: Double?)

/**
 * The days ahead from xrnwea, the owner's weather app. It answers only an app signed with the same key, so
 * this is empty without it, and for anyone who builds this app themselves. Nothing is asked of the internet.
 */
object Weather {
    private val DAYS: Uri = Uri.parse("content://com.xern.xrnwea.days/days")
    private const val MOST = 20

    /** Never fails: no app, no permission and an odd answer are all no weather. Waits for the other app, so not on the main thread. */
    fun read(context: Context): Map<LocalDate, DayWeather> =
        runCatching { context.contentResolver.query(DAYS, null, null, null, null)?.use(::days) }.getOrNull().orEmpty()

    fun days(rows: Cursor): Map<LocalDate, DayWeather> {
        val (day, code, high, low) = listOf("day", "code", "high", "low").map(rows::getColumnIndexOrThrow)
        fun degrees(at: Int) = if (rows.isNull(at)) null else rows.getDouble(at).takeIf { it in -90.0..60.0 }
        val found = mutableMapOf<LocalDate, DayWeather>()
        while (found.size < MOST && rows.moveToNext()) {
            val date = runCatching { LocalDate.parse(rows.getString(day)) }.getOrNull() ?: continue
            found[date] = DayWeather(if (rows.isNull(code)) null else rows.getInt(code), degrees(high), degrees(low))
        }
        return found
    }
}
