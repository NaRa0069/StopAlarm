package app.stopalarm

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class AlarmActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val watch = object : Runnable {
        override fun run() {
            if (!TripService.status.ringing) finish() else handler.postDelayed(this, 500)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        val palette = GlassTheme.read(this)
        palette.applyNative(this)
        super.onCreate(savedInstanceState)
        if (!TripService.status.ringing) { finish(); return }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val padding = (24 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        content.background = palette.backdrop()
        content.addView(TextView(this).apply {
            setTextColor(palette.text)
            text = "Your stop is near"
            gravity = Gravity.CENTER
            textSize = 30f
        })
        content.addView(Button(this).apply {
            text = "Silence alarm"
            isAllCaps = false
            setOnClickListener {
                if (TripService.status.ringing) startService(
                    Intent(this@AlarmActivity, TripService::class.java).setAction(TripService.ACTION_SILENCE))
                finish()
            }
        })
        setContentView(content)
        palette.applyBars(this, content)
    }
    override fun onStart() { super.onStart(); handler.post(watch) }
    override fun onStop() { handler.removeCallbacks(watch); super.onStop() }
}
