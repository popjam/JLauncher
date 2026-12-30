package app.olauncher.alarm

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.nfc.NfcAdapter
import android.os.Build
import androidx.core.content.ContextCompat

internal object AlarmPhone {

    fun allowed(c: Context, permission: String) = ContextCompat.checkSelfPermission(c, permission) == PackageManager.PERMISSION_GRANTED

    private fun moves(c: Context) = c.getSystemService(SensorManager::class.java).getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null

    fun has(c: Context, task: AlarmTask): Boolean = when (task) {
        AlarmTask.SCAN, AlarmTask.PHOTO -> c.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        else -> works(c, task)
    }

    fun works(c: Context, task: AlarmTask): Boolean = when (task) {
        AlarmTask.SCAN, AlarmTask.PHOTO -> c.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) && allowed(c, Manifest.permission.CAMERA)
        AlarmTask.TAG -> NfcAdapter.getDefaultAdapter(c) != null
        AlarmTask.SHAKE -> moves(c)
        else -> true
    }

    fun permission(task: AlarmTask): String? = when (task) {
        AlarmTask.SCAN, AlarmTask.PHOTO -> Manifest.permission.CAMERA
        AlarmTask.STEPS -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Manifest.permission.ACTIVITY_RECOGNITION else null
        else -> null
    }

    fun inCall(c: Context): Boolean = c.getSystemService(AudioManager::class.java).mode
        .let { it == AudioManager.MODE_IN_CALL || it == AudioManager.MODE_RINGTONE || it == AudioManager.MODE_IN_COMMUNICATION }
}

internal class AlarmMoves(private val c: Context, private val kind: Kind, private val on: (Int) -> Unit) : SensorEventListener {

    enum class Kind { STEPS, SHAKES, STILL }

    private val sensors = c.getSystemService(SensorManager::class.java)
    private val shakes = ShakeCounter()
    private val steps = StepCounter()
    private val still = StillWatch()
    private var counted = 0

    fun start(): Boolean {
        val rate = if (kind == Kind.STILL) SensorManager.SENSOR_DELAY_NORMAL else SensorManager.SENSOR_DELAY_GAME
        val moves = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sensors.registerListener(this, it, rate) } == true
        val detects = kind == Kind.STEPS && AlarmPhone.permission(AlarmTask.STEPS).let { it == null || AlarmPhone.allowed(c, it) } &&
            sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST, 0) } == true
        return moves || detects
    }

    fun stop() = sensors.unregisterListener(this)

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        val ms = event.timestamp / 1_000_000L
        when {
            event.sensor.type == Sensor.TYPE_STEP_DETECTOR -> on(++counted)
            kind == Kind.SHAKES -> if (shakes.add(v[0], v[1], v[2], ms)) on(shakes.count)
            kind == Kind.STILL -> if (still.moved(v[0], v[1], v[2])) on(0)
            steps.add(v[0], v[1], v[2], ms) && counted == 0 && steps.count >= OWN_FROM -> on(steps.count)
        }
    }

    private companion object {
        const val OWN_FROM = 12
    }
}
