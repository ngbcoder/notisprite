package com.notisprite.app.managers

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import com.notisprite.app.views.PixelSpriteView
import timber.log.Timber
import kotlin.random.Random

/** Next burn-in offset component in `[-maxOffsetPx, maxOffsetPx]`. Pure, for tests. */
internal fun nextBurnInOffset(
    random: Random,
    maxOffsetPx: Int = OverlayProtectionManager.MAX_OFFSET_PX,
): Int {
    require(maxOffsetPx >= 0) { "maxOffsetPx must be >= 0, was $maxOffsetPx" }
    return random.nextInt(-maxOffsetPx, maxOffsetPx + 1)
}

/**
 * AMOLED burn-in and pocket protections for the sprite overlay (design §5.2,
 * milestone M4).
 *
 * Burn-in: applies a fresh random ±5px draw offset to every live sprite view
 * from [spriteViewsProvider] when started (each alert therefore lands on
 * slightly different pixels — alerts are short, so per-alert randomisation is
 * what actually spreads wear) and re-randomises every [SHIFT_INTERVAL_MS]
 * while running. Offsets are absolute within ±5px of centre, never a
 * cumulative random walk, so the sprite cannot wander off-screen;
 * [PixelSpriteView] additionally clamps at draw time.
 *
 * Proximity: while the sensor reports the device covered (pocket/face-down),
 * rendering is gated off via [onRenderingGated] and resumes when uncovered,
 * per §5.2. Registration is synced with [start]/[stop] by the owner
 * (`OverlayManager`, on overlay attach/detach) so no listener leaks.
 */
class OverlayProtectionManager(
    private val sensorManager: SensorManager,
    private val spriteViewsProvider: () -> List<PixelSpriteView>,
    private val onRenderingGated: (gated: Boolean) -> Unit,
    private val random: Random = Random.Default,
) : SensorEventListener {
    private val proximitySensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val handler = Handler(Looper.getMainLooper())

    /** True while the proximity sensor reports the display covered. */
    var isRenderingGated: Boolean = false
        private set

    /** Current burn-in offset; newly created sprite views should adopt it. */
    var currentOffsetX: Int = 0
        private set

    var currentOffsetY: Int = 0
        private set

    private var started = false

    private val burnInRunnable =
        object : Runnable {
            override fun run() {
                applyNewOffset()
                handler.postDelayed(this, SHIFT_INTERVAL_MS)
            }
        }

    /** Registers the proximity listener (if present) and starts the offset timer. Idempotent. */
    fun start() {
        if (started) return
        started = true
        applyNewOffset()
        handler.postDelayed(burnInRunnable, SHIFT_INTERVAL_MS)
        val sensor = proximitySensor
        if (sensor == null) {
            Timber.d("No proximity sensor on this device; rendering gate unavailable")
        } else if (!sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)) {
            Timber.w("Failed to register proximity sensor listener")
        }
    }

    /**
     * Unregisters the sensor, cancels the offset timer, and resets the sprite
     * offset/gate. Never notifies [onRenderingGated]: teardown is not a
     * sensor event, and the owner resets visibility itself.
     */
    fun stop() {
        if (!started) return
        started = false
        handler.removeCallbacks(burnInRunnable)
        proximitySensor?.let { sensor -> sensorManager.unregisterListener(this, sensor) }
        isRenderingGated = false
        currentOffsetX = 0
        currentOffsetY = 0
        spriteViewsProvider().forEach { view ->
            view.spriteOffsetX = 0
            view.spriteOffsetY = 0
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val sensor = proximitySensor ?: return
        val distance = event?.values?.getOrNull(0) ?: return
        val covered = distance < sensor.maximumRange
        if (covered != isRenderingGated) {
            isRenderingGated = covered
            Timber.d("Proximity %s; rendering gated=%s", if (covered) "covered" else "uncovered", covered)
            onRenderingGated(covered)
        }
    }

    override fun onAccuracyChanged(
        sensor: Sensor?,
        accuracy: Int,
    ) {
        // Accuracy changes do not affect the binary covered/uncovered gate.
    }

    /** Applies a fresh random offset now (e.g. a new alert while already attached). */
    fun refreshOffset() {
        applyNewOffset()
    }

    private fun applyNewOffset() {
        currentOffsetX = nextBurnInOffset(random)
        currentOffsetY = nextBurnInOffset(random)
        spriteViewsProvider().forEach { view ->
            view.spriteOffsetX = currentOffsetX
            view.spriteOffsetY = currentOffsetY
        }
    }

    companion object {
        const val MAX_OFFSET_PX = 5
        const val SHIFT_INTERVAL_MS = 60_000L
    }
}
