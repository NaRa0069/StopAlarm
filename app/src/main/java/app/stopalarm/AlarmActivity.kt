package app.stopalarm

import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.graphics.Typeface

class AlarmActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var detail: TextView
    private lateinit var distance: TextView
    private lateinit var palette: GlassTheme
    private val watch = object : Runnable {
        override fun run() {
            val status = TripService.status
            if (!status.ringing) {
                finish()
                return
            }
            bind(status)
            handler.postDelayed(this, 500)
        }
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        palette = GlassTheme.read(this)
        palette.applyNative(this)
        super.onCreate(savedInstanceState)
        if (!TripService.status.ringing) { finish(); return }
        // Wake the display only for a genuinely ringing stop alarm.
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            background = palette.backdrop()
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(22), dp(22), dp(22))
        }
        scroll.addView(content)
        if (Build.VERSION.SDK_INT >= 30) {
            scroll.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        } else scroll.fitsSystemWindows = true

        fun label(parent: LinearLayout, title: String, size: Float, color: Int, bold: Boolean, margin: Int): TextView =
            TextView(this).apply {
                text = title
                textSize = size
                setTextColor(color)
                gravity = Gravity.CENTER
                if (bold) setTypeface(null, Typeface.BOLD)
                parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(margin) })
            }

        label(content, "STOP ALARM", 13f, palette.accent, true, 18).letterSpacing = .12f
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = palette.panel(dp(28), dp(1))
            setPadding(dp(20), dp(28), dp(20), dp(18))
        }
        content.addView(card, LinearLayout.LayoutParams(-1, -2))
        val icon = AlarmIcon()
        card.addView(icon, LinearLayout.LayoutParams(dp(104), dp(104)).apply { bottomMargin = dp(17) })
        label(card, "WAKE-UP ALERT", 12f, palette.accent, true, 7).letterSpacing = .09f
        label(card, "Your stop is near", 30f, palette.text, true, 10)
        detail = label(card, "", 16f, palette.subtle, false, 6)
        distance = label(card, "", 26f, palette.accent, true, 16)
        label(card, "Get ready to leave at your destination.", 14f, palette.subtle, false, 14)
        card.addView(Button(this).apply {
            text = "Silence alarm"
            isAllCaps = false
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            backgroundTintList = null
            background = palette.button(dp(17), dp(1), true)
            setTextColor(palette.buttonText(true))
            setOnClickListener {
                if (TripService.status.ringing) startService(
                    Intent(this@AlarmActivity, TripService::class.java).setAction(TripService.ACTION_SILENCE))
                finish()
            }
        }, LinearLayout.LayoutParams(-1, dp(58)))
        label(content, "Tracking continues after silencing.", 13f, palette.subtle, false, 16).setPadding(0, dp(13), 0, 0)
        label(content, "A Project by NaRa", 11f, palette.subtle, false, 0)
        setContentView(scroll)
        palette.applyBars(this, scroll)
        bind(TripService.status)
    }

    private fun bind(s: TripService.Status) {
        detail.text = s.title.ifBlank { "Destination" }
        distance.text = s.remaining?.let { formatMeters(it) + " away" } ?: "Arrival approaching"
    }

    private inner class AlarmIcon : View(this@AlarmActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: Canvas) {
            val cx = width / 2f; val cy = height / 2f; val r = minOf(cx,cy)
            paint.style = Paint.Style.FILL
            paint.color = palette.activeSurface
            c.drawCircle(cx, cy, r, paint)
            paint.color = palette.orange
            c.drawCircle(cx, cy, r*.76f, paint)
            paint.color = palette.onOrange
            val bell = Path().apply {
                moveTo(cx-r*.34f,cy+r*.14f)
                cubicTo(cx-r*.23f,cy+r*.02f,cx-r*.28f,cy-r*.22f,cx-r*.15f,cy-r*.32f)
                cubicTo(cx-r*.06f,cy-r*.42f,cx+r*.06f,cy-r*.42f,cx+r*.15f,cy-r*.32f)
                cubicTo(cx+r*.28f,cy-r*.22f,cx+r*.23f,cy+r*.02f,cx+r*.34f,cy+r*.14f)
                close()
            }
            c.drawPath(bell, paint)
            c.drawCircle(cx, cy+r*.25f, r*.073f, paint)
            c.drawCircle(cx, cy-r*.41f, r*.055f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = r*.045f
            c.drawArc(cx-r*.50f,cy-r*.50f,cx+r*.50f,cy+r*.50f,195f,48f,false,paint)
            c.drawArc(cx-r*.50f,cy-r*.50f,cx+r*.50f,cy+r*.50f,297f,48f,false,paint)
            paint.style = Paint.Style.FILL
        }
    }

    override fun onStart() { super.onStart(); if (::detail.isInitialized) handler.post(watch) }
    override fun onStop() { handler.removeCallbacks(watch); super.onStop() }
    override fun onDestroy() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
