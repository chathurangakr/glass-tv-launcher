package lk.simplelauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.widget.FrameLayout

/** Colours and sizes of the home screen in one place, so the look is easy to change. */
object Look {
    /**
     * The app you watch TV with. It is always the first tile, the TV button in
     * the sidebar opens it, and so does the remote's YouTube button (KeyService).
     */
    const val TV_APP = "lk.simpletv"

    const val TEXT = 0xFFFFFFFF.toInt()
    const val TEXT_DIM = 0xCCFFFFFF.toInt()

    /** Laid over the blurred wallpaper inside every panel: light glass on a dark picture… */
    const val GLASS_ON_DARK = 0x2EFFFFFF

    /** …and smoked glass on a bright one, so the white text stays readable. */
    const val GLASS_ON_BRIGHT = 0x7A0E1420
    const val GLASS_EDGE = 0x55FFFFFF

    /** The button or tile the remote is on. */
    const val FOCUS = 0xFFFFE94A.toInt()
    const val ACTIVE = 0xFF3DDC6A.toInt()

    /** Laid over the whole wallpaper so white text stays readable on bright photos. */
    const val WALLPAPER_DIM = 0x33000000
}

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

/**
 * A frosted-glass panel: it shows the blurred wallpaper that lies behind it,
 * with a light tint and a thin bright edge, and puts its children on top.
 *
 * The blur is not computed live. [blurred] is a small, pre-blurred copy of the
 * wallpaper; each panel draws the part of it that matches its place on screen.
 */
class GlassPanel(context: Context, private val radius: Float) : FrameLayout(context) {

    private val shape = Path()
    private val bounds = RectF()
    private val place = IntArray(2)
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val tint = Paint()
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(1).toFloat()
        color = Look.GLASS_EDGE
    }

    init {
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        bounds.set(0f, 0f, w.toFloat(), h.toFloat())
        shape.reset()
        shape.addRoundRect(bounds, radius, radius, Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        val source = blurred
        canvas.save()
        canvas.clipPath(shape)
        if (source != null) {
            getLocationOnScreen(place)
            val screen = resources.displayMetrics
            canvas.save()
            canvas.translate(-place[0].toFloat(), -place[1].toFloat())
            canvas.scale(screen.widthPixels.toFloat() / source.width, screen.heightPixels.toFloat() / source.height)
            canvas.drawBitmap(source, 0f, 0f, picture)
            canvas.restore()
        }
        tint.color = tintColor
        canvas.drawRect(bounds, tint)
        canvas.restore()
        val inset = edge.strokeWidth / 2
        canvas.drawRoundRect(inset, inset, bounds.right - inset, bounds.bottom - inset, radius, radius, edge)
    }

    companion object {
        /** The blurred wallpaper and the tint that suits it. Set through [use]. */
        var blurred: Bitmap? = null
            private set
        private var tintColor = Look.GLASS_ON_DARK

        /** Call with a result of [blur] before panels are drawn, and again when the wallpaper changes. */
        fun use(blurredWallpaper: Bitmap) {
            blurred = blurredWallpaper
            tintColor = if (isBright(blurredWallpaper)) Look.GLASS_ON_BRIGHT else Look.GLASS_ON_DARK
        }

        private fun isBright(picture: Bitmap): Boolean {
            val pixels = IntArray(picture.width * picture.height)
            picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
            val light = pixels.sumOf { c -> ((c shr 16 and 0xFF) * 3 + (c shr 8 and 0xFF) * 6 + (c and 0xFF)) / 10 }
            return light / pixels.size > 105
        }

        /** Shrinks the wallpaper a lot and smooths it; drawn back at full size it looks blurred. */
        fun blur(wallpaper: Bitmap): Bitmap {
            val small = Bitmap.createScaledBitmap(wallpaper, 96, 54, true)
            val w = small.width
            val h = small.height
            val pixels = IntArray(w * h)
            small.getPixels(pixels, 0, w, 0, 0, w, h)
            repeat(2) { boxBlur(pixels, w, h) }
            return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        }

        /** Each pixel becomes the average of the 3x3 block around it. */
        private fun boxBlur(pixels: IntArray, w: Int, h: Int) {
            val copy = pixels.copyOf()
            for (y in 0 until h) for (x in 0 until w) {
                var r = 0
                var g = 0
                var b = 0
                var n = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val xx = x + dx
                    val yy = y + dy
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue
                    val c = copy[yy * w + xx]
                    r += c shr 16 and 0xFF
                    g += c shr 8 and 0xFF
                    b += c and 0xFF
                    n++
                }
                pixels[y * w + x] = (0xFF shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
            }
        }
    }
}
