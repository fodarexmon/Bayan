package com.bayan.dictionary.popup

import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.*
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.widget.doAfterTextChanged
import com.bayan.dictionary.R
import com.bayan.dictionary.app
import com.bayan.dictionary.data.localized
import com.bayan.dictionary.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.abs

const val CHANNEL = "quick"
private fun channel(c: Context) = NotificationManagerCompat.from(c).createNotificationChannel(
    androidx.core.app.NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW).setName(localized(c).getString(R.string.channel)).build())
private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

/** The optional notification that opens the quick window. */
object Pin {
    @SuppressLint("MissingPermission")
    fun show(c: Context) {
        channel(c); val l = localized(c)
        val n = NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_stat).setContentTitle(l.getString(R.string.pin_title)).setContentText(l.getString(R.string.pin_text))
            .setOngoing(true).setSilent(true).setPriority(NotificationCompat.PRIORITY_LOW).setColor(0xFF7C3AED.toInt())
            .setContentIntent(PendingIntent.getActivity(c, 1, Intent(c, PopupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), FLAGS)).build()
        if (NotificationManagerCompat.from(c).areNotificationsEnabled()) NotificationManagerCompat.from(c).notify(1, n)
    }
    fun hide(c: Context) = NotificationManagerCompat.from(c).cancel(1)
}

/** A bubble over other apps that opens into a small window which can be moved and resized. */
class FloatingService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var ui: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var bubble: View? = null
    private var panel: View? = null
    private var results: ResultView? = null
    private lateinit var input: EditText
    private lateinit var bubbleAt: WindowManager.LayoutParams
    private lateinit var panelAt: WindowManager.LayoutParams
    private var job: Job? = null
    private var checkClip = false
    private val dp get() = resources.displayMetrics.density
    private val dark get() = when (app.settings.state.value.theme) { "dark" -> true; "light" -> false
        else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES }

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == "stop" || !android.provider.Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        ui = localized(ContextThemeWrapper(this, R.style.Theme_Bayan)); wm = getSystemService(WINDOW_SERVICE) as WindowManager
        channel(this)
        val n = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat).setContentTitle(ui.getString(R.string.float_on)).setOngoing(true).setSilent(true)
            .setContentIntent(PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), FLAGS))
            .addAction(0, ui.getString(R.string.stop), PendingIntent.getService(this, 3, Intent(this, FloatingService::class.java).setAction("stop"), FLAGS)).build()
        ServiceCompat.startForeground(this, 2, n, if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        if (!android.provider.Settings.canDrawOverlays(this)) { stopSelf(); return }
        running.value = true
        val m = resources.displayMetrics
        bubbleAt = params((58 * dp).toInt(), (58 * dp).toInt(), false).apply { x = m.widthPixels - (66 * dp).toInt(); y = m.heightPixels / 3 }
        panelAt = params((m.widthPixels * .9f).toInt().coerceAtMost((460 * dp).toInt()), (m.heightPixels * .5f).toInt(), true).apply { x = (m.widthPixels - width) / 2; y = m.heightPixels / 6 }
        showBubble()
    }

    private fun params(w: Int, h: Int, focus: Boolean) = WindowManager.LayoutParams(w, h,
        @Suppress("DEPRECATION") if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
        (if (focus) WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.LEFT }

    @SuppressLint("ClickableViewAccessibility")
    private fun drag(handle: View, moved: () -> View?, at: WindowManager.LayoutParams, resize: Boolean = false, click: () -> Unit = {}) {
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var dragging = false
        handle.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = if (resize) at.width else at.x; oy = if (resize) at.height else at.y; dragging = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt()
                    if (dragging || abs(dx) + abs(dy) > 10 * dp) {
                        dragging = true; val m = resources.displayMetrics
                        if (resize) { at.width = (ox + dx).coerceIn((230 * dp).toInt(), m.widthPixels); at.height = (oy + dy).coerceIn((190 * dp).toInt(), m.heightPixels) }
                        else { at.x = (ox + dx).coerceIn(-at.width / 2, m.widthPixels - at.width / 2); at.y = (oy + dy).coerceIn(0, m.heightPixels - (50 * dp).toInt()) }
                        moved()?.let { wm.updateViewLayout(it, at) }
                    }
                }
                MotionEvent.ACTION_UP -> if (!dragging) { v.performClick(); click() }
            }
            true
        }
    }

    private fun showBubble() {
        panel?.let { wm.removeView(it) }; panel = null; results?.destroy(); results = null; job?.cancel()
        val v = ImageView(ui).apply { setImageResource(R.drawable.ic_legacy); contentDescription = ui.getString(R.string.search); elevation = 8 * dp }
        drag(v, { bubble }, bubbleAt) { showPanel() }
        wm.addView(v, bubbleAt); bubble = v
    }

    private fun button(icon: Int, label: Int, tint: Int, f: () -> Unit) = ImageButton(ui).apply {
        setImageResource(icon); background = null; contentDescription = ui.getString(label); imageTintList = ColorStateList.valueOf(tint); setOnClickListener { f() }
        layoutParams = LinearLayout.LayoutParams((40 * dp).toInt(), (48 * dp).toInt())
    }

    private fun showPanel() {
        bubble?.let { wm.removeView(it) }; bubble = null
        val pal = PALETTES[app.settings.state.value.palette.coerceIn(PALETTES.indices)]
        val bg = if (dark) 0xFF12101C.toInt() else 0xFFF5F3FB.toInt()
        // A frame that notices when the window gets the focus: only then may it read the clipboard.
        val frame = object : FrameLayout(ui) {
            override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (has && checkClip) { checkClip = false; clipWord(this@FloatingService).takeIf { it.isNotEmpty() }?.let { input.setText(it) } } }
            override fun dispatchKeyEvent(e: KeyEvent): Boolean { if (e.keyCode == KeyEvent.KEYCODE_BACK) { if (e.action == KeyEvent.ACTION_UP) showBubble(); return true }; return super.dispatchKeyEvent(e) }
            @SuppressLint("ClickableViewAccessibility") override fun onTouchEvent(e: MotionEvent): Boolean { if (e.action == MotionEvent.ACTION_OUTSIDE) focusable(false); return super.onTouchEvent(e) }
            override fun onInterceptTouchEvent(e: MotionEvent): Boolean { if (e.actionMasked == MotionEvent.ACTION_DOWN) focusable(true); return false }
        }.apply {
            background = GradientDrawable().apply { cornerRadius = 20 * dp; setColor(bg); setStroke((1.5f * dp).toInt(), pal.start) }; clipToOutline = true; elevation = 12 * dp
        }
        val col = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL }
        val bar = LinearLayout(ui).apply { gravity = Gravity.CENTER_VERTICAL; background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(pal.start, pal.middle, pal.end)) }
        val grip = TextView(ui).apply { text = "⠿"; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams((40 * dp).toInt(), (48 * dp).toInt()) }
        drag(grip, { panel }, panelAt)
        input = EditText(ui).apply {
            setTextColor(Color.WHITE); setHintTextColor(0xCCFFFFFF.toInt()); hint = ui.getString(R.string.search); textSize = 17f; background = null; isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI; setSelectAllOnFocus(true)
            layoutParams = LinearLayout.LayoutParams(0, (48 * dp).toInt(), 1f)
            doAfterTextChanged { find(it.toString()) }
            setOnEditorActionListener { v, _, _ -> (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0); true }
        }
        bar.addView(grip); bar.addView(input)
        bar.addView(button(R.drawable.ic_speak, R.string.listen, Color.WHITE) { app.speaker.say(input.text.toString()) })
        bar.addView(button(R.drawable.ic_expand, R.string.open_app, Color.WHITE) { startActivity(Intent(this, MainActivity::class.java).putExtra("word", input.text.toString()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); showBubble() })
        bar.addView(button(R.drawable.ic_minus, R.string.minimise, Color.WHITE) { showBubble() })
        bar.addView(button(R.drawable.ic_close, R.string.close, Color.WHITE) { stopSelf() })
        val web = ResultView(ui).apply { onWord = { input.setText(it) }; layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f) }
        col.addView(bar); col.addView(web); frame.addView(col)
        val corner = TextView(ui).apply { text = "◢"; textSize = 20f; setTextColor(pal.start); gravity = Gravity.BOTTOM or Gravity.RIGHT; setPadding(0, 0, (5 * dp).toInt(), (3 * dp).toInt()) }
        drag(corner, { panel }, panelAt, resize = true)
        frame.addView(corner, FrameLayout.LayoutParams((44 * dp).toInt(), (44 * dp).toInt(), Gravity.BOTTOM or Gravity.RIGHT))
        results = web; checkClip = app.settings.state.value.clipboard
        focusable(true, false)
        wm.addView(frame, panelAt); panel = frame
    }

    /** Gives the keyboard back to the app underneath when it is touched. */
    private fun focusable(on: Boolean, apply: Boolean = true) {
        val f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE; val old = panelAt.flags
        panelAt.flags = if (on) old and f.inv() else old or f
        if (apply && old != panelAt.flags) panel?.let { wm.updateViewLayout(it, panelAt) }
    }

    private fun find(q: String) {
        job?.cancel(); val w = q.trim(); if (w.isEmpty()) return
        job = scope.launch {
            delay(250); val d = dark
            val found = withContext(Dispatchers.Default) { lookup(this@FloatingService, w, null, d, true) }
            results?.show(found.html)
            if (found.cards.isNotEmpty() && app.settings.state.value.saveHistory) { delay(1500); withContext(Dispatchers.IO) { app.store.visited(w) } }
        }
    }

    override fun onDestroy() {
        running.value = false; scope.cancel()
        bubble?.let { wm.removeView(it) }; panel?.let { wm.removeView(it) }; results?.destroy()
        super.onDestroy()
    }

    companion object { val running = MutableStateFlow(false) }
}
