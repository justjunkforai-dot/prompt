package com.transformer.anyformat.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.min

/** Tells how the phone is held, for as long as this is on the screen. */
@Composable internal fun Leans(tell: (Float, Float) -> Unit) {
    val view = LocalView.current
    LifecycleResumeEffect(Unit) {
        val senses = Senses(view.context, { view.display?.rotation ?: 0 }, tell)
        // First it opens, then it starts to feel.
        val begin = Runnable { senses.start() }
        view.postDelayed(begin, 600)
        onPauseOrDispose { view.removeCallbacks(begin); senses.stop(); tell(0f, 0f) }
    }
}

/** How the phone is held, compared with how it was held a few seconds ago. */
private class Senses(context: Context, private val turned: () -> Int, private val tell: (Float, Float) -> Unit) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor = manager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: manager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val turn = FloatArray(9)
    private var restX = Float.NaN; private var restY = 0f
    private var last = 0L

    fun start() { sensor?.let { manager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) } }
    fun stop() { manager?.unregisterListener(this) }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(turn, event.values)
        // Which way is up, seen from the phone.
        val x: Float; val y: Float
        when (turned()) {
            Surface.ROTATION_90 -> { x = -turn[7]; y = turn[6] }
            Surface.ROTATION_180 -> { x = -turn[6]; y = -turn[7] }
            Surface.ROTATION_270 -> { x = turn[7]; y = -turn[6] }
            else -> { x = turn[6]; y = turn[7] }
        }
        val time = if (last == 0L) 0f else (event.timestamp - last) / 1e9f
        last = event.timestamp
        if (restX.isNaN()) { restX = x; restY = y }
        val follow = min(1f, time / 2.5f)
        restX += (x - restX) * follow; restY += (y - restY) * follow
        tell(-(x - restX) * 2.3f, (y - restY) * 2.3f)
    }
}
