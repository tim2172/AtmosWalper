package com.atmos.engine.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.view.Surface
import android.view.WindowManager
import kotlin.math.exp

class Tilt(context: Context, private val handler: Handler) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val window = context.getSystemService(WindowManager::class.java)
    private var running = false
    private var calibrated = false
    private var baseX = 0f
    private var baseY = 0f
    private var gravityX = 0f
    private var gravityY = 0f
    private var previous = 0L
    private var fusedX = 0f
    private var fusedY = 0f
    var x = 0f
        private set
    var y = 0f
        private set

    fun setRunning(value: Boolean) {
        if (running == value) return
        running = value
        if (value) {
            calibrate()
            manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { manager.registerListener(this, it, 25000, handler) }
            manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { manager.registerListener(this, it, 20000, handler) }
        } else {
            manager.unregisterListener(this)
            calibrate()
        }
    }

    fun calibrate() {
        calibrated = false; previous = 0; fusedX = 0f; fusedY = 0f; x = 0f; y = 0f
    }

    @Suppress("DEPRECATION")
    override fun onSensorChanged(event: SensorEvent) {
        if (!running) return
        if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            val ax = event.values[0] / SensorManager.GRAVITY_EARTH
            val ay = event.values[1] / SensorManager.GRAVITY_EARTH
            if (!calibrated) {
                baseX = ax; baseY = ay; gravityX = ax; gravityY = ay
                calibrated = true
            }
            gravityX += (ax - gravityX) * .16f
            gravityY += (ay - gravityY) * .16f
            fusedX += ((gravityX - baseX) * 1.9f - fusedX) * .115f
            fusedY += ((gravityY - baseY) * 1.9f - fusedY) * .115f
        } else {
            val dt = if (previous == 0L) 0f else ((event.timestamp - previous) * 1e-9f).coerceIn(0f, .05f)
            previous = event.timestamp
            val attenuation = exp(-dt * .36f)
            fusedX = (fusedX - event.values[1] * dt * .68f) * attenuation
            fusedY = (fusedY + event.values[0] * dt * .68f) * attenuation
        }
        val fx = fusedX.coerceIn(-1f, 1f)
        val fy = fusedY.coerceIn(-1f, 1f)
        when (window.defaultDisplay.rotation) {
            Surface.ROTATION_90 -> { x += (-fy - x) * .20f; y += (fx - y) * .20f }
            Surface.ROTATION_180 -> { x += (-fx - x) * .20f; y += (-fy - y) * .20f }
            Surface.ROTATION_270 -> { x += (fy - x) * .20f; y += (-fx - y) * .20f }
            else -> { x += (fx - x) * .20f; y += (fy - y) * .20f }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
