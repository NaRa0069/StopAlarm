package app.stopalarm

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.WindowInsetsController
import android.widget.ImageButton
import kotlin.math.cos
import kotlin.math.sin

/** The selected appearance is shared by the app's screens, not by the GPS service. */
internal class GlassTheme private constructor(val light: Boolean) {
    val text get() = color(0xFFF7FAFF, 0xFF132C43)
    val subtle get() = color(0xFFC3D5E7, 0xFF354F68)
    val accent get() = color(0xFFA2E9DF, 0xFF09635F)
    val error get() = color(0xFFFFBDAC, 0xFF9C291B)
    private val bg get() = color(0xFF0F1828, 0xFFE2EEF8)
    fun color(dark: Long, light: Long) = (if (this.light) light else dark).toInt()

    fun backdrop() = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(color(0xFF141E32, 0xFFFFF6E9), color(0xFF263F59, 0xFFD5EAF7), color(0xFF131B2B, 0xFFE8F5F1))
    )

    fun glass(dpRadius: Int, stroke: Int, top: Int, bottom: Int) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(top, bottom)).apply {
            cornerRadius = dpRadius.toFloat()
            setStroke(stroke, color(0x3EDBEAFE, 0xAFFFFFFF))
        }

    fun confirmClear(activity: Activity, title: String, onClear: () -> Unit) {
        fun dp(value: Int) = (value * activity.resources.displayMetrics.density + .5f).toInt()
        val themedTitle = SpannableString(title).apply {
            setSpan(ForegroundColorSpan(this@GlassTheme.text), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(themedTitle)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ -> onClear() }
            .create()
        dialog.window?.setBackgroundDrawable(
            InsetDrawable(
                glass(dp(28), dp(1), color(0xFF2A4056, 0xFFFFFEFA), color(0xFF17263B, 0xFFE1EEF7)),
                dp(8)
            )
        )
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).apply {
            isAllCaps = false
            setTextColor(this@GlassTheme.accent)
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            isAllCaps = false
            setTextColor(this@GlassTheme.error)
        }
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

    fun switchButton(context: Context, dp: (Int) -> Int, onClick: () -> Unit) = ImageButton(context).apply {
        contentDescription = if (light) "Switch to dark theme" else "Switch to light theme"
        if (Build.VERSION.SDK_INT >= 28) tooltipText = contentDescription
        background = RippleDrawable(
            ColorStateList.valueOf(color(0x5097E3FF, 0x30126378)),
            glass(dp(24), dp(1), color(0x8C4B7188, 0xF2FFFFFF), color(0xB024384F, 0xD2DCEEF8)),
            null
        )
        backgroundTintList = null
        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        setPadding(dp(12), dp(12), dp(12), dp(12))
        setImageDrawable(object : Drawable() {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
            override fun draw(canvas: Canvas) {
                val size = minOf(bounds.width(), bounds.height()) / 24f
                canvas.save()
                canvas.translate(bounds.exactCenterX(), bounds.exactCenterY())
                canvas.scale(size, size)
                if (light) {
                    // Crescent outline: the next mode is dark.
                    val path = android.graphics.Path().apply {
                        moveTo(2f, -9f)
                        cubicTo(-4f, -10f, -10f, -5f, -9f, 2f)
                        cubicTo(-8f, 10f, 4f, 13f, 9f, 4f)
                        cubicTo(2f, 6f, -4f, -2f, 2f, -9f)
                        close()
                    }
                    canvas.drawPath(path, paint)
                } else {
                    canvas.drawCircle(0f, 0f, 4.7f, paint)
                    paint.strokeWidth = 1.8f
                    paint.strokeCap = Paint.Cap.ROUND
                    for (i in 0 until 8) {
                        val angle = i * Math.PI / 4
                        val x = cos(angle).toFloat()
                        val y = sin(angle).toFloat()
                        canvas.drawLine(x*7.4f, y*7.4f, x*10f, y*10f, paint)
                    }
                }
                canvas.restore()
            }
            override fun getIntrinsicWidth() = dp(24)
            override fun getIntrinsicHeight() = dp(24)
            override fun setAlpha(alpha: Int) { paint.alpha = alpha }
            override fun setColorFilter(filter: android.graphics.ColorFilter?) { paint.colorFilter = filter }
            @Suppress("DEPRECATION")
            override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        })
        setOnClickListener { onClick() }
    }

    companion object {
        private const val KEY = "light_theme"
        private fun prefs(context: Context) = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        fun read(context: Context) = GlassTheme(prefs(context).getBoolean(KEY, false))
        fun save(context: Context, light: Boolean) { prefs(context).edit().putBoolean(KEY, light).apply() }
    }
}
