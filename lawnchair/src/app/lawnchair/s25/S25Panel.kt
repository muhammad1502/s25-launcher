package app.lawnchair.s25

import android.animation.ValueAnimator
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.Settings
import android.text.TextPaint
import android.text.TextUtils
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.SeekBar
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import app.lawnchair.LawnchairLauncher
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.launcher3.notification.NotificationListener
import com.android.launcher3.util.SystemUiController
import com.android.launcher3.views.BaseDragLayer
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * Brightness, sound, music and shortcuts on glass, pulled down from the right side of Home. An app may change some of this
 * itself; for the rest, such as Wi-Fi, Android only lets it open the system's own page, so those show their state and lead there.
 */
class S25Panel(private val launcher: LawnchairLauncher) : AbstractFloatingView(launcher, null) {
    private val density = resources.displayMetrics.density
    private val theme = S25Theme.of(context)
    private val sheet = S25Sheet(context)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val cameras = context.getSystemService(CameraManager::class.java)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    /** From 0, closed, to 1, open. */
    private val shown = FloatValueHolder(0f)
    private val spring = SpringAnimation(shown).apply {
        spring = SpringForce()
        minimumVisibleChange = .002f
        addUpdateListener { _, _, _ -> place() }
        addEndListener { _, canceled, _, _ -> if (!canceled && !mIsOpen) remove() }
    }

    private val torchId = runCatching {
        cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
    }.getOrNull()
    private var torchOn = false
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, on: Boolean) {
            if (id == torchId) { torchOn = on; refresh() }
        }
    }

    private val media = Media()
    private val brightness = Slider(R.drawable.s25_brightness, R.string.s25_brightness, ::readBrightness) { value ->
        if (Settings.System.canWrite(context)) {
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (value.pow(BRIGHTNESS_CURVE) * 254).roundToInt() + 1)
            true
        } else {
            open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            false
        }
    }
    private val volume = Slider(R.drawable.s25_volume, R.string.s25_volume, { audio.getStreamVolume(AudioManager.STREAM_MUSIC) / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat() }) { value ->
        val step = (value * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt()
        runCatching { if (step != audio.getStreamVolume(AudioManager.STREAM_MUSIC)) audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0) }.isSuccess
    }

    /** Column, row, columns and rows of each. */
    private val tiles: List<Pair<Tile, IntArray>> = listOf(
        Toggle(R.drawable.s25_wifi, R.string.s25_wifi, true, { global(Settings.Global.WIFI_ON) }) { open(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) } to intArrayOf(0, 0, 2, 1),
        Toggle(R.drawable.s25_bluetooth, R.string.s25_bluetooth, true, { global(Settings.Global.BLUETOOTH_ON) }) { open(Settings.ACTION_BLUETOOTH_SETTINGS) } to intArrayOf(2, 0, 2, 1),
        media to intArrayOf(0, 1, 2, 2),
        brightness to intArrayOf(2, 1, 1, 2),
        volume to intArrayOf(3, 1, 1, 2),
        Toggle(R.drawable.s25_torch, R.string.s25_torch, false, { torchOn }) {
            runCatching { cameras.setTorchMode(torchId!!, !torchOn) }.onFailure { Log.w(TAG, "No torch", it) }
        } to intArrayOf(0, 3, 1, 1),
        Toggle(R.drawable.s25_vibrate, R.string.s25_vibrate, false, { audio.ringerMode == AudioManager.RINGER_MODE_VIBRATE }) {
            // Leaving silent needs access to Do not disturb, so that is where a phone on silent goes.
            runCatching { audio.ringerMode = if (audio.ringerMode == AudioManager.RINGER_MODE_VIBRATE) AudioManager.RINGER_MODE_NORMAL else AudioManager.RINGER_MODE_VIBRATE }
                .onFailure { open(Settings.ACTION_SOUND_SETTINGS) }
        } to intArrayOf(1, 3, 1, 1),
        Toggle(R.drawable.s25_rotate, R.string.s25_rotate, false, { Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1 }) {
            if (Settings.System.canWrite(context)) {
                val on = Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
                Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (on) 0 else 1)
            } else open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        } to intArrayOf(2, 3, 1, 1),
        Toggle(R.drawable.s25_dark, R.string.s25_dark, false, { Utilities.isDarkTheme(context) }) { open(Settings.ACTION_DARK_THEME_SETTINGS) } to intArrayOf(3, 3, 1, 1),
        Toggle(R.drawable.s25_battery, R.string.s25_battery_saver, false, { context.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode }) { open(Settings.ACTION_BATTERY_SAVER_SETTINGS) } to intArrayOf(0, 4, 1, 1),
        Toggle(R.drawable.s25_timer, R.string.s25_timer, false, { false }) { open(AlarmClock.ACTION_SHOW_TIMERS) } to intArrayOf(1, 4, 1, 1),
        Toggle(R.drawable.glyph_calculate, R.string.s25_calculator, false, { false }) { open(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR)) } to intArrayOf(2, 4, 1, 1),
        Toggle(R.drawable.glyph_photo_camera, R.string.s25_camera, false, { false }) { open(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA) } to intArrayOf(3, 4, 1, 1),
    )

    private val observer = object : ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = tiles.forEach { (tile, _) -> if (tile !== media) tile.refresh() }
    }

    init {
        setWillNotDraw(false)
        clipChildren = false
        contentDescription = context.getString(R.string.s25_panel)
        tiles.forEach { addView(it.first) }
        S25GlassTracker(this, ::invalidate)
    }

    // The shape of it all

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        val (cell, gap) = cell()
        for ((tile, spot) in tiles) tile.measure(
            MeasureSpec.makeMeasureSpec(spot[2] * cell + (spot[2] - 1) * gap, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(spot[3] * cell + (spot[3] - 1) * gap, MeasureSpec.EXACTLY),
        )
    }

    private fun cell(): Pair<Int, Int> {
        val gap = (S25Style.EDGE * density).toInt()
        val insets = launcher.deviceProfile.insets
        val across = minOf(measuredWidth - 4 * gap, (S25Style.PANEL_WIDTH * density).toInt())
        val down = measuredHeight - insets.top - insets.bottom - 2 * gap
        return minOf((across - (COLUMNS - 1) * gap) / COLUMNS, (down - (ROWS - 1) * gap) / ROWS) to gap
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val (cell, gap) = cell()
        val insets = launcher.deviceProfile.insets
        val wide = COLUMNS * cell + (COLUMNS - 1) * gap
        // On a wide screen it stays on the side it is pulled down from.
        val left = if (measuredWidth > 1.5f * wide) measuredWidth - insets.right - 2 * gap - wide else (measuredWidth - wide) / 2
        val top = insets.top + gap
        for ((tile, spot) in tiles) {
            val x = left + spot[0] * (cell + gap)
            val y = top + spot[1] * (cell + gap)
            tile.layout(x, y, x + tile.measuredWidth, y + tile.measuredHeight)
        }
        place()
    }

    /** The tiles come out of the corner the finger came from, those further away a little later. */
    private fun place() {
        val at = shown.value
        val fade = at.coerceIn(0f, 1f)
        for ((tile, spot) in tiles) {
            val late = spot[1] * .06f
            val own = ((at - late) / (1 - late)).coerceAtLeast(0f)
            tile.pivotX = (width - tile.left).toFloat()
            tile.pivotY = -tile.top.toFloat()
            val scale = SMALL + (1 - SMALL) * own
            tile.scaleX = scale
            tile.scaleY = scale
            tile.alpha = (own * 1.4f).coerceIn(0f, 1f)
        }
        val home = 1 - (1 - S25Motion.HOME_BEHIND) * fade
        launcher.workspace.alpha = 1 - fade
        launcher.hotseat.alpha = 1 - fade
        (launcher.workspace.pageIndicator as? View)?.alpha = 1 - fade
        launcher.home.show(home)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        sheet.draw(canvas, this, theme.sheet and 0xFFFFFF or ((255 * shown.value.coerceIn(0f, 1f)).toInt() shl 24))
    }

    // Opening and closing

    fun show() {
        val params = BaseDragLayer.LayoutParams(BaseDragLayer.LayoutParams.MATCH_PARENT, BaseDragLayer.LayoutParams.MATCH_PARENT)
        params.ignoreInsets = true
        launcher.dragLayer.addView(this, params)
        mIsOpen = true
        context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer)
        context.contentResolver.registerContentObserver(Settings.Global.CONTENT_URI, true, observer)
        if (torchId != null) cameras.registerTorchCallback(torchCallback, null)
        media.start()
        refresh()
        launcher.systemUiController?.updateUiState(SystemUiController.UI_STATE_WIDGET_BOTTOM_SHEET, theme === S25Theme.Light)
        settle(true)
        announceAccessibilityChanges()
    }

    private fun settle(open: Boolean, speed: Float = 0f) {
        val motion = S25Motion.folder(open)
        spring.spring.setStiffness(motion.stiffness).setDampingRatio(motion.damping)
        if (!ValueAnimator.areAnimatorsEnabled()) {
            spring.cancel()
            shown.value = if (open) 1f else 0f
            place()
            if (!open) remove()
            return
        }
        spring.setStartVelocity(speed)
        spring.animateToFinalPosition(if (open) 1f else 0f)
    }

    /** Follows the finger that is opening it: [pulled] is how far down it is from where it started, in pixels. */
    fun pull(pulled: Float) {
        if (mIsOpen && ValueAnimator.areAnimatorsEnabled()) spring.animateToFinalPosition(rubber(pulled / (PULL * density)))
    }

    /** The finger is gone, moving [speed] pixels a second. */
    fun release(speed: Float) {
        if (!mIsOpen) return
        val open = if (abs(speed) > FLING * density) speed > 0 else shown.value > .35f
        if (open) settle(true, speed / (PULL * density)) else { mIsOpen = false; settle(false, speed / (PULL * density)) }
    }

    private fun rubber(at: Float) = if (at <= 1) at.coerceAtLeast(0f) else 1 + .12f * tanh(at - 1)

    override fun handleClose(animate: Boolean) {
        if (!mIsOpen) return
        mIsOpen = false
        if (animate) settle(false) else { spring.cancel(); shown.value = 0f; place(); remove() }
    }

    private fun remove() {
        (parent as? android.view.ViewGroup)?.removeView(this)
    }

    /** However it goes, Home has to come back. */
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        mIsOpen = false
        spring.cancel()
        shown.value = 0f
        place()
        context.contentResolver.unregisterContentObserver(observer)
        if (torchId != null) cameras.unregisterTorchCallback(torchCallback)
        media.stop()
        launcher.systemUiController?.updateUiState(SystemUiController.UI_STATE_WIDGET_BOTTOM_SHEET, 0)
    }

    override fun isOfType(type: Int) = type and TYPE_COMPOSE_VIEW != 0
    override fun getAccessibilityTarget() = android.util.Pair<View, String>(this, context.getString(R.string.s25_panel))
    override fun onControllerInterceptTouchEvent(ev: MotionEvent) = false

    private var downY = 0f
    private var pushing = false
    private var speed: android.view.VelocityTracker? = null

    /** A swipe up closes it wherever it starts, except on a slider. */
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        track(ev)
        if (ev.actionMasked == MotionEvent.ACTION_MOVE && downY - ev.rawY > slop && listOf(brightness, volume).none { it.isHeld }) {
            downY = ev.rawY
            pushing = true
        }
        return pushing
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked != MotionEvent.ACTION_DOWN) track(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!pushing && downY - ev.rawY > slop) { downY = ev.rawY; pushing = true }
                if (pushing) pull(PULL * density + ev.rawY - downY)
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pushing) {
                    speed?.computeCurrentVelocity(1000)
                    release(speed?.yVelocity ?: 0f)
                } else if (ev.actionMasked == MotionEvent.ACTION_UP) close(true)
                pushing = false
            }
        }
        return true
    }

    private fun track(ev: MotionEvent) {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            downY = ev.rawY
            pushing = false
            speed?.recycle()
            speed = android.view.VelocityTracker.obtain()
        }
        speed?.addMovement(ev)
    }

    // What the tiles do

    private fun refresh() = tiles.forEach { it.first.refresh() }

    private fun global(name: String) = Settings.Global.getInt(context.contentResolver, name, 0) != 0

    private fun open(action: String) = open(Intent(action))

    private fun open(intent: Intent) {
        try {
            launcher.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { // no such page or app on this phone
            Log.w(TAG, "Can't open $intent", e)
            android.widget.Toast.makeText(context, R.string.activity_not_found, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    /** Phones make low values darker than an eye expects, so the slider is curved. */
    private fun readBrightness() = ((Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) - 1) / 254f).coerceIn(0f, 1f).pow(1 / BRIGHTNESS_CURVE)

    /** One piece of glass. */
    private abstract inner class Tile(round: Boolean) : View(context) {
        protected val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        protected val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.ink
            textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, S25Style.TITLE_TEXT, resources.displayMetrics)
            typeface = Typeface.create("sans-serif-medium", 0)
        }
        protected val glass = S25Glass(context, text = true, corner = if (round) 500f else S25Style.PANEL_CORNER)

        init {
            // The wallpaper behind it is as calm as the glass itself, so it needs a color to stand out, the same as on the drawer's cards.
            val field = S25Card(theme.field, (if (round) 500f else S25Style.PANEL_CORNER) * density)
            background = LayerDrawable(arrayOf(glass, field))
            S25GlassTracker(this, ::invalidate)
        }

        open fun refresh() = invalidate()

        protected fun drawGlyph(canvas: Canvas, glyph: Drawable, x: Float, y: Float, size: Float, color: Int) {
            val half = (size * density / 2).toInt()
            glyph.setTint(color)
            glyph.setBounds(x.toInt() - half, y.toInt() - half, x.toInt() + half, y.toInt() + half)
            glyph.draw(canvas)
        }

        protected fun line(text: CharSequence, room: Float) = TextUtils.ellipsize(text, words, room, TextUtils.TruncateAt.END).toString()

        /** A pressed tile gives way under the finger. */
        override fun drawableStateChanged() {
            super.drawableStateChanged()
            foregroundScale = if (isPressed) S25Motion.PRESSED else 1f
        }

        private var foregroundScale = 1f
            set(value) { if (field != value) { field = value; invalidate() } }

        override fun draw(canvas: Canvas) {
            canvas.save()
            canvas.scale(foregroundScale, foregroundScale, width / 2f, height / 2f)
            super.draw(canvas)
            canvas.restore()
        }
    }

    private inner class Toggle(glyph: Int, label: Int, private val wide: Boolean, private val isOn: () -> Boolean, private val action: () -> Unit) : Tile(true) {
        private val glyph = context.getDrawable(glyph)!!.mutate()
        private val name = context.getString(label)
        private var on = isOn()

        init {
            contentDescription = name
            tooltipText = name
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                action()
                refresh()
            }
        }

        override fun refresh() {
            on = isOn()
            stateDescription = if (on) context.getString(R.string.s25_on) else null
            invalidate()
        }

        override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

        override fun onDraw(canvas: Canvas) {
            val middle = height / 2f
            if (!wide) {
                if (on) { paint.color = S25Style.ON; canvas.drawCircle(width / 2f, middle, middle, paint) }
                return drawGlyph(canvas, glyph, width / 2f, middle, GLYPH, if (on) S25Style.ON_INK else theme.ink)
            }
            val inset = 8 * density
            val radius = middle - inset
            paint.color = if (on) S25Style.ON else theme.field
            canvas.drawCircle(middle, middle, radius, paint)
            drawGlyph(canvas, glyph, middle, middle, GLYPH, if (on) S25Style.ON_INK else theme.ink)
            val x = 2 * middle + inset / 2
            canvas.drawText(line(name, width - x - 1.5f * inset), x, middle - (words.ascent() + words.descent()) / 2, words)
        }
    }

    /** Fills from the bottom as the finger moves, from anywhere on it. [write] is false when the phone does not allow it. */
    private inner class Slider(glyph: Int, label: Int, private val read: () -> Float, private val write: (Float) -> Boolean) : Tile(false) {
        private val glyph = context.getDrawable(glyph)!!.mutate()
        private var value = read()
        var isHeld = false
            private set
        private var startValue = 0f
        private var startY = 0f
        private var moved = false
        private val shape = Path()

        init {
            contentDescription = context.getString(label)
            isFocusable = true
        }

        override fun refresh() {
            if (isHeld) return
            value = read()
            stateDescription = "${(value * 100).roundToInt()}%"
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            shape.set(s25Path(w.toFloat(), h.toFloat(), S25Style.PANEL_CORNER * density))
        }

        override fun onDraw(canvas: Canvas) {
            canvas.save()
            canvas.clipPath(shape)
            paint.color = S25Style.FILL
            canvas.drawRect(0f, height * (1 - value), width.toFloat(), height.toFloat(), paint)
            canvas.restore()
            val y = height - width / 2f
            drawGlyph(canvas, glyph, width / 2f, y, GLYPH, if (height * (1 - value) < y) S25Style.FILL_INK else theme.ink)
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility") // it is not a button; see performAccessibilityAction
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    isHeld = true
                    moved = false
                    startValue = value
                    startY = event.y
                }

                MotionEvent.ACTION_MOVE -> if (isHeld) {
                    if (!moved && abs(event.y - startY) < slop) return true
                    if (!moved) { moved = true; startY = event.y }
                    val wanted = startValue + (startY - event.y) / height
                    if (!set(wanted.coerceIn(0f, 1f))) { isHeld = false; refresh(); return true }
                    // Past its end it stretches a little, as if it were held there.
                    val past = tanh(if (wanted > 1) wanted - 1 else if (wanted < 0) wanted else 0f)
                    pivotX = width / 2f
                    pivotY = if (past > 0) height.toFloat() else 0f
                    scaleY = 1 + abs(past) * .12f
                    scaleX = 1 - abs(past) * .06f
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isHeld = false
                    animate().scaleX(1f).scaleY(1f).setDuration(250).start()
                    refresh()
                }
            }
            return true
        }

        private fun set(new: Float): Boolean {
            if (new == value) return true
            if (!write(new)) return false
            if (new == 0f || new == 1f) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            value = new
            invalidate()
            return true
        }

        override fun getAccessibilityClassName(): CharSequence = SeekBar::class.java.name

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.rangeInfo = AccessibilityNodeInfo.RangeInfo(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT, 0f, 100f, value * 100)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS)
        }

        override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
            val new = when (action) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> value + .1f
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> value - .1f
                android.R.id.accessibilityActionSetProgress -> (arguments ?: return false).getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE) / 100
                else -> return super.performAccessibilityAction(action, arguments)
            }
            return set(new.coerceIn(0f, 1f)).also { refresh() }
        }
    }

    /** What is playing, with its buttons. */
    private inner class Media : Tile(false), MediaSessionManager.OnActiveSessionsChangedListener {
        private val sessions = context.getSystemService(MediaSessionManager::class.java)
        private var player: MediaController? = null
        private var allowed = true
        private val glyphs = listOf(R.drawable.s25_previous, R.drawable.s25_play, R.drawable.s25_next, R.drawable.s25_pause, R.drawable.glyph_music_note).map { context.getDrawable(it)!!.mutate() }
        private val callback = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
            override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
            override fun onSessionDestroyed() = find()
        }
        private var title = ""
        private var artist = ""
        // What is drawn, kept because the tile draws on every frame the panel moves.
        private var titleLine = ""
        private var artistLine = ""
        private var isPlaying = false
        private val artPlace = Matrix()
        private val lineHeight = words.fontMetrics.run { descent - ascent }
        private var art: Bitmap? = null
        private var artShader: BitmapShader? = null
        private val place = RectF()

        fun start() {
            val listener = ComponentName(context, NotificationListener::class.java)
            allowed = runCatching { sessions.addOnActiveSessionsChangedListener(this, listener) }.isSuccess
            find()
        }

        fun stop() {
            sessions.removeOnActiveSessionsChangedListener(this)
            player?.unregisterCallback(callback)
            player = null
        }

        override fun onActiveSessionsChanged(controllers: MutableList<MediaController>?) = find()

        private fun find() {
            val all = if (allowed) runCatching { sessions.getActiveSessions(ComponentName(context, NotificationListener::class.java)) }.getOrNull().orEmpty() else emptyList()
            player?.unregisterCallback(callback)
            player = all.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: all.firstOrNull { it.metadata != null }
            player?.registerCallback(callback)
            refresh()
        }

        override fun refresh() {
            val data = player?.metadata
            title = data?.getText(MediaMetadata.METADATA_KEY_TITLE)?.toString() ?: context.getString(if (allowed) R.string.s25_not_playing else R.string.s25_allow_media)
            artist = data?.getText(MediaMetadata.METADATA_KEY_ARTIST)?.toString().orEmpty()
            val new = data?.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: data?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            if (new !== art) { art = new; artShader = new?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) } }
            contentDescription = listOf(title, artist).filter { it.isNotEmpty() }.joinToString()
            isPlaying = player?.playbackState?.state == PlaybackState.STATE_PLAYING
            fit()
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            fit()
        }

        private fun fit() {
            if (width == 0) return
            val inset = 16 * density
            val side = height * ART
            titleLine = line(title, width - 2 * inset)
            artistLine = line(artist, width - 2 * inset)
            val picture = art ?: return
            val zoom = side / minOf(picture.width, picture.height)
            artPlace.setScale(zoom, zoom)
            artPlace.postTranslate(inset - (picture.width * zoom - side) / 2, inset - (picture.height * zoom - side) / 2)
            artShader?.setLocalMatrix(artPlace)
        }

        override fun onDraw(canvas: Canvas) {
            val inset = 16 * density
            val side = height * ART
            val corner = side * S25Style.ICON_CORNER
            place.set(inset, inset, inset + side, inset + side)
            val shader = artShader
            if (shader != null) {
                paint.shader = shader
                canvas.drawRoundRect(place, corner, corner, paint)
                paint.shader = null
            } else {
                paint.color = theme.field
                canvas.drawRoundRect(place, corner, corner, paint)
                drawGlyph(canvas, glyphs[4], place.centerX(), place.centerY(), GLYPH, theme.ink)
            }
            var y = place.bottom + 6 * density - words.ascent()
            canvas.drawText(titleLine, inset, y, words)
            if (artist.isNotEmpty()) {
                y += lineHeight
                words.alpha = 180
                canvas.drawText(artistLine, inset, y, words)
                words.alpha = 255
            }
            if (player == null) return
            for (i in 0..2) drawGlyph(canvas, glyphs[if (i == 1 && isPlaying) 3 else i], width * (i + .5f) / 3, height - BUTTON * density / 2, if (i == 1) 34f else 28f, theme.ink)
        }

        private var downX = 0f
        private var downY = 0f

        init {
            setOnClickListener {
                val now = player
                val third = if (downY > height - BUTTON * density) (downX * 3 / width).toInt() else -1
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                when {
                    !allowed -> open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    now == null -> open(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC))
                    third == 0 -> now.transportControls.skipToPrevious()
                    third == 1 -> if (isPlaying) now.transportControls.pause() else now.transportControls.play()
                    third == 2 -> now.transportControls.skipToNext()
                    else -> context.packageManager.getLaunchIntentForPackage(now.packageName)?.let(::open)
                }
            }
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility") // only remembers where the click was
        override fun onTouchEvent(event: MotionEvent): Boolean {
            downX = event.x
            downY = event.y
            return super.onTouchEvent(event)
        }

        /** Buttons that are only drawn have to be named for a screen reader. */
        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            if (player == null) return
            for ((id, label) in Actions) info.addAction(AccessibilityNodeInfo.AccessibilityAction(id, context.getString(label)))
        }

        override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
            val controls = player?.transportControls
            when (action) {
                R.id.s25_previous -> controls?.skipToPrevious()
                R.id.s25_play -> if (isPlaying) controls?.pause() else controls?.play()
                R.id.s25_next -> controls?.skipToNext()
                else -> return super.performAccessibilityAction(action, arguments)
            }
            return true
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        close(false)
    }

    companion object {
        private const val TAG = "S25Panel"
        private const val COLUMNS = 4
        private const val ROWS = 5
        private const val SMALL = .72f
        private const val BRIGHTNESS_CURVE = 2.2f
        // In dp: how far a finger pulls to open it all, how fast it lets go to throw it, the size of glyphs and of the row of buttons for music.
        private const val PULL = 260f
        private const val FLING = 300f
        private const val GLYPH = 26f
        private const val BUTTON = 52f
        /** The album picture, as a part of the height of its tile. */
        private const val ART = .36f
        private val Actions = listOf(R.id.s25_previous to R.string.s25_previous, R.id.s25_play to R.string.s25_play, R.id.s25_next to R.string.s25_next)

        /** Opens it, or gives back the one that is open. */
        fun show(launcher: LawnchairLauncher): S25Panel {
            val panel = getAnyView<AbstractFloatingView>(launcher, TYPE_COMPOSE_VIEW) as? S25Panel ?: return S25Panel(launcher).also { it.show() }
            if (!panel.mIsOpen) {
                // Still on its way out: it turns around.
                panel.mIsOpen = true
                panel.settle(true)
            }
            return panel
        }
    }
}
