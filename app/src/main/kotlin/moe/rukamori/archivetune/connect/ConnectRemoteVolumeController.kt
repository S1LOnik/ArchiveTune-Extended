package moe.rukamori.archivetune.connect

import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Manages optimistic remote PC volume stepping and floating HUD state when hardware
 * volume buttons are intercepted during remote mirroring.
 */
class ConnectRemoteVolumeController
    internal constructor(
        private val nowMs: () -> Long = System::currentTimeMillis,
        private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        private val hudAutoDismissMs: Long = DEFAULT_HUD_AUTO_DISMISS_MS,
        private val optimisticHoldMs: Long = DEFAULT_OPTIMISTIC_HOLD_MS,
    ) {
        data class RemoteVolumeHudState(
            val deviceName: String,
            val volume: Float,
            val isVisible: Boolean = true,
        )

        private val _hudState = MutableStateFlow<RemoteVolumeHudState?>(null)
        val hudState: StateFlow<RemoteVolumeHudState?> = _hudState.asStateFlow()

        private var optimisticVolume: Float? = null
        private var lastStepAtMs: Long = 0L
        private var dismissJob: Job? = null

        fun stepVolume(
            delta: Float,
            targetDeviceName: String,
            remoteVolume: Float,
            onSendVolume: (Float) -> Unit,
        ): Float {
            val now = nowMs()
            val baseVolume =
                if (optimisticVolume != null && (now - lastStepAtMs) < optimisticHoldMs) {
                    optimisticVolume!!
                } else {
                    remoteVolume.coerceIn(0f, 1f)
                }

            // Round to nearest percent to prevent IEEE-754 drift across repeated 0.05f steps.
            val stepped = ((baseVolume + delta) * 100f).roundToInt() / 100f
            val clamped = stepped.coerceIn(0f, 1f)

            optimisticVolume = clamped
            lastStepAtMs = now
            _hudState.value =
                RemoteVolumeHudState(
                    deviceName = targetDeviceName,
                    volume = clamped,
                    isVisible = true,
                )

            dismissJob?.cancel()
            dismissJob =
                scope.launch {
                    delay(hudAutoDismissMs)
                    dismissHud()
                }

            onSendVolume(clamped)
            return clamped
        }

        fun onRemoteVolumeObserved(remoteVolume: Float) {
            val now = nowMs()
            if ((now - lastStepAtMs) >= optimisticHoldMs) {
                optimisticVolume = null
            } else {
                // If remote caught up to our optimistic value, clear hold smoothly.
                val opt = optimisticVolume
                if (opt != null && kotlin.math.abs(opt - remoteVolume) < 0.01f) {
                    optimisticVolume = null
                }
            }
        }

        fun dismissHud() {
            dismissJob?.cancel()
            dismissJob = null
            _hudState.value = _hudState.value?.copy(isVisible = false)
        }

        fun currentDisplayVolume(remoteVolume: Float): Float {
            val now = nowMs()
            val opt = optimisticVolume
            return if (opt != null && (now - lastStepAtMs) < optimisticHoldMs) {
                opt
            } else {
                remoteVolume.coerceIn(0f, 1f)
            }
        }

        /**
         * Handles hardware volume key events during active remote mirroring.
         * Returns `true` if the event was consumed (remote PC volume adjusted or matching ACTION_UP),
         * or `false` if normal local system volume handling should proceed.
         */
        fun handleHardwareVolumeKey(
            delta: Float,
            isActionDown: Boolean,
            isActionUp: Boolean,
            isMirroring: Boolean,
            localIsPlaying: Boolean,
            targetDeviceName: String,
            remoteVolume: Float,
            onSendVolume: (Float) -> Unit,
        ): Boolean {
            if (!isMirroring || localIsPlaying) return false
            if (isActionDown) {
                stepVolume(
                    delta = delta,
                    targetDeviceName = targetDeviceName,
                    remoteVolume = remoteVolume,
                    onSendVolume = onSendVolume,
                )
                return true
            }
            return isActionUp
        }

        companion object {
            const val VOLUME_STEP = 0.05f
            const val DEFAULT_HUD_AUTO_DISMISS_MS = 1500L
            const val DEFAULT_OPTIMISTIC_HOLD_MS = 2000L
        }
    }
