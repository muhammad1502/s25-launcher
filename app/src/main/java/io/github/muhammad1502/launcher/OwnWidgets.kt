package io.github.muhammad1502.launcher

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import com.kyant.backdrop.Backdrop
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields

/** The launcher's own widgets. Negative numbers, which Android never uses for the widgets it hosts. */
enum class OwnWidget(val id: Int, val label: String, val w: Int, val h: Int, val open: Intent) {
    Today(-1, "Today", 4, 2, Intent(AlarmClock.ACTION_SHOW_ALARMS)),
    Clock(-2, "Clock", 2, 2, Intent(AlarmClock.ACTION_SHOW_ALARMS)),
    Month(-3, "Calendar", 2, 2, Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build())),
    Battery(-4, "Battery", 2, 2, Intent(Intent.ACTION_POWER_USAGE_SUMMARY));

    val item get() = WidgetItem(id, w, h)

    companion object { fun of(id: Int) = entries.find { it.id == id } }
}

@Composable
fun OwnWidgetFace(widget: OwnWidget, size: DpSize, backdrop: Backdrop) {
    Box(Modifier.size(size).glass(backdrop, Style.PanelShape).padding(Style.Space4), Alignment.Center) {
        when (widget) {
            OwnWidget.Today -> TodayFace()
            OwnWidget.Clock -> ClockFace()
            OwnWidget.Month -> MonthFace()
            OwnWidget.Battery -> BatteryRing(Style.Ring)
        }
    }
}

/** What [read] returns, read again after each of these broadcasts. Android sends the clock's once a minute. */
@Composable
private fun <T> rememberFrom(vararg actions: String, read: (Context, Intent?) -> T): T {
    val context = LocalContext.current
    var value by remember { mutableStateOf(read(context, null)) }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) { value = read(context, intent) }
        }
        val last = context.registerReceiver(receiver, IntentFilter().apply { actions.forEach(::addAction) })
        value = read(context, last)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return value
}

@Composable
private fun rememberNow() = rememberFrom(Intent.ACTION_TIME_TICK, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED) { _, _ -> LocalDateTime.now() }

private class Charge(val level: Float, val charging: Boolean)

@Composable
private fun rememberCharge() = rememberFrom(Intent.ACTION_BATTERY_CHANGED) { _, intent ->
    val full = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    Charge((intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0) / full.toFloat(), (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0)
}

private fun timePattern(context: Context) = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm")

@Composable
private fun TodayFace() {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val now = rememberNow()
    val alarm = rememberFrom(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED) { c, _ -> c.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime }
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(Style.Space1)) {
            BasicText(now.format(timePattern(context)), style = Style.Clock, maxLines = 1)
            BasicText(DateFormat.format(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), System.currentTimeMillis()).toString(), style = Style.Button, maxLines = 1)
            if (alarm != null) BasicText(
                "Alarm " + DateFormat.format(DateFormat.getBestDateTimePattern(locale, if (DateFormat.is24HourFormat(context)) "EEEHmm" else "EEEhmma"), alarm),
                style = Style.Small.copy(color = Style.Quiet), maxLines = 1,
            )
        }
        BatteryRing(Style.SmallRing)
    }
}

@Composable
private fun ClockFace() {
    val now = rememberNow()
    Canvas(Modifier.fillMaxSize()) {
        val radius = size.minDimension / 2
        repeat(60) { i ->
            val hour = i % 5 == 0
            rotate(i * 6f) {
                drawLine(
                    if (hour) Style.Ink else Style.Ink.copy(alpha = .3f), center - Offset(0f, radius), center - Offset(0f, radius * if (hour) .88f else .94f),
                    (if (hour) Style.Line else Style.Hairline).toPx(), StrokeCap.Round,
                )
            }
        }
        hand((now.hour % 12 + now.minute / 60f) * 30, radius * .5f, Style.HourHand)
        hand(now.minute * 6f, radius * .78f, Style.MinuteHand)
        drawCircle(Style.Ink, Style.HourHand.toPx())
        drawCircle(Style.Accent, Style.HourHand.toPx() / 2)
    }
}

private fun DrawScope.hand(degrees: Float, length: Float, width: Dp) = rotate(degrees) {
    drawLine(Style.Ink, center, center - Offset(0f, length), width.toPx(), StrokeCap.Round)
}

@Composable
private fun MonthFace() {
    val locale = LocalConfiguration.current.locales[0]
    val today = rememberNow().toLocalDate()
    val measurer = rememberTextMeasurer()
    Canvas(Modifier.fillMaxSize()) {
        val first = today.withDayOfMonth(1)
        val lead = first.get(WeekFields.of(locale).dayOfWeek()) - 1
        val rows = (lead + today.lengthOfMonth() + 6) / 7
        val cell = Size(size.width / 7, size.height / (rows + 1.2f))
        fun write(text: String, at: Offset, style: TextStyle) {
            val measured = measurer.measure(text, style)
            drawText(measured, topLeft = at - Offset(measured.size.width / 2f, measured.size.height / 2f))
        }
        val title = measurer.measure(today.month.getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, locale).uppercase(), Style.Small)
        drawText(title, topLeft = Offset(cell.width * .12f, 0f))
        for (day in 1..today.lengthOfMonth()) {
            val at = Offset(((lead + day - 1) % 7 + .5f) * cell.width, ((lead + day - 1) / 7 + 1.7f) * cell.height)
            if (day == today.dayOfMonth) drawCircle(Style.Accent, minOf(cell.width, cell.height) * .56f, at)
            write(day.toString(), at, if (day == today.dayOfMonth) Style.Small.copy(color = Style.OnBright) else Style.Small)
        }
    }
}

@Composable
private fun BatteryRing(side: Dp) {
    val charge = rememberCharge()
    Box(Modifier.size(side), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = Style.RingLine.toPx()
            val inset = Offset(width / 2, width / 2)
            val ring = Size(size.width - width, size.height - width)
            drawArc(Style.Ink.copy(alpha = .2f), 0f, 360f, false, inset, ring, style = Stroke(width))
            val color = if (charge.charging) Style.Good else if (charge.level <= .2f) Style.Destructive else Style.Ink
            drawArc(color, -90f, 360 * charge.level, false, inset, ring, style = Stroke(width, cap = StrokeCap.Round))
        }
        BasicText("${(charge.level * 100).toInt()}%", style = Style.Button)
    }
}
