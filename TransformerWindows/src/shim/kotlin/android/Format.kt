@file:Suppress("unused", "UNUSED_PARAMETER")
package android.text.format

import android.content.Context
import com.ibm.icu.text.DateTimePatternGenerator
import java.text.NumberFormat
import java.util.Locale

object Formatter {
    /** 1.2 GB. Like on the phone a kB has 1000 bytes; Windows counts 1024 and calls it the same. */
    @JvmStatic fun formatShortFileSize(context: Context?, bytes: Long): String {
        if (bytes < 1000) return "$bytes B"
        var value = bytes.toDouble(); var n = -1
        while (value >= 1000 && n < 4) { value /= 1000; n++ }
        // 999.96 is shown as 1.0 of the next.
        if (value >= 999.5 && n < 4) { value /= 1000; n++ }
        return NumberFormat.getInstance().apply { maximumFractionDigits = if (value < 100) (if (value < 10) 2 else 1) else 0 }.format(value) + " " + listOf("kB", "MB", "GB", "TB", "PB")[n]
    }
    @JvmStatic fun formatFileSize(context: Context?, bytes: Long) = formatShortFileSize(context, bytes)
}
object DateFormat {
    @JvmStatic fun getBestDateTimePattern(locale: Locale, parts: String): String = DateTimePatternGenerator.getInstance(locale).getBestPattern(parts)
    @JvmStatic fun is24HourFormat(context: Context?): Boolean = (java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT) as? java.text.SimpleDateFormat)?.toPattern()?.contains('H') == true
    @JvmStatic fun getTimeFormat(context: Context?): java.text.DateFormat = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
}
