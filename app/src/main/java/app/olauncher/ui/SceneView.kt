package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import app.olauncher.scene.Box
import app.olauncher.scene.FigureDress
import app.olauncher.scene.Pic
import app.olauncher.scene.SceneData
import app.olauncher.scene.SceneFigure
import app.olauncher.scene.SceneTarget

@SuppressLint("ViewConstructor")
class SceneSprite(context: Context) : View(context) {

    private var bitmap: Bitmap? = null
    private val paint = Paint().apply { isFilterBitmap = false }
    private val target = Rect()
    var cell = 1
    var wide = 0
        private set
    var high = 0
        private set

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun show(cells: IntArray, w: Int, h: Int) {
        val b = bitmap?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmap = it }
        b.setPixels(cells, 0, w, 0, 0, w, h)
        if (wide != w || high != h) {
            wide = w
            high = h
            requestLayout()
        }
        invalidate()
    }

    fun show(pic: Pic) = show(pic.cells, pic.w, pic.h)

    override fun hasOverlappingRendering() = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(wide * cell, high * cell)

    override fun onDraw(canvas: Canvas) {
        val b = bitmap ?: return
        target.set(0, 0, wide * cell, high * cell)
        canvas.drawBitmap(b, null, target, paint)
    }
}

@SuppressLint("ViewConstructor")
class SceneView(context: Context, private val parts: () -> List<Triple<SceneTarget, Box, String>>, private val act: (SceneTarget, Boolean) -> Unit) : ViewGroup(context) {

    private val still = SceneSprite(context)
    private val others = ArrayList<SceneSprite>()
    val visitor = SceneSprite(context).apply { visibility = GONE; alpha = 0f }
    val me = SceneSprite(context).apply { visibility = GONE; alpha = 0f }
    var cell = 1
        private set
    var left0 = 0
        private set
    var top0 = 0
        private set
    var onDrawn: (() -> Unit)? = null

    private val helper = object : ExploreByTouchHelper(this) {
        override fun getVirtualViewAt(x: Float, y: Float): Int {
            val (a, b) = cellAt(x, y)
            return parts().indexOfLast { (a to b) in it.second }.takeIf { it >= 0 } ?: INVALID_ID
        }

        override fun getVisibleVirtualViews(ids: MutableList<Int>) {
            ids += parts().indices
        }

        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            val part = parts().getOrNull(id)
            node.contentDescription = part?.third.orEmpty()
            @Suppress("DEPRECATION")
            node.setBoundsInParent(part?.second?.let { rect(it) } ?: Rect(0, 0, 1, 1))
            node.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK)
            node.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK)
            node.className = android.widget.Button::class.java.name
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean {
            val part = parts().getOrNull(id) ?: return false
            when (action) {
                AccessibilityNodeInfoCompat.ACTION_CLICK -> act(part.first, false)
                AccessibilityNodeInfoCompat.ACTION_LONG_CLICK -> act(part.first, true)
                else -> return false
            }
            return true
        }
    }

    init {
        addView(still)
        addView(visitor)
        addView(me)
        clipChildren = true
        ViewCompat.setAccessibilityDelegate(this, helper)
    }

    override fun dispatchHoverEvent(event: android.view.MotionEvent) = helper.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    var onFocus: () -> Unit = {}

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) onFocus()
    }

    fun spoken() = helper.invalidateRoot()

    fun place(cell: Int, width: Int, top: Int) {
        val left = (width - SceneData.WIDTH * cell) / 2
        if (this.cell == cell && left0 == left && top0 == top) return
        this.cell = cell
        left0 = left
        top0 = top
        (0 until childCount).forEach { (getChildAt(it) as SceneSprite).cell = cell }
        requestLayout()
    }

    val high get() = top0 + SceneData.HEIGHT * cell

    fun cellAt(x: Float, y: Float) = Math.floorDiv((x - left0).toInt(), cell) to Math.floorDiv((y - top0).toInt(), cell)

    fun rect(box: Box) = Rect(left0 + box.x * cell, top0 + box.y * cell, left0 + box.right * cell, top0 + box.bottom * cell)

    private var painted = false

    fun picture(cells: IntArray) {
        painted = true
        still.show(cells, SceneData.WIDTH, SceneData.HEIGHT)
        (0 until childCount).forEach { getChildAt(it).alpha = 1f }
    }

    fun sprites(count: Int): List<SceneSprite> {
        while (others.size < count) SceneSprite(context).also {
            it.cell = cell
            if (!painted) it.alpha = 0f
            others += it
            addView(it, indexOfChild(visitor))
        }
        others.forEachIndexed { i, view -> view.visibility = if (i < count) VISIBLE else GONE }
        return others.take(count)
    }

    fun put(sprite: SceneSprite, x: Int, y: Int) {
        sprite.translationX = (left0 + x * cell).toFloat()
        sprite.translationY = (top0 + y * cell).toFloat()
    }

    fun figure(sprite: SceneSprite, body: IntArray, dress: FigureDress, left: Boolean) =
        sprite.show(SceneFigure.draw(body, dress, left), SceneFigure.WIDTH, SceneFigure.HEIGHT)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), minOf(high, MeasureSpec.getSize(heightMeasureSpec)))
        (0 until childCount).forEach { getChildAt(it).measure(widthMeasureSpec, heightMeasureSpec) }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        still.translationX = left0.toFloat()
        still.translationY = top0.toFloat()
        (0 until childCount).forEach { i -> getChildAt(i).let { it.layout(0, 0, it.measuredWidth, it.measuredHeight) } }
    }
}
