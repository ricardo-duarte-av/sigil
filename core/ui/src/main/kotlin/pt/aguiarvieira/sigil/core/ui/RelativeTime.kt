package pt.aguiarvieira.sigil.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import java.text.DateFormat
import java.util.Date

/** "now", "5m", "3h", "2d", then the date: how long ago [epochSeconds] was. */
@Composable
fun relativeTime(
    epochSeconds: Long,
    nowSeconds: Long = System.currentTimeMillis() / MILLIS,
): String {
    val ago = (nowSeconds - epochSeconds).coerceAtLeast(0)
    return when {
        ago < MINUTE -> stringResource(R.string.time_now)
        ago < HOUR -> stringResource(R.string.time_minutes, (ago / MINUTE).toInt())
        ago < DAY -> stringResource(R.string.time_hours, (ago / HOUR).toInt())
        ago < WEEK -> stringResource(R.string.time_days, (ago / DAY).toInt())
        else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(epochSeconds * MILLIS))
    }
}

private const val MILLIS = 1000L
private const val MINUTE = 60L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR
private const val WEEK = 7 * DAY
