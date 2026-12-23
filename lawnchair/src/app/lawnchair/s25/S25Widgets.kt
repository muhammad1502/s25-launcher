package app.lawnchair.s25

import android.app.AlarmManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.widget.FrameLayout
import com.android.launcher3.R
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import kotlin.math.min

/** The launcher's own widgets. Android knows them as ordinary widgets; the launcher draws them itself, on its glass. */
class TodayWidget : AppWidgetProvider()
class ClockWidget : AppWidgetProvider()
class CalendarWidget : AppWidgetProvider()
class BatteryWidget : AppWidgetProvider()

class S25WidgetView private constructor(context: Context, private val provider: String) : FrameLayout(context) {
    private val theme = S25Theme.of(context)
    private val density = resources.displayMetrics.density
    private val locale = resources.configuration.locales[0]
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var level = 0f
    private var charging = false

    /** Android sends the clock's once a minute. */
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) / intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).toFloat()
                charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            }
            describe()
            invalidate()
        }
    }

    init {
        setWillNotDraw(false)
        background = S25Glass(context, text = true)
        S25GlassTracker(this, ::invalidate)
        setOnClickListener {
            if (S25Edit.isOn(context)) return@setOnClickListener
            val open = when (provider) {
                CALENDAR -> Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build())
                BATTERY -> Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
                else -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
            }
            runCatching { context.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val actions = when (provider) {
            BATTERY -> listOf(Intent.ACTION_BATTERY_CHANGED)
            TODAY -> TIME + Intent.ACTION_BATTERY_CHANGED + AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED
            else -> TIME
        }
        context.registerReceiver(receiver, IntentFilter().apply { actions.forEach(::addAction) }) // only the system can send these
        describe()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        context.unregisterReceiver(receiver)
    }

    /** For screen readers, which cannot read a drawing. */
    private fun describe() {
        contentDescription = when (provider) {
            BATTERY -> "${context.getString(R.string.s25_widget_battery)}, ${percent()}"
            CALENDAR -> date()
            CLOCK -> time()
            else -> listOfNotNull(time(), date(), alarm(), percent()).joinToString()
        }
    }

    private fun time() = LocalTime.now().format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", locale))
    private fun date() = DateFormat.format(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), System.currentTimeMillis()).toString()
    private fun percent() = "${(level * 100).toInt()}%"
    private fun alarm(): String? {
        val next = context.getSystemService(AlarmManager::class.java).nextAlarmClock ?: return null
        val pattern = if (DateFormat.is24HourFormat(context)) "EEEHmm" else "EEEhmma"
        return context.getString(R.string.s25_alarm, DateFormat.format(DateFormat.getBestDateTimePattern(locale, pattern), next.triggerTime))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val inset = 16 * density
        canvas.save()
        canvas.translate(inset, inset)
        val width = width - 2 * inset
        val height = height - 2 * inset
        when (provider) {
            TODAY -> drawToday(canvas, width, height)
            CLOCK -> drawClock(canvas, width / 2, height / 2, min(width, height) / 2)
            CALENDAR -> drawMonth(canvas, width, height)
            else -> drawBattery(canvas, width / 2, height / 2, min(min(width, height) / 2, 48 * density))
        }
        canvas.restore()
    }

    private fun text(size: Float, weight: Int, alpha: Float = 1f, align: Paint.Align = Paint.Align.LEFT) = paint.apply {
        style = Paint.Style.FILL
        color = theme.ink
        this.alpha = (alpha * 255).toInt()
        textSize = size * density
        typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        textAlign = align
    }

    /** Shrinks text that is wider than [room]. */
    private fun Paint.fit(text: String, room: Float) = apply { measureText(text).let { if (it > room) textSize *= room / it } }

    private fun line(width: Float, color: Int, alpha: Float = 1f) = paint.apply {
        style = Paint.Style.STROKE
        strokeWidth = width * density
        strokeCap = Paint.Cap.ROUND
        this.color = color
        this.alpha = (alpha * 255).toInt()
    }

    private fun drawToday(canvas: Canvas, width: Float, height: Float) {
        val gap = 12 * density
        val lines = listOfNotNull(Triple(time(), 56f, 300), Triple(date(), 15f, 600), alarm()?.let { Triple(it, 11f, 600) })
        val leading = lines.map { it.second * 1.2f * density }
        // Too narrow for both side by side: the ring goes under the text, or away when there is no height for it.
        val stacked = width < 220 * density
        val ring = min(38 * density, if (stacked) (height - leading.sum() - gap) / 2 else height / 2)
        val showRing = ring >= 24 * density
        val room = if (stacked) width else width - 2 * ring - gap
        val under = if (stacked && showRing) 2 * ring + gap else 0f
        var y = (height - leading.sum() - under) / 2
        lines.forEachIndexed { i, (words, size, weight) ->
            canvas.drawText(words, 0f, y + leading[i] * .8f, text(size, weight, if (i == 2) .7f else 1f).fit(words, room))
            y += leading[i]
        }
        if (showRing) drawBattery(canvas, if (stacked) ring else width - ring, if (stacked) y + gap + ring else height / 2, ring)
    }

    private fun drawClock(canvas: Canvas, x: Float, y: Float, radius: Float) {
        for (i in 0 until 60) {
            val hour = i % 5 == 0
            canvas.save()
            canvas.rotate(i * 6f, x, y)
            canvas.drawLine(x, y - radius, x, y - radius * if (hour) .88f else .94f, line(if (hour) 2f else 1f, theme.ink, if (hour) 1f else .3f))
            canvas.restore()
        }
        val now = LocalTime.now()
        fun hand(degrees: Float, length: Float, width: Float) {
            canvas.save()
            canvas.rotate(degrees, x, y)
            canvas.drawLine(x, y, x, y - length, line(width, theme.ink))
            canvas.restore()
        }
        hand((now.hour % 12 + now.minute / 60f) * 30, radius * .5f, 5f)
        hand(now.minute * 6f, radius * .78f, 3.5f)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(x, y, 5 * density, paint)
        paint.color = theme.accent
        canvas.drawCircle(x, y, 2.5f * density, paint)
    }

    private fun drawMonth(canvas: Canvas, width: Float, height: Float) {
        val today = LocalDate.now()
        val lead = today.withDayOfMonth(1).get(WeekFields.of(locale).dayOfWeek()) - 1
        val rows = (lead + today.lengthOfMonth() + 6) / 7
        val cellWidth = width / 7
        val cellHeight = height / (rows + 1.2f)
        val title = today.month.getDisplayName(TextStyle.FULL_STANDALONE, locale).uppercase(locale)
        canvas.drawText(title, cellWidth * .12f, 11 * density, text(11f, 600).fit(title, width))
        for (day in 1..today.lengthOfMonth()) {
            val x = ((lead + day - 1) % 7 + .5f) * cellWidth
            val y = ((lead + day - 1) / 7 + 1.7f) * cellHeight
            val isToday = day == today.dayOfMonth
            if (isToday) {
                paint.style = Paint.Style.FILL
                paint.color = theme.accent
                canvas.drawCircle(x, y, min(cellWidth, cellHeight) * .56f, paint)
            }
            text(11f, 600, align = Paint.Align.CENTER)
            if (isToday) paint.color = S25Theme.Light.ink // on the accent, bright in both themes
            canvas.drawText(day.toString(), x, y - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }

    private fun drawBattery(canvas: Canvas, x: Float, y: Float, radius: Float) {
        val r = radius - 4 * density
        canvas.drawCircle(x, y, r, line(8f, theme.ink, .2f))
        val color = if (charging) theme.good else if (level <= .2f) theme.destructive else theme.ink
        canvas.drawArc(x - r, y - r, x + r, y + r, -90f, 360 * level, false, line(8f, color))
        text(15f, 600, align = Paint.Align.CENTER)
        canvas.drawText(percent(), x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }

    companion object {
        private val TIME = listOf(Intent.ACTION_TIME_TICK, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)
        private val TODAY = TodayWidget::class.java.name
        private val CLOCK = ClockWidget::class.java.name
        private val CALENDAR = CalendarWidget::class.java.name
        private val BATTERY = BatteryWidget::class.java.name

        /** Null when the widget is not one of ours. */
        fun of(context: Context, packageName: String, provider: String) =
            if (packageName == context.packageName && provider in listOf(TODAY, CLOCK, CALENDAR, BATTERY)) S25WidgetView(context, provider) else null
    }
}
