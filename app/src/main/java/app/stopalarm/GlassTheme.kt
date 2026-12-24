package app.stopalarm

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.WindowInsetsController
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import kotlin.math.cos
import kotlin.math.sin

/** One saved black-and-orange appearance for the trip, map, and alarm surfaces. */
internal class GlassTheme private constructor(val light: Boolean) {
    val text get() = color(0xFFF8F6F2, 0xFF191715)
    val subtle get() = color(0xFFBBB4AA, 0xFF665E57)
    val accent get() = color(0xFFFF9F43, 0xFFB74A00)
    val error get() = color(0xFFFF9C9C, 0xFFAD1F2D)
    val bg get() = color(0xFF0F0F0E, 0xFFF8F4EF)
    val surface get() = color(0xFF1B1A18, 0xFFFFFFFF)
    val fieldSurface get() = color(0xFF121210, 0xFFF7F3EE)
    val border get() = color(0xFF34312E, 0xFFE5DED6)
    val orange get() = 0xFFFF8B25.toInt()
    val onOrange get() = 0xFF201105.toInt()
    val activeSurface get() = color(0xFF412813, 0xFFFFE6D1)
    fun color(dark: Long, light: Long) = (if (this.light) light else dark).toInt()

    fun backdrop() = GradientDrawable().apply { setColor(bg) }

    fun glass(dpRadius: Int, stroke: Int, top: Int, bottom: Int) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(top, bottom)).apply {
            cornerRadius = dpRadius.toFloat()
            if (stroke > 0) setStroke(stroke, border)
        }

    fun panel(radius: Int, stroke: Int = 0) = glass(radius, stroke, surface, surface)
    fun input(radius: Int, stroke: Int) = glass(radius, stroke, fieldSurface, fieldSurface)
    fun hero(radius: Int) = glass(radius, 0, 0xFFFFAA50.toInt(), 0xFFFF7625.toInt())

    fun button(radius: Int, stroke: Int, primary: Boolean): Drawable {
        val normal = if (primary) hero(radius) else panel(radius, stroke)
        val disabled = glass(radius, stroke, fieldSurface, fieldSurface)
        return StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), disabled)
            addState(intArrayOf(), RippleDrawable(
                ColorStateList.valueOf(color(0x33FFFFFF, 0x20191512)), normal, null))
        }
    }
    fun buttonText(primary: Boolean) = ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
        intArrayOf(subtle, if (primary) onOrange else text)
    )

    private fun themedTitle(value: String) = SpannableString(value).apply {
        setSpan(ForegroundColorSpan(this@GlassTheme.text), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    fun styleDialog(activity: Activity, dialog: AlertDialog, destructive: Boolean = false) {
        fun dp(value: Int) = (value * activity.resources.displayMetrics.density + .5f).toInt()
        dialog.window?.setBackgroundDrawable(InsetDrawable(panel(dp(24), dp(1)), dp(8)))
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
            isAllCaps = false
            setTextColor(this@GlassTheme.accent)
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
            isAllCaps = false
            setTextColor(if (destructive) this@GlassTheme.error else this@GlassTheme.accent)
        }
    }

    fun confirmClear(activity: Activity, title: String, onClear: () -> Unit) {
        val dialog = AlertDialog.Builder(activity)
            .setTitle(themedTitle(title))
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ -> onClear() }
            .show()
        styleDialog(activity, dialog, true)
    }

    fun applyNative(activity: Activity) {
        activity.setTheme(if (light) android.R.style.Theme_Material_Light_NoActionBar else android.R.style.Theme_Material_NoActionBar)
    }

    @Suppress("DEPRECATION")
    fun applyBars(activity: Activity, content: View) {
        val window = activity.window
        window.statusBarColor = bg
        window.navigationBarColor = bg
        content.post {
            if (Build.VERSION.SDK_INT >= 30) {
                val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                content.windowInsetsController?.setSystemBarsAppearance(if (light) mask else 0, mask)
            } else {
                val mask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                val current = window.decorView.systemUiVisibility
                window.decorView.systemUiVisibility = (current and mask.inv()) or if (light) mask else 0
            }
        }
    }

    fun switchButton(context: Context, dp: (Int) -> Int, onClick: () -> Unit): View =
        ThemeSwitch(context, dp, onClick)

    /** A compact animated day/night switch; saved mode survives recreation and restart. */
    private inner class ThemeSwitch(
        context: Context,
        val dp: (Int) -> Int,
        val toggle: () -> Unit
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var position = if (light) 0f else 1f
        private var moving = false
        private var animation: ValueAnimator? = null

        init {
            contentDescription = if (light) "Switch to dark theme" else "Switch to light theme"
            if (Build.VERSION.SDK_INT >= 26) tooltipText = contentDescription
            isClickable = true
            isFocusable = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        }

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className = "android.widget.Switch"
            info.isCheckable = true
            info.isChecked = !light
        }

        override fun performClick(): Boolean {
            super.performClick()
            if (moving) return true
            moving = true
            animation = ValueAnimator.ofFloat(position, 1f - position).apply {
                duration = 230
                interpolator = DecelerateInterpolator()
                addUpdateListener { position = it.animatedValue as Float; invalidate() }
                addListener(object : AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: Animator) { cancelled = true }
                    override fun onAnimationEnd(animation: Animator) {
                        if (!cancelled) toggle()
                        moving = false
                    }
                })
                start()
            }
            return true
        }

        override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { isPressed = true; return true }
                android.view.MotionEvent.ACTION_UP -> { isPressed = false; performClick(); return true }
                android.view.MotionEvent.ACTION_CANCEL -> { isPressed = false; return true }
            }
            return super.onTouchEvent(event)
        }
        override fun onDetachedFromWindow() {
            animation?.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(c: Canvas) {
            val trackHeight = dp(34).toFloat()
            val trackY = (height - trackHeight) / 2
            val left = dp(4).toFloat()
            val right = width - left
            val r = trackHeight / 2f
            paint.style = Paint.Style.FILL
            paint.color = color(0xFF2A2825, 0xFFECE4DA)
            c.drawRoundRect(left, trackY, right, trackY + trackHeight, r, r, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(1).toFloat()
            paint.color = border
            c.drawRoundRect(left, trackY, right, trackY + trackHeight, r, r, paint)
            paint.style = Paint.Style.FILL
            val cy = height / 2f
            val leftX = left + r
            val rightX = right - r
            paint.color = subtle
            sun(c, leftX, cy, dp(7).toFloat(), subtle)
            moon(c, rightX, cy, dp(8).toFloat(), subtle)
            val cx = leftX + (rightX - leftX) * position
            paint.color = orange
            c.drawCircle(cx, cy, r - dp(3), paint)
            if (position < .5f) sun(c, cx, cy, dp(7).toFloat(), onOrange)
            else moon(c, cx, cy, dp(8).toFloat(), onOrange)
            if (isFocused) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(2).toFloat()
                paint.color = accent
                c.drawRoundRect(left, trackY, right, trackY + trackHeight, r, r, paint)
                paint.style = Paint.Style.FILL
            }
        }

        private fun sun(c: Canvas, x: Float, y: Float, r: Float, ink: Int) {
            paint.style = Paint.Style.FILL
            paint.color = ink
            c.drawCircle(x, y, r * .45f, paint)
            paint.strokeWidth = dp(1).toFloat()
            paint.strokeCap = Paint.Cap.ROUND
            for (i in 0 until 8) {
                val a = i * Math.PI / 4
                val dx = cos(a).toFloat(); val dy = sin(a).toFloat()
                c.drawLine(x+dx*r*.68f, y+dy*r*.68f, x+dx*r, y+dy*r, paint)
            }
        }

        private fun moon(c: Canvas, x: Float, y: Float, r: Float, ink: Int) {
            val p = Path().apply {
                moveTo(x + r*.18f, y-r)
                cubicTo(x-r*.7f,y-r*1.12f,x-r*1.15f,y-r*.22f,x-r*.82f,y+r*.48f)
                cubicTo(x-r*.35f,y+r*1.16f,x+r*.65f,y+r*.99f,x+r,y+r*.25f)
                cubicTo(x-r*.04f,y+r*.55f,x-r*.47f,y-r*.32f,x+r*.18f,y-r)
                close()
            }
            paint.style = Paint.Style.FILL
            paint.color = ink
            c.drawPath(p, paint)
        }
    }

    companion object {
        private const val KEY = "light_theme"
        private fun prefs(context: Context) = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        fun read(context: Context) = GlassTheme(prefs(context).getBoolean(KEY, false))
        fun save(context: Context, light: Boolean) { prefs(context).edit().putBoolean(KEY, light).apply() }
    }
}
