package app.olauncher.ui.t3ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import app.olauncher.helper.Sky
import app.olauncher.helper.SkyArt
import app.olauncher.t3.Portrait
import kotlin.math.roundToInt

class SkyPaint {

    private class Scene(val pixels: IntArray, val shader: BitmapShader)

    private var sceneSky: Sky? = null
    private var sceneAcross = 0
    private var scene: Scene? = null
    private var edgePortrait: Portrait? = null
    private var edgeSky: Sky? = null
    private val edges = HashMap<Int, BitmapShader>()
    private var edgeColor = SkyArt.DARK_EDGE
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = false }
    private val matrix = Matrix()

    fun scene(canvas: Canvas, sky: Sky, cx: Float, cy: Float, radius: Float, avatar: RectF) {
        val cell = avatar.width() / SkyArt.AVATAR
        if (cell <= 0f) return
        val across = (radius / cell * 10).roundToInt()
        val shown = scene?.takeIf { sceneSky == sky && sceneAcross == across } ?: made(sky, across / 10f).also {
            scene = it
            sceneSky = sky
            sceneAcross = across
        }
        circle(canvas, shown.shader, SkyArt.AVATAR_AT, cell, avatar, cx, cy, radius)
    }

    fun edge(canvas: Canvas, sky: Sky, portrait: Portrait, frame: Int, cx: Float, cy: Float, radius: Float, avatar: RectF) {
        val cell = avatar.width() / SkyArt.AVATAR
        val shown = scene ?: return
        if (cell <= 0f) return
        if (edgePortrait != portrait || edgeSky != sky) {
            edges.clear()
            edgePortrait = portrait
            edgeSky = sky
            edgeColor = SkyArt.edgeColor(AvatarPaint.figure(portrait, -1), shown.pixels)
        }
        val edge = edges.getOrPut(frame) {
            shader(SkyArt.edge(AvatarPaint.figure(portrait, frame), edgeColor), SkyArt.EDGE_SIZE)
        }
        circle(canvas, edge, SkyArt.EDGE_AT, cell, avatar, cx, cy, radius)
    }

    private fun circle(canvas: Canvas, shader: BitmapShader, inset: Int, cell: Float, avatar: RectF, cx: Float, cy: Float, radius: Float) {
        matrix.setScale(cell, cell)
        matrix.postTranslate(avatar.left - inset * cell, avatar.top - inset * cell)
        shader.setLocalMatrix(matrix)
        fill.shader = shader
        canvas.drawCircle(cx, cy, radius, fill)
    }

    private fun made(sky: Sky, radius: Float): Scene = SkyArt.pixels(sky, radius).let { Scene(it, shader(it, SkyArt.SIZE)) }

    private fun shader(pixels: IntArray, size: Int) =
        BitmapShader(Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}
