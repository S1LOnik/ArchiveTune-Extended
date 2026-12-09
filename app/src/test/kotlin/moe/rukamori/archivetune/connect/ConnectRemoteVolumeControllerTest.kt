package moe.rukamori.archivetune.connect

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectRemoteVolumeControllerTest {
    @Test
    fun `steps volume with clamping and smooth optimistic state under rapid presses`() =
        runBlocking {
            val fakeNow = AtomicLong(1_000L)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val controller =
                    ConnectRemoteVolumeController(
                        nowMs = { fakeNow.get() },
                        scope = scope,
                        hudAutoDismissMs = 80L,
                        optimisticHoldMs = 2000L,
                    )
                val sent = mutableListOf<Float>()

                // Stale remoteVolume stays at 0.50f while user presses Volume Up 3 times rapidly
                controller.stepVolume(0.05f, "My PC", 0.50f) { sent += it }
                fakeNow.addAndGet(100L)
                controller.stepVolume(0.05f, "My PC", 0.50f) { sent += it }
                fakeNow.addAndGet(100L)
                controller.stepVolume(0.05f, "My PC", 0.50f) { sent += it }

                assertEquals(listOf(0.55f, 0.60f, 0.65f), sent)
                assertEquals(0.65f, controller.hudState.value?.volume)
                assertEquals("My PC", controller.hudState.value?.deviceName)
                assertTrue(controller.hudState.value?.isVisible == true)

                // Clamps at 1.0f and 0.0f
                repeat(10) {
                    fakeNow.addAndGet(50L)
                    controller.stepVolume(0.05f, "My PC", 0.50f) { sent += it }
                }
                assertEquals(1.0f, sent.last())

                repeat(25) {
                    fakeNow.addAndGet(50L)
                    controller.stepVolume(-0.05f, "My PC", 1.0f) { sent += it }
                }
                assertEquals(0.0f, sent.last())

                // HUD auto-dismisses after 80ms of inactivity
                delay(150L)
                assertNotNull(controller.hudState.value)
                assertFalse(controller.hudState.value!!.isVisible)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun `gates hardware volume interception strictly to remote mirroring without local playback`() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val controller = ConnectRemoteVolumeController(scope = scope)
                val sent = mutableListOf<Float>()

                // Not mirroring -> normal system volume
                assertFalse(
                    controller.handleHardwareVolumeKey(
                        delta = 0.05f,
                        isActionDown = true,
                        isActionUp = false,
                        isMirroring = false,
                        localIsPlaying = false,
                        targetDeviceName = "PC",
                        remoteVolume = 0.5f,
                        onSendVolume = { sent += it },
                    ),
                )
                // Local playback active -> normal system volume
                assertFalse(
                    controller.handleHardwareVolumeKey(
                        delta = 0.05f,
                        isActionDown = true,
                        isActionUp = false,
                        isMirroring = true,
                        localIsPlaying = true,
                        targetDeviceName = "PC",
                        remoteVolume = 0.5f,
                        onSendVolume = { sent += it },
                    ),
                )
                assertTrue(sent.isEmpty())

                // Mirroring active & local paused -> intercepts DOWN and UP, steps only on DOWN
                assertTrue(
                    controller.handleHardwareVolumeKey(
                        delta = 0.05f,
                        isActionDown = true,
                        isActionUp = false,
                        isMirroring = true,
                        localIsPlaying = false,
                        targetDeviceName = "PC",
                        remoteVolume = 0.5f,
                        onSendVolume = { sent += it },
                    ),
                )
                assertTrue(
                    controller.handleHardwareVolumeKey(
                        delta = 0.05f,
                        isActionDown = false,
                        isActionUp = true,
                        isMirroring = true,
                        localIsPlaying = false,
                        targetDeviceName = "PC",
                        remoteVolume = 0.5f,
                        onSendVolume = { sent += it },
                    ),
                )
                assertEquals(listOf(0.55f), sent)
            } finally {
                scope.cancel()
            }
        }
}
