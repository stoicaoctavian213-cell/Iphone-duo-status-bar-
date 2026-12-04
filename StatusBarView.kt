package com.example.ringstatusbar

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

class StatusBarView(context: Context) : View(context) {

    /** 0 = обычный режим, 1 = кольцо. */
    var progress = 0f
        set(v) { field = v; invalidate() }

    var batteryLevel = 1f
        set(v) { field = v; invalidate() }
    var batteryPercent = 100
        set(v) { field = v; invalidate() }

    /** Идёт зарядка — включает анимацию. */
    var isCharging = false
        set(v) { field = v; invalidate() }

    /** Кабель подключён (в т.ч. 100% / защита батареи) — зелёный цвет без анимации. */
    var isPlugged = false
        set(v) { field = v; invalidate() }

    var signalLevel = 4
        set(v) { field = v; invalidate() }
    var wifiOn = true
        set(v) { field = v; invalidate() }

    var bgColor = Color.TRANSPARENT
    var onBarClick: (() -> Unit)? = null

    private companion object {
        val GREEN = Color.rgb(52, 199, 89)
        val YELLOW = Color.rgb(255, 204, 0)
        val RED = Color.rgb(255, 69, 58)
        const val SHIMMER_W = 14f
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val batPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val shimmerShader = LinearGradient(
        0f, 0f, SHIMMER_W, 0f,
        intArrayOf(
            Color.argb(0, 255, 255, 255),
            Color.argb(170, 255, 255, 255),
            Color.argb(0, 255, 255, 255)
        ),
        null, Shader.TileMode.CLAMP
    )
    private val shimmerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = shimmerShader }
    private val shimmerMatrix = Matrix()
    private val clipPath = Path()

    // Молния для зарядки (центр в 0,0)
    private val bolt = Path().apply {
        moveTo(1.5f, -7f)
        lineTo(-4f, 1.5f)
        lineTo(-0.5f, 1.5f)
        lineTo(-1.5f, 7f)
        lineTo(4f, -1.5f)
        lineTo(0.5f, -1.5f)
        close()
    }

    private val rect = RectF()
    private val oval = RectF()
    private val rightPad = resources.displayMetrics.density * 8f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var downX = 0f
    private var downY = 0f

    private val barH = floatArrayOf(8f, 13f, 18f, 23f)
    private val dotX = floatArrayOf(63f, 75f, 87f, 87f)

    private fun cl(x: Float) = x.coerceIn(0f, 1f)
    private fun ease(x: Float) =
        if (x < .5f) 4f * x * x * x else 1f - Math.pow((-2.0 * x + 2.0), 3.0).toFloat() / 2f
    private fun seg(p: Float, a: Float, b: Float) = ease(cl((p - a) / (b - a)))
    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    // NB: раньше здесь была функция setAlpha(Float) — она конфликтовала с View.setAlpha
    private fun Paint.setA(v: Float) { this.alpha = (cl(v) * 255f).toInt() }

    private fun accent(): Int = when {
        isCharging || isPlugged -> GREEN
        batteryPercent <= 10 -> RED
        batteryPercent <= 20 -> YELLOW
        else -> Color.WHITE
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                val moved = abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop
                if (!moved) onBarClick?.invoke()
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(c: Canvas) {
        if (bgColor != Color.TRANSPARENT) c.drawColor(bgColor)
        val s = height / 80f
        val contentW = 150f * s
        c.save()
        c.translate(maxOf(0f, width - contentW - rightPad), 0f)
        c.scale(s, s)
        drawIcons(c, progress, SystemClock.uptimeMillis())
        c.restore()
        // Непрерывная перерисовка: пульс точек в режиме кольца и анимация зарядки
        if (progress > .9f || isCharging) postInvalidateOnAnimation()
    }

    private fun drawIcons(c: Canvas, p: Float, t: Long) {
        val s1 = seg(p, 0f, .3f)
        val s2 = seg(p, .22f, .62f)
        val sb = seg(p, 0f, .35f)
        val fb = seg(p, .42f, .58f)
        val a = seg(p, .38f, .92f)
        val nubF = seg(p, 0f, .15f)
        val ambient = seg(p, .9f, 1f)
        val breath = sin(t / 450.0).toFloat() * .5f + .5f

        // ---- Сигнал: полоски -> точки ----
        paint.style = Paint.Style.FILL
        for (i in 0..3) {
            val h = lerp(barH[i], 6f, s1)
            val cx = lerp(13f + 10f * i, dotX[i], s2)
            val cy = lerp(52f - h / 2f, 68f, s2)
            val w = lerp(6f, 5f, s2)
            val hh = lerp(h, 5f, s2)
            var alpha = if (i == 3) 1f - seg(p, .42f, .64f) else 1f
            val lit = i < signalLevel
            if (!lit) alpha *= .3f
            if (i < 3 && ambient > 0f && lit) {
                val wave = sin(t / 260.0 - i * 1.1).toFloat() * .5f + .5f
                alpha *= lerp(1f, .35f + .65f * wave, ambient)
            }
            paint.setA(alpha)
            rect.set(cx - w / 2, cy - hh / 2, cx + w / 2, cy + hh / 2)
            val r = min(w, hh) / 2
            c.drawRoundRect(rect, r, r, paint)
        }

        // ---- Wi-Fi (в середине перехода слегка увеличивается, как на видео) ----
        val bump = cl(1f - abs(p - .3f) / .22f)
        val wifiScale = 1f + .3f * bump * bump * (3f - 2f * bump)
        c.save()
        c.scale(wifiScale, wifiScale, 75f, 52f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.strokeCap = Paint.Cap.ROUND
        paint.setA(if (wifiOn) 1f else .3f)
        for (r in floatArrayOf(19f, 13f, 7f)) {
            oval.set(75 - r, 50 - r, 75 + r, 50 + r)
            c.drawArc(oval, -135f, 90f, false, paint)
        }
        paint.style = Paint.Style.FILL
        c.drawCircle(75f, 51.5f, 2f, paint)
        c.restore()

        // ---- Кольцо батареи ----
        if (p > .38f) {
            val ringAlpha = cl((p - .38f) / .06f)
            val center = lerp(0f, 90f, a)
            val half = lerp(1f, 150f, a)
            val start = -(center + half)
            val trackSweep = 2 * half
            oval.set(45f, 10f, 105f, 70f)

            // трек (пустая часть кольца)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4.5f
            paint.strokeCap = Paint.Cap.ROUND
            paint.setA(ringAlpha * .3f)
            c.drawArc(oval, start, trackSweep, false, paint)

            // заполненная часть = реальный заряд
            val fillSweep = trackSweep * batteryLevel.coerceIn(.03f, 1f)
            batPaint.style = Paint.Style.STROKE
            batPaint.strokeWidth = 4.5f
            batPaint.strokeCap = Paint.Cap.ROUND
            batPaint.color = accent()
            batPaint.setA(ringAlpha * (if (isCharging) .82f + .18f * breath else 1f))
            c.drawArc(oval, start, fillSweep, false, batPaint)

            // «комета», бегущая по заполненной дуге при зарядке
            if (isCharging && a > .95f) {
                val ph = (t % 1700L) / 1700f
                val cometLen = min(28f, fillSweep)
                val cometStart = start + (fillSweep - cometLen) * ease(ph)
                paint.setA(ringAlpha * .75f * sin(ph * PI).toFloat())
                c.drawArc(oval, cometStart, cometLen, false, paint)
            }
        }

        // ---- Обычная батарея с процентом ----
        paint.style = Paint.Style.FILL
        val bw = lerp(36f, 5f, sb)
        val bx = lerp(105f, 102.5f, sb)
        val batAlpha = 1f - fb
        val barA = batAlpha

        if (barA > 0f) {
            val r = min(6f, bw / 2)
            paint.setA(.35f * barA)
            rect.set(bx, 30f, bx + bw, 50f)
            c.drawRoundRect(rect, r, r, paint)

            val fillW = bw * batteryLevel.coerceIn(.08f, 1f)
            val fr = min(r, fillW / 2)
            batPaint.style = Paint.Style.FILL
            batPaint.color = accent()
            batPaint.setA(barA)
            rect.set(bx, 30f, bx + fillW, 50f)
            c.drawRoundRect(rect, fr, fr, batPaint)

            if (isCharging) {
                // блик, пробегающий по заливке
                clipPath.reset()
                clipPath.addRoundRect(rect, fr, fr, Path.Direction.CW)
                c.save()
                c.clipPath(clipPath)
                val ph = (t % 1600L) / 1600f
                shimmerMatrix.setTranslate(bx - SHIMMER_W + (fillW + SHIMMER_W) * ph, 0f)
                shimmerShader.setLocalMatrix(shimmerMatrix)
                shimmerPaint.setA(barA * (1f - sb))
                c.drawRect(rect, shimmerPaint)
                c.restore()
            }

            // процент внутри батареи (как iOS): при зарядке белый + молния справа
            val numA = barA * (1f - seg(p, 0f, .1f))
            if (numA > 0f) {
                val str = batteryPercent.toString()
                val charging = isCharging
                val whiteText = charging || batteryLevel <= .5f
                textPaint.textSize = if (batteryPercent >= 100) 13f else 15f
                textPaint.color = if (whiteText) Color.WHITE else Color.BLACK
                textPaint.setA(numA * (if (whiteText) 1f else .85f))
                val tw = textPaint.measureText(str)
                val boltW = if (charging) 7f else 0f
                val left = bx + bw / 2f - (tw + boltW) / 2f
                val fm = textPaint.fontMetrics
                val ty = 40f - (fm.ascent + fm.descent) / 2f
                c.drawText(str, left + tw / 2f, ty, textPaint)
                if (charging) {
                    c.save()
                    c.translate(left + tw + 3.5f, 40f)
                    c.scale(.8f, .8f)
                    paint.setA(numA)
                    c.drawPath(bolt, paint)
                    c.restore()
                }
            }

            paint.setA(.45f * (1f - nubF))
            rect.set(144f, 36f, 148f, 44f)
            c.drawRoundRect(rect, 2f, 2f, paint)
        }
    }
}
