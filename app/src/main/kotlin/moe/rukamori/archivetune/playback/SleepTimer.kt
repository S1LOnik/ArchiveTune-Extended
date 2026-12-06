/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import kotlin.math.sqrt
import kotlin.time.Duration.Companion.minutes

class SleepTimer(
    private val scope: CoroutineScope,
    val player: Player,
    private val service: MusicService,
) : Player.Listener,
    SensorEventListener {
    companion object {
        const val FADE_OUT_DURATION_MS = 30_000L
        private const val FADE_TICK_MS = 150L
        const val SHAKE_EXTEND_MINUTES = 15
        private const val SHAKE_G_THRESHOLD = 2.25f
        private const val SHAKE_COOLDOWN_MS = 3_000L
        private const val SHAKE_ARM_DELAY_MS = 1_000L
    }

    private var sleepTimerJob: Job? = null
    var triggerTime by mutableLongStateOf(-1L)
        private set
    var pauseWhenSongEnd by mutableStateOf(false)
        private set
    var isFadingOut by mutableStateOf(false)
        private set
    val isActive: Boolean
        get() = triggerTime != -1L || pauseWhenSongEnd

    private val sensorManager: SensorManager? by lazy {
        service.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }
    private val accelerometer: Sensor? by lazy {
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    }
    private var shakeListenerRegistered = false
    private var lastShakeTimestampMs = 0L
    private var armedAfterMs = 0L

    fun start(minute: Int) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        isFadingOut = false
        service.setSleepTimerVolumeFactor(1f)
        if (minute == -1) {
            triggerTime = -1L
            pauseWhenSongEnd = true
            unregisterShakeListener()
        } else {
            pauseWhenSongEnd = false
            triggerTime = System.currentTimeMillis() + minute.minutes.inWholeMilliseconds
            armedAfterMs = System.currentTimeMillis() + SHAKE_ARM_DELAY_MS
            registerShakeListener()
            launchCountdownJob()
        }
    }

    fun extend(minutes: Int = SHAKE_EXTEND_MINUTES) {
        if (minutes <= 0) return
        val addedMs = minutes.minutes.inWholeMilliseconds
        if (pauseWhenSongEnd || triggerTime <= 0L) {
            start(minutes)
            return
        }
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        isFadingOut = false
        service.setSleepTimerVolumeFactor(1f)
        val baseTime = maxOf(triggerTime, System.currentTimeMillis())
        triggerTime = baseTime + addedMs
        armedAfterMs = System.currentTimeMillis() + SHAKE_ARM_DELAY_MS
        registerShakeListener()
        launchCountdownJob()
    }

    fun clear() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        pauseWhenSongEnd = false
        triggerTime = -1L
        isFadingOut = false
        service.setSleepTimerVolumeFactor(1f)
        unregisterShakeListener()
    }

    private fun launchCountdownJob() {
        sleepTimerJob =
            scope.launch {
                while (true) {
                    val remaining = triggerTime - System.currentTimeMillis()
                    if (remaining <= 0L) {
                        isFadingOut = false
                        service.setSleepTimerVolumeFactor(1f)
                        service.pauseFromSleepTimer()
                        break
                    }
                    if (remaining <= FADE_OUT_DURATION_MS) {
                        isFadingOut = true
                        val linear = (remaining.toFloat() / FADE_OUT_DURATION_MS).coerceIn(0f, 1f)
                        // Quadratic curve sounds perceptually smooth as volume approaches silence.
                        service.setSleepTimerVolumeFactor(linear * linear)
                        delay(FADE_TICK_MS)
                    } else {
                        if (isFadingOut) {
                            isFadingOut = false
                            service.setSleepTimerVolumeFactor(1f)
                        }
                        val nextCheckDelay = (remaining - FADE_OUT_DURATION_MS).coerceAtMost(1_000L)
                        delay(nextCheckDelay)
                    }
                }
            }
    }

    private fun registerShakeListener() {
        if (shakeListenerRegistered) return
        val sensor = accelerometer ?: return
        val manager = sensorManager ?: return
        shakeListenerRegistered = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    }

    private fun unregisterShakeListener() {
        if (!shakeListenerRegistered) return
        sensorManager?.unregisterListener(this)
        shakeListenerRegistered = false
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        if (triggerTime <= 0L || pauseWhenSongEnd) return

        val now = System.currentTimeMillis()
        if (now < armedAfterMs || now - lastShakeTimestampMs < SHAKE_COOLDOWN_MS) return

        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val gForce = sqrt((x * x + y * y + z * z).toDouble()).toFloat() / SensorManager.GRAVITY_EARTH
        if (gForce < SHAKE_G_THRESHOLD) return

        lastShakeTimestampMs = now
        extend(SHAKE_EXTEND_MINUTES)
        vibrateOnExtend()
        Handler(Looper.getMainLooper()).post {
            Toast
                .makeText(
                    service,
                    service.getString(R.string.sleep_timer_extended_shake, SHAKE_EXTEND_MINUTES),
                    Toast.LENGTH_SHORT,
                ).show()
        }
    }

    override fun onAccuracyChanged(
        sensor: Sensor?,
        accuracy: Int,
    ) = Unit

    private fun vibrateOnExtend() {
        runCatching {
            val vibrator =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (service.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    service.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
            if (vibrator?.hasVibrator() == true) {
                vibrator.vibrate(VibrationEffect.createOneShot(60L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }

    override fun onMediaItemTransition(
        mediaItem: MediaItem?,
        reason: Int,
    ) {
        if (pauseWhenSongEnd) {
            service.pauseFromSleepTimer()
        }
    }

    override fun onPlaybackStateChanged(
        @Player.State playbackState: Int,
    ) {
        if (playbackState == Player.STATE_ENDED && pauseWhenSongEnd) {
            service.pauseFromSleepTimer()
        }
    }
}
