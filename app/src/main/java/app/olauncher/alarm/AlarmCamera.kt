package app.olauncher.alarm

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.TextureView
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import kotlin.math.abs

class GrayFrame(val pixels: ByteArray, val width: Int, val height: Int) {

    fun turned(): GrayFrame {
        val out = ByteArray(pixels.size)
        for (y in 0 until height) for (x in 0 until width) out[x * height + (height - 1 - y)] = pixels[y * width + x]
        return GrayFrame(out, height, width)
    }

    fun turnedBy(degrees: Int): GrayFrame = (0 until Math.floorMod(degrees, 360) / 90).fold(this) { f, _ -> f.turned() }
}

object CodeReader {

    private val hints = mapOf(DecodeHintType.TRY_HARDER to true)

    fun read(frame: GrayFrame): String? = one(frame) ?: one(frame.turned())

    private fun one(f: GrayFrame): String? = runCatching {
        MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(f.pixels, f.width, f.height, 0, 0, f.width, f.height, false))), hints).text
    }.getOrNull()?.ifEmpty { null }
}

@SuppressLint("ViewConstructor")
internal class AlarmCamera(context: Context, private val onFrame: (GrayFrame) -> Unit, private val onFail: () -> Unit) : TextureView(context), TextureView.SurfaceTextureListener {

    private val main = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var size = Size(640, 480)
    private var turn = 90
    private var open = false
    private var frames = 0
    private val late = Runnable { if (frames == 0) fail() }

    init {
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) = start(surface)

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = fit()

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        stop()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    private fun fail() {
        if (!open) return
        stop()
        onFail()
    }

    private fun fit() {
        if (width == 0 || height == 0) return
        val sideways = turn % 180 != 0
        val wide = (if (sideways) size.height else size.width).toFloat()
        val high = (if (sideways) size.width else size.height).toFloat()
        val scale = maxOf(width / wide, height / high)
        setTransform(Matrix().apply { setScale(wide * scale / width, high * scale / height, width / 2f, height / 2f) })
    }

    @SuppressLint("MissingPermission")
    private fun start(surface: SurfaceTexture) {
        open = true
        val cameras = context.getSystemService(CameraManager::class.java)
        val made = HandlerThread("alarm-camera").apply { start() }
        thread = made
        val work = Handler(made.looper)
        main.postDelayed(late, LATE_MS)
        try {
            val ids = cameras.cameraIdList
            val id = ids.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK } ?: ids.first()
            val facts = cameras.getCameraCharacteristics(id)
            turn = facts.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            size = facts.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(ImageFormat.YUV_420_888)
                ?.minByOrNull { abs(it.width * it.height - 640 * 480) + abs(it.width * 3 - it.height * 4) * 1000L } ?: size
            surface.setDefaultBufferSize(size.width, size.height)
            fit()
            val focus = facts.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) == true
            val frame = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2)
            reader = frame
            frame.setOnImageAvailableListener({ r ->
                val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                val gray = image.use {
                    val plane = it.planes[0]
                    val out = ByteArray(it.width * it.height)
                    for (y in 0 until it.height) {
                        plane.buffer.position(y * plane.rowStride)
                        plane.buffer.get(out, y * it.width, it.width)
                    }
                    GrayFrame(out, it.width, it.height)
                }
                frames++
                runCatching { onFrame(gray.turnedBy(turn)) }.onFailure { Log.w("Alarms", "Frame failed", it) }
            }, work)
            cameras.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (!open) return camera.close()
                    device = camera
                    begin(camera, Surface(surface), frame.surface, focus, work)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    main.post { fail() }
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    main.post { fail() }
                }
            }, main)
        } catch (e: Exception) {
            Log.w("Alarms", "Camera failed", e)
            main.post { fail() }
        }
    }

    @Suppress("DEPRECATION")
    private fun begin(camera: CameraDevice, shown: Surface, read: Surface, focus: Boolean, work: Handler) = runCatching {
        camera.createCaptureSession(listOf(shown, read), object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(made: CameraCaptureSession) {
                if (!open) return
                session = made
                runCatching {
                    made.setRepeatingRequest(camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(shown)
                        addTarget(read)
                        if (focus) set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                    }.build(), null, work)
                }.onFailure { main.post { fail() } }
            }

            override fun onConfigureFailed(made: CameraCaptureSession) {
                main.post { fail() }
            }
        }, main)
    }.onFailure { main.post { fail() } }

    fun stop() {
        open = false
        main.removeCallbacks(late)
        runCatching { session?.close() }
        runCatching { device?.close() }
        runCatching { reader?.close() }
        session = null
        device = null
        reader = null
        thread?.quitSafely()
        thread = null
    }

    private companion object {
        const val LATE_MS = 10_000L
    }
}
