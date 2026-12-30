package app.olauncher.ui.t3ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.DisplayMetrics
import android.view.View
import android.view.WindowManager
import app.olauncher.t3.GlassRules
import app.olauncher.t3.SheetRules

internal class Frost {

    class Picture(val bitmap: Bitmap, val screenWidth: Int, val screenHeight: Int)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private val at = IntArray(2)
    private var shader: BitmapShader? = null
    private var picture: Picture? = null

    val there get() = picture != null

    fun set(next: Picture) {
        picture = next
        shader = BitmapShader(next.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        paint.shader = shader
    }

    fun fits(width: Int, height: Int) = picture?.let { (it.screenWidth > it.screenHeight) == (width > height) } ?: true

    fun drop() {
        picture = null
        shader = null
        paint.shader = null
    }

    fun draw(canvas: Canvas, view: View, rect: RectF, radius: Float) {
        val now = picture ?: return
        val shade = shader ?: return
        view.getLocationOnScreen(at)
        matrix.setScale(now.screenWidth.toFloat() / now.bitmap.width, now.screenHeight.toFloat() / now.bitmap.height)
        matrix.postTranslate(-at[0].toFloat(), -at[1].toFloat())
        shade.setLocalMatrix(matrix)
        canvas.drawRoundRect(rect, radius, radius, paint)
    }

    companion object {
        private const val WIDTH = 100

        fun whole(context: Context, shot: Bitmap, blur: Int, gone: List<Rect> = emptyList()): Picture {
            val screen = DisplayMetrics()
            @Suppress("DEPRECATION")
            context.getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(screen)
            return tiny(shot, screen.widthPixels, screen.heightPixels, blur, gone)
        }

        fun tiny(shot: Bitmap, screenWidth: Int, screenHeight: Int, blur: Int, gone: List<Rect> = emptyList()): Picture {
            var step = shot
            while (step.width / 2 >= WIDTH) {
                val half = Bitmap.createScaledBitmap(step, step.width / 2, (step.height / 2).coerceAtLeast(1), true)
                if (step !== shot) step.recycle()
                step = half
            }
            val height = (WIDTH.toLong() * step.height / step.width).toInt().coerceAtLeast(1)
            val small = Bitmap.createScaledBitmap(step, WIDTH, height, true)
            if (step !== shot && step !== small) step.recycle()
            val pixels = IntArray(WIDTH * height)
            small.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, height)
            if (small !== shot) small.recycle()
            gone.forEach {
                SheetRules.patch(pixels, WIDTH, height, it.left * WIDTH / screenWidth - 1, it.top * height / screenHeight - 1,
                    it.right * WIDTH / screenWidth + 2, it.bottom * height / screenHeight + 2)
            }
            GlassRules.blur(pixels, WIDTH, height, blur)
            return Picture(Bitmap.createBitmap(pixels, WIDTH, height, Bitmap.Config.ARGB_8888), screenWidth, screenHeight)
        }
    }
}

internal class FrostDrawable(
    private val frost: Frost?,
    private val fill: Int,
    private val radius: Float,
    private val edge: Int = 0,
    private val edgeWidth: Float = 0f,
) : Drawable() {

    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = edgeWidth
        color = edge
    }

    override fun draw(canvas: Canvas) {
        rect.set(bounds)
        val view = callback as? View
        if (view != null) frost?.draw(canvas, view, rect, radius)
        canvas.drawRoundRect(rect, radius, radius, paint)
        if (edgeWidth > 0f) {
            rect.inset(edgeWidth / 2, edgeWidth / 2)
            canvas.drawRoundRect(rect, radius, radius, line)
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

internal class GlassBackdrop(context: Context, private val frost: Frost) : View(context) {

    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var scrim = 0
    private var radius = 0f
    private var gradient = false
    private var frosted = false
    private var shaded = 0

    var top0 = 0
        set(value) {
            if (field != value) invalidate()
            field = value
        }

    fun show(scrim: Int, radius: Float, gradient: Boolean, frosted: Boolean) {
        this.scrim = scrim
        this.radius = radius
        this.gradient = gradient
        this.frosted = frosted
        shaded = 0
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        rect.set(0f, top0.toFloat(), width.toFloat(), height + radius)
        if (frosted) frost.draw(canvas, this, rect, radius)
        if (gradient) {
            if (shaded != height) {
                shaded = height
                paint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(),
                    intArrayOf(0x1A000000, 0x40000000, 0xEB000000.toInt()), floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP)
            }
            paint.color = -0x1000000
            canvas.drawRect(rect, paint)
        } else {
            paint.shader = null
            paint.color = scrim
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
    }
}
