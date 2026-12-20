package app.stopalarm

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.Build
import android.os.SystemClock
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

internal class GlassWeatherArt(context: Context, private val palette: GlassTheme) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    var visual = WeatherVisual.UNKNOWN
        set(value) { field = value; invalidate() }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO; isClickable = false }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scale = minOf(width / 400f, height / 185f)
        if (scale <= 0f) return
        canvas.save()
        canvas.translate(width - 400f * scale, (height - 185f * scale) / 2)
        canvas.scale(scale, scale)
        val animate = isShown && windowVisibility == VISIBLE &&
            (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())
        val t = if (animate) (SystemClock.uptimeMillis() % 60_000L) / 1000f else 0f
        val rainy = visual == WeatherVisual.RAIN || visual == WeatherVisual.THUNDER
        val clr = when (visual) {
            WeatherVisual.SUN -> 0xFFFFBE68.toInt()
            WeatherVisual.RAIN, WeatherVisual.THUNDER -> 0xFF75AFFD.toInt()
            WeatherVisual.NIGHT -> 0xFF9498FF.toInt()
            else -> 0xFF80C1CC.toInt()
        }
        p.shader = RadialGradient(334f,78f,113f, intArrayOf((clr and 0xffffff) or 0x60000000, clr and 0xffffff),null,Shader.TileMode.CLAMP)
        canvas.drawCircle(334f,78f,113f,p)
        p.shader = null
        when {
            rainy -> {
                cloud(canvas, 329f, 35f, palette.color(0xA9D2E5FF, 0xE982B6D4))
                for (i in 0..29) {
                    val x = 209f + (i * 47 % 184)
                    val y = ((i * 37 + t * (105f + i%6 * 15)) % 165f)
                    line(canvas,x,y,x-8,y+14,palette.color(0x85A7CEFF, 0xB33A79AA),1.3f)
                }
                umbrella(canvas, 326f, 91f)
                if (visual == WeatherVisual.THUNDER) {
                    shape.reset()
                    shape.moveTo(365f, 44f); shape.lineTo(352f, 65f); shape.lineTo(362f, 65f)
                    shape.lineTo(357f, 80f); shape.lineTo(376f, 58f); shape.lineTo(365f, 58f)
                    shape.close(); p.color=0xFFFFE4A5.toInt(); canvas.drawPath(shape,p)
                }
            }
            visual == WeatherVisual.SUN -> {
                for (i in 0..11) {
                    val a = i * Math.PI / 6 + t * 0.11
                    line(canvas,331f+cos(a).toFloat()*30,76f+sin(a).toFloat()*30,
                        331f+cos(a).toFloat()*43,76f+sin(a).toFloat()*43,palette.color(0xD9FFE0A1, 0xC8A45411),2.3f)
                }
                p.color=palette.color(0xFFFFD18D, 0xFFE59838); canvas.drawCircle(331f,76f,23f,p)
            }
            visual == WeatherVisual.NIGHT -> {
                p.color=palette.color(0xFFDBE1FF, 0xFF5752A6); canvas.drawCircle(331f,72f,24f,p)
                p.color=palette.color(0xFF273054, 0xFFC6D9FA); canvas.drawCircle(342f,63f,21f,p)
                for(i in 0..9) {
                    p.color=(110+(i*12)%120 shl 24) or 0x00DBE1FF
                    canvas.drawCircle(254f+i*37%132,29f+i*67%105,1.5f,p)
                }
            }
            visual == WeatherVisual.CLOUD || visual == WeatherVisual.FOG || visual == WeatherVisual.SNOW -> {
                cloud(canvas, 319f + sin(t * .55f) * 10f, 71f, palette.color(0xD6D0EBFF, 0xDB78ADC8))
                cloud(canvas, 346f - sin(t * .52f) * 8f, 105f, palette.color(0x80A8CCE6, 0x9A6D99BE))
                if (visual == WeatherVisual.SNOW) {
                    for (i in 0..14) {
                        p.color=palette.color(0xCFE1F1FF, 0xCE4C7299)
                        canvas.drawCircle(236f + i*37%151, (i*47 + t*54f)%158f, 2f,p)
                    }
                } else if (visual == WeatherVisual.FOG) {
                    for (i in 0..3) line(canvas,271f+i*7,120f+i*11,372f-i*7,120f+i*11,palette.color(0x7DBEE3F7, 0x99487D9A),2.5f)
                }
            }
            else -> {
                p.color=palette.color(0xCA93D7E4, 0xB04D8DA2); p.style=Paint.Style.STROKE; p.strokeWidth=2f
                canvas.drawCircle(332f,83f,32f,p); canvas.drawCircle(332f,83f,50f,p)
                p.style=Paint.Style.FILL; canvas.drawCircle(332f,83f,7f,p)
                line(canvas,332f,39f,332f,54f,palette.color(0xFFADDEE9, 0xFF427F92),2f)
                line(canvas,332f,111f,332f,126f,palette.color(0xFFADDEE9, 0xFF427F92),2f)
            }
        }
        canvas.restore()
        if (animate && visual != WeatherVisual.UNKNOWN && visual != WeatherVisual.NIGHT) postInvalidateDelayed(42)
    }

    private fun cloud(c: Canvas,x:Float,y:Float,color:Int) {
        p.color=color
        c.drawRoundRect(x-36,y-8,x+39,y+16,12f,12f,p)
        c.drawCircle(x-14,y-6,16f,p); c.drawCircle(x+5,y-12,20f,p); c.drawCircle(x+22,y-3,13f,p)
    }
    private fun line(c: Canvas,x:Float,y:Float,xx:Float,yy:Float,color:Int,weight:Float){
        p.color=color; p.strokeWidth=weight; p.strokeCap=Paint.Cap.ROUND
        c.drawLine(x,y,xx,yy,p)
    }
    private fun umbrella(c:Canvas,x:Float,y:Float) {
        p.color=0xFFCBE8FF.toInt(); c.drawCircle(x,y+26,7f,p)
        p.color=0xFF274C66.toInt(); c.drawRoundRect(x-9,y+32,x+9,y+57,7f,7f,p)
        line(c,x-4,y+53,x-9,y+71,palette.color(0xFFBAD6EF, 0xFF37657E),5f)
        line(c,x+5,y+53,x+10,y+71,palette.color(0xFFBAD6EF, 0xFF37657E),5f)
        line(c,x+8,y+39,x+15,y+34,palette.color(0xFFBAD6EF, 0xFF37657E),4f)
        line(c,x+15,y-4,x+15,y+36,palette.color(0xFFE0F0FF, 0xFF5F7487),2f)
        p.color=palette.color(0xFFF9BD88, 0xFFD98450)
        c.drawArc(x-23,y-28,x+49,y+25,180f,180f,true,p)
        line(c,x-23,y-2,x+49,y-2,0xFFFFDDAB.toInt(),1.6f)
    }
}
