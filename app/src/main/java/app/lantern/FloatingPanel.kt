package app.lantern

import android.content.Context
import androidx.core.view.doOnLayout
import androidx.core.view.isEmpty
import androidx.core.content.edit
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.text.TextUtils
import android.view.*
import android.view.WindowManager.LayoutParams as Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.max
import kotlin.math.roundToInt

internal enum class PanelChange { KEEP, BODY, FULL }

/** A repeated sentence is a new occurrence even when all its words compare equal. */
internal fun UiState.panelChange(next: UiState, held: Caption?, collapsed: Boolean, options: Boolean): PanelChange {
    if (!floating || checkIn != next.checkIn || mic != next.mic) return PanelChange.FULL
    if (checkIn != null || collapsed) return PanelChange.KEEP
    // The options row depends on the number and position of earlier captions.
    if (options && lines !== next.lines) return PanelChange.FULL
    val before = held ?: lines.lastOrNull()
    val after = held?.takeIf { line -> next.lines.any { it === line } } ?: next.lines.lastOrNull()
    if (before !== after || error != next.error || status != next.status) return PanelChange.BODY
    return PanelChange.KEEP
}

/**
 * A service-owned window. The service supplies immutable session snapshots and owns
 * capture, consent, lock-screen handling and dismissal. Only layout fractions and
 * the size preset survive a session. All entry points run on the main thread.
 */
class FloatingPanel(
    context: Context,
    private val onOpen: () -> Unit,
    private val onStop: () -> Unit,
    private val onContinue: () -> Unit
) {
    private val app = context.applicationContext
    private val display = checkNotNull(app.getSystemService(DisplayManager::class.java)
        .getDisplay(Display.DEFAULT_DISPLAY))
    private val ui = app.createDisplayContext(display).createWindowContext(Window.TYPE_APPLICATION_OVERLAY, null)
    private val windows = ui.getSystemService(WindowManager::class.java)
    private val prefs = app.getSharedPreferences("panel_position", Context.MODE_PRIVATE)
    private val bars = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
    private val amber = 0xFFFFC169.toInt()
    private val white = 0xFFFFFBF6.toInt()
    private val soft = 0xFFCCC3BC.toInt()
    private val selected = 0xFF483423.toInt()
    private var state = UiState()
    private var held: Caption? = null
    private var selectedWord: Word? = null
    private var gripLabel: TextView? = null
    private var scroll: ScrollView? = null
    private var backToLive: View? = null
    private var attached = false
    private var unlockAttached = false
    private var collapsed = false
    private var options = false
    private var locked = false
    private var faded = false
    private var posture = ""
    private var x = .5f
    private var y = .95f
    private var preset = 1
    private val params = window("Lantern captions")
    private val keyParams = window("Unlock Lantern")
    private val resize = Runnable {
        if (attached) {
            // A display or its special access can disappear between callbacks.
            try { refresh() } catch (_: RuntimeException) { close() }
        }
    }
    private val panel = object : LinearLayout(ui) {
        override fun onConfigurationChanged(newConfig: Configuration) {
            super.onConfigurationChanged(newConfig)
            removeCallbacks(resize)
            post(resize)
        }
    }.apply {
        orientation = LinearLayout.VERTICAL
        isSaveEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        clipToOutline = true
        setOnApplyWindowInsetsListener { _, insets ->
            if (attached) place()
            insets
        }
    }
    private val unlock = action("Unlock", "Unlock captions") {
        locked = false
        refresh()
    }.apply { background = rounded(selected) }

    private fun window(name: String) = Window(Window.TYPE_APPLICATION_OVERLAY,
        Window.FLAG_NOT_FOCUSABLE or Window.FLAG_NOT_TOUCH_MODAL or Window.FLAG_SECURE,
        PixelFormat.TRANSLUCENT).apply {
        title = name
        gravity = Gravity.TOP or Gravity.LEFT
        setFitInsetsTypes(bars)
        setFitInsetsIgnoringVisibility(true)
    }

    fun show(state: UiState) {
        if (!state.active || !state.floating) return close()
        val change = this.state.panelChange(state, held, collapsed, options)
        this.state = state
        // Hidden panels still have to release a selection as it leaves the three-line ring.
        if (held != null && state.lines.none { it === held }) {
            held = null
            selectedWord = null
        }
        if (change == PanelChange.KEEP) {
            updateBackToLive()
            return
        }
        if (change == PanelChange.BODY) {
            // Keep the drag handle and Stop button attached during a live update.
            val line = held ?: state.lines.lastOrNull()
            gripLabel?.text = language(line)
            replaceBody(line)
            return
        }
        if (state.checkIn != null) {
            collapsed = false
            options = false
            locked = false
            faded = false
        }
        refresh()
        if (!attached) {
            windows.addView(panel, params)
            attached = true
        }
    }

    fun close() {
        panel.removeCallbacks(resize)
        if (unlockAttached) {
            unlockAttached = false
            runCatching { windows.removeViewImmediate(unlock) }
        }
        if (attached) {
            attached = false
            runCatching { windows.removeViewImmediate(panel) }
        }
        clearViews()
        held = null
        selectedWord = null
        state = UiState()
        locked = false
        collapsed = false
        options = false
        faded = false
    }

    private fun clearViews() {
        panel.removeAllViews()
        gripLabel = null
        scroll = null
        backToLive = null
    }

    private fun refresh() {
        if (!state.active) return
        val line = held ?: state.lines.lastOrNull()
        clearViews()
        panel.background = rounded(if (faded) 0xC41A1918.toInt() else 0xF71E1C1B.toInt())
        if (!locked) panel.addView(toolbar(line), -1, dp(42))
        if (options) panel.addView(settings(), -1, dp(40))
        if (!collapsed) replaceBody(line)
        place()
    }

    private fun replaceBody(line: Caption?) {
        scroll?.let { panel.removeView(it) }
        backToLive = null
        val viewport = ScrollView(ui).apply {
            isFillViewport = true
            val body = LinearLayout(ui).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(4), dp(10), dp(6))
            }
            when {
                state.checkIn != null -> {
                    body.addView(label(checkNotNull(state.checkIn).title, 16, white, true))
                    body.addView(label("Stops in one minute", 13, soft))
                    body.addView(action("Keep listening") { onContinue() }.apply {
                        background = rounded(selected)
                    }, -1, dp(44))
                }
                state.error != null -> body.addView(label(state.error.orEmpty(), 15, amber))
                line == null -> body.addView(label(state.status.ifBlank { "Listening…" }, 15, soft))
                else -> {
                    if (state.status.isNotBlank() && !state.status.startsWith("Listening")) {
                        body.addView(label(state.status, 13, amber))
                    }
                    caption(body, line)
                }
            }
            addView(body, -1, -2)
        }
        scroll = viewport
        panel.addView(viewport, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun language(line: Caption?) = when {
        state.mic -> "Mic"
        line?.language == "zh" -> "Mandarin"
        line?.language == "ko" -> "Korean"
        line?.language == "en" -> "English"
        else -> "Lantern"
    }

    private fun toolbar(line: Caption?): View {
        val grip = action(if (collapsed) "Lantern" else language(line), "Move captions to top or bottom") {
            y = if (y < .5f) 1f else 0f
            save()
            place()
        }.apply {
            val icon = ui.getDrawable(R.drawable.lantern)
            icon?.setBounds(0, 0, dp(21), dp(21))
            setCompoundDrawables(icon, null, null, null)
            compoundDrawablePadding = dp(5)
            setPadding(dp(9), 0, dp(4), 0)
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(soft)
            setOnTouchListener(Move())
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        gripLabel = grip
        return LinearLayout(ui).apply {
            addView(grip, LinearLayout.LayoutParams(0, -1, 1f))
            if (state.checkIn == null) {
                if (!collapsed) {
                    addView(action("•••", "Panel options") {
                        options = !options
                        refresh()
                    }, dp(40), -1)
                    addView(action("↗", "Open Lantern", 21) { onOpen() }, dp(40), -1)
                }
                addView(action(if (collapsed) "+" else "−",
                    if (collapsed) "Expand captions" else "Minimise captions", 22) {
                    collapsed = !collapsed
                    options = false
                    refresh()
                }, dp(40), -1)
            }
            addView(action("■", "Stop listening", 18) { onStop() }, dp(42), -1)
        }
    }

    private fun settings(): View = LinearLayout(ui).apply {
        fun item(title: String, perform: () -> Unit) {
            addView(action(title) {
                perform()
                options = false
                refresh()
            }, LinearLayout.LayoutParams(0, -1, 1f))
        }
        item("Size") { preset = (preset + 1) % 3; save() }
        item(if (faded) "Solid" else "Fade") { faded = !faded }
        item("Lock") { locked = true }
        if (state.lines.size > 1) {
            val i = state.lines.indexOfFirst { it === held }
            item(if (i == 0) "Live" else "Back") {
                held = state.lines.getOrNull(if (i < 0) state.lines.lastIndex - 1 else i - 1)
                selectedWord = null
            }
        }
    }

    private fun caption(body: LinearLayout, line: Caption) {
        val detail = label("", 14, amber).apply { visibility = View.GONE }
        val wrap = WordWrap(ui)
        var focused: View? = null
        for (word in line.words) {
            if (word.han.isBlank()) continue
            val chip = LinearLayout(ui).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(5), dp(2), dp(5), dp(2))
                addView(label(word.pinyin, 15, amber))
                addView(label(word.han, 22, white))
            }
            fun highlight() {
                selectedWord = word
                focused?.background = null
                focused = chip
                chip.background = rounded(selected)
                detail.text = ui.getString(R.string.definition, word.han, word.meaning)
                detail.visibility = View.VISIBLE
                // After a resize, wait for the scroll container to lay out the definition.
                detail.doOnLayout { view ->
                    view.post {
                        if (view.isAttachedToWindow) {
                            view.requestRectangleOnScreen(android.graphics.Rect(0, 0, view.width, view.height))
                        }
                    }
                }
            }
            if (selectedWord === word) highlight()
            if (word.meaning.isNotBlank()) chip.setOnClickListener {
                if (!chip.isAttachedToWindow) return@setOnClickListener
                held = line
                highlight()
            }
            wrap.addView(chip, -2, -2)
        }
        if (wrap.isEmpty()) body.addView(label(line.chinese, 22, white))
        else body.addView(wrap, -1, -2)
        if (line.english.isNotBlank()) body.addView(label(line.english, 16, white))
        body.addView(detail)
        val resume = action("Back to live") {
            held = null
            selectedWord = null
            refresh()
        }
        backToLive = resume
        updateBackToLive()
        body.addView(resume, -1, dp(40))
    }

    private fun updateBackToLive() {
        backToLive?.visibility = if (held != null && held !== state.lines.lastOrNull()) View.VISIBLE else View.GONE
    }

    private fun dp(value: Int) = (value * ui.resources.displayMetrics.density).roundToInt()
    private fun rounded(fill: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(16).toFloat()
    }

    private fun label(value: String, sp: Int, color: Int, medium: Boolean = false) = TextView(ui).apply {
        text = value
        textSize = sp.toFloat()
        setTextColor(color)
        gravity = Gravity.CENTER
        includeFontPadding = false
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun action(text: String, description: String = text, size: Int = 14, onClick: () -> Unit) =
        label(text, size, amber, true).apply {
            contentDescription = description
            setOnClickListener { onClick() }
        }

    private var xRange = 0
    private var yRange = 0

    /** Recompute from the usable window, including after a cover/inner-screen switch. */
    private fun place() {
        val metrics = windows.currentWindowMetrics
        val inset = metrics.windowInsets.getInsetsIgnoringVisibility(bars)
        val gap = dp(8)
        val w = (metrics.bounds.width() - inset.left - inset.right - gap * 2).coerceAtLeast(1)
        val h = (metrics.bounds.height() - inset.top - inset.bottom - gap * 2).coerceAtLeast(1)
        val key = (if (w >= dp(560) && h >= dp(560)) "inner" else "cover") +
            if (w > h) "_landscape" else "_portrait"
        if (key != posture) {
            posture = key
            x = prefs.getFloat(key + "_x", .5f)
            y = prefs.getFloat(key + "_y", .95f)
            preset = prefs.getInt(key + "_size", 1).coerceIn(0, 2)
        }
        val width = minOf(w, when {
            collapsed -> dp(198)
            state.checkIn != null -> dp(340)
            else -> max(dp(270), (w * listOf(.6f, .8f, 1f)[preset]).roundToInt())
        })
        val height = minOf(h, when {
            collapsed -> dp(42)
            state.checkIn != null -> dp(158)
            else -> dp(listOf(128, 166, 244)[preset] + (if (options) 40 else 0) - (if (locked) 42 else 0))
        })
        xRange = w - width
        yRange = h - height
        val left = gap + (xRange * x).roundToInt()
        val top = gap + (yRange * y).roundToInt()
        // Android 12+ limits opacity for touches sent through third-party windows.
        // Keep the small unlock target in a separate, independently touchable window.
        val alpha = if (!locked) 1f else if (Build.VERSION.SDK_INT >= 31)
            minOf(.75f, ui.getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch)
        else .75f
        val flags = if (locked) params.flags or Window.FLAG_NOT_TOUCHABLE
            else params.flags and Window.FLAG_NOT_TOUCHABLE.inv()
        val changed = flags != params.flags || alpha != params.alpha
        params.flags = flags
        params.alpha = alpha
        if (!locked && unlockAttached) {
            unlockAttached = false
            windows.removeViewImmediate(unlock)
        }
        setBounds(params, panel, attached, left, top, width, height, changed)
        if (locked && attached) {
            val keyHeight = minOf(h, dp(42))
            val keyWidth = minOf(w, dp(84))
            val keyTop = if (top >= keyHeight + gap) top - keyHeight else minOf(top + height, h + gap - keyHeight)
            setBounds(keyParams, unlock, unlockAttached, left + width - keyWidth, keyTop, keyWidth, keyHeight)
            if (!unlockAttached) {
                windows.addView(unlock, keyParams)
                unlockAttached = true
            }
        }
    }

    private fun setBounds(window: Window, view: View, added: Boolean,
        left: Int, top: Int, w: Int, h: Int, force: Boolean = false) {
        if (!force && window.x == left && window.y == top && window.width == w && window.height == h) return
        window.x = left
        window.y = top
        window.width = w
        window.height = h
        if (added) windows.updateViewLayout(view, window)
    }

    private fun save() {
        prefs.edit {
            putFloat(posture + "_x", x)
            putFloat(posture + "_y", y)
            putInt(posture + "_size", preset)
        }
    }

    private inner class Move : View.OnTouchListener {
        private val threshold = ViewConfiguration.get(ui).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startX = 0f
        private var startY = 0f
        private var dragged = false

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = x
                    startY = y
                    dragged = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragged && dx * dx + dy * dy < threshold * threshold) return true
                    dragged = true
                    if (xRange > 0) x = (startX + dx / xRange).coerceIn(0f, 1f)
                    if (yRange > 0) y = (startY + dy / yRange).coerceIn(0f, 1f)
                    place()
                }
                MotionEvent.ACTION_UP -> if (dragged) save() else view.performClick()
            }
            return true
        }
    }
}

/** Measure the whole word together so a line break cannot separate pinyin and hanzi. */
private class WordWrap(context: Context) : ViewGroup(context) {
    private data class Row(val first: Int, val end: Int, val width: Int, val height: Int)
    private val rows = mutableListOf<Row>()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        rows.clear()
        var first = 0
        var rowWidth = 0
        var rowHeight = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (i > first && rowWidth + child.measuredWidth > width) {
                rows += Row(first, i, rowWidth, rowHeight)
                first = i
                rowWidth = 0
                rowHeight = 0
            }
            rowWidth += child.measuredWidth
            rowHeight = max(rowHeight, child.measuredHeight)
        }
        if (childCount > first) rows += Row(first, childCount, rowWidth, rowHeight)
        setMeasuredDimension(width, resolveSize(rows.sumOf { it.height }, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var top = 0
        for (row in rows) {
            var left = (width - row.width) / 2
            for (i in row.first until row.end) {
                val child = getChildAt(i)
                child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
                left += child.measuredWidth
            }
            top += row.height
        }
    }
}
