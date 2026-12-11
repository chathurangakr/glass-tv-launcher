package lk.simplelauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The clock card: city name on top, an analogue clock, and the hour and minute as numbers. */
class ClockView(context: Context, private val city: String) : View(context) {

    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Look.TEXT
        textSize = context.dp(16).toFloat()
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val number = Paint(title).apply { textSize = context.dp(20).toFloat() }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Look.TEXT_DIM }
    private val hand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val tick = object : Runnable {
        override fun run() {
            invalidate()
            postDelayed(this, 1000)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post(tick)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val now = Calendar.getInstance()
        val hour = now.get(Calendar.HOUR_OF_DAY)
        val minute = now.get(Calendar.MINUTE)
        val second = now.get(Calendar.SECOND)
        val pad = context.dp(14).toFloat()

        canvas.drawText(city, width / 2f, pad + title.textSize * 0.8f, title)
        number.textAlign = Paint.Align.LEFT
        canvas.drawText("%02d".format(hour), pad, height - pad, number)
        number.textAlign = Paint.Align.RIGHT
        canvas.drawText("%02d".format(minute), width - pad, height - pad, number)

        val cx = width / 2f
        val cy = height / 2f + context.dp(8)
        val radius = min(width, height) * 0.27f
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            val size = if (i % 3 == 0) context.dp(2).toFloat() else context.dp(1).toFloat()
            canvas.drawCircle(cx + sin(a).toFloat() * radius * 1.12f, cy - cos(a).toFloat() * radius * 1.12f, size, dot)
        }
        drawHand(canvas, cx, cy, (hour % 12 + minute / 60f) * 30f, radius * 0.55f, context.dp(4), Look.TEXT)
        drawHand(canvas, cx, cy, (minute + second / 60f) * 6f, radius * 0.85f, context.dp(3), 0xFFFFA63D.toInt())
        drawHand(canvas, cx, cy, second * 6f, radius * 0.95f, context.dp(1), 0xFFFF4F8B.toInt())
        canvas.drawCircle(cx, cy, context.dp(3).toFloat(), dot)
    }

    private fun drawHand(canvas: Canvas, cx: Float, cy: Float, degrees: Float, length: Float, widthPx: Int, color: Int) {
        val a = Math.toRadians(degrees.toDouble())
        hand.color = color
        hand.strokeWidth = widthPx.toFloat()
        canvas.drawLine(cx, cy, cx + sin(a).toFloat() * length, cy - cos(a).toFloat() * length, hand)
    }
}
