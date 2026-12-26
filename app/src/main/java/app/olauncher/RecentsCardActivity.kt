package app.olauncher

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.ImageView
import app.olauncher.helper.RecentsCard

class RecentsCardActivity : Activity() {

    private var making = false
    private var shown = false
    private var opened = false
    private var waited = false
    private lateinit var page: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        making = RecentsCard.takeMaking()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(false)
        page = pagePicture() ?: View(this)
        setContentView(page)
        if (making) finishOnceDrawn()
    }

    @Suppress("DEPRECATION")
    private fun pagePicture(): View? {
        if (making || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val shown = RecentsCard.host?.preparePage() ?: return null
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        window.decorView.systemUiVisibility = shown.systemBars
        return ImageView(this).apply {
            scaleType = ImageView.ScaleType.MATRIX
            setImageBitmap(shown.picture)
        }
    }

    private fun finishOnceDrawn() {
        val done = Runnable { if (making) finish() }
        page.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                page.viewTreeObserver.removeOnPreDrawListener(this)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) page.viewTreeObserver.registerFrameCommitCallback { page.postDelayed(done, REPORTED_MS) }
                else page.postDelayed(done, REPORTED_MS)
                return true
            }
        })
    }

    override fun onResume() {
        super.onResume()
        if (making && !shown) {
            shown = true
            return
        }
        making = false
        page.postDelayed({
            waited = true
            if (hasWindowFocus()) open()
        }, NO_ANIMATION_MS)
        page.postDelayed(::open, NO_SIGNAL_MS)
    }

    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        if (!making) open()
    }

    private fun open() {
        if (opened || isFinishing) return
        opened = true
        startActivity(RecentsCard.openIntent(this))
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && waited) open()
    }

    override fun onStop() {
        super.onStop()
        if (!making && !opened) RecentsCard.host?.forgetPage()
        if (!making) finish()
    }

    companion object {
        private const val REPORTED_MS = 500L
        private const val NO_ANIMATION_MS = 3000L
        private const val NO_SIGNAL_MS = 10_000L
    }
}
