package app.blickwinkel

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import kotlin.math.abs

/** Lage des Handys im Raum. Hält kurz die Vergangenheit fest, weil das Kamerabild etwas hinterherhinkt. */
class PoseTracker(context: Context) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor = manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        ?: manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val times = LongArray(SIZE)
    private val poses = Array(SIZE) { FloatArray(9) }
    private var count = 0L
    private val raw = FloatArray(9)

    var displayRotation = Surface.ROTATION_0
    val available get() = sensor != null

    fun start() {
        sensor?.let { manager.registerListener(this, it, 5_000) }
    }

    fun stop() = manager.unregisterListener(this)

    @Synchronized
    override fun onSensorChanged(event: SensorEvent) {
        val i = (count % SIZE).toInt()
        SensorManager.getRotationMatrixFromVector(raw, event.values)
        // Achsen an die Bildschirmdrehung anpassen (Tablets sind „quer“ gebaut)
        val (x, y) = when (displayRotation) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        SensorManager.remapCoordinateSystem(raw, x, y, poses[i])
        times[i] = event.timestamp
        count++
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /** Lage zum Zeitpunkt [nanos] (Zeit seit Gerätestart). */
    @Synchronized
    fun at(nanos: Long): FloatArray? {
        if (count == 0L) return null
        var best = 0
        for (i in 0 until minOf(count, SIZE.toLong()).toInt()) {
            if (abs(times[i] - nanos) < abs(times[best] - nanos)) best = i
        }
        return poses[best].copyOf()
    }

    private companion object {
        const val SIZE = 128
    }
}
