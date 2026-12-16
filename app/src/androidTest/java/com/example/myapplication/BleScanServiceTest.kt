package com.example.myapplication

import android.Manifest
import android.bluetooth.le.ScanCallback
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 31)
class BleScanServiceTest {
    @Test
    fun scanContinuesAfterActivityClosesAndStopsAtFiveMinutes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val application = instrumentation.targetContext.applicationContext as HillBleApplication
        instrumentation.uiAutomation.grantRuntimePermission(application.packageName, Manifest.permission.BLUETOOTH_SCAN)
        val original = application.scan
        val clock = AtomicLong()
        val started = AtomicInteger()
        val stopped = AtomicInteger()
        val radio = object : BleScanRadio {
            override fun requirement() = Requirement.Ready
            override fun start(callback: ScanCallback): Boolean {
                started.incrementAndGet()
                return true
            }

            override fun stop(callback: ScanCallback) {
                stopped.incrementAndGet()
            }
        }
        val session = BleScanSession(application, radio, clock::get)
        try {
            ActivityScenario.launch(ComponentActivity::class.java).use { activity ->
                activity.onActivity {
                    application.scan = session
                    session.requestStart(emptySet())
                }
                await { started.get() == 1 }
                activity.moveToState(Lifecycle.State.CREATED)
            }

            clock.set(299_999L)
            SystemClock.sleep(700)
            assertEquals(0, stopped.get())
            instrumentation.runOnMainSync { assertTrue(session.scanning) }

            clock.set(300_000L)
            await { stopped.get() == 1 }
            assertEquals(1, started.get())
        } finally {
            instrumentation.runOnMainSync {
                session.stop()
                application.scan = original
            }
        }
    }

    private fun await(condition: () -> Boolean) {
        val limit = SystemClock.uptimeMillis() + 5_000L
        while (!condition() && SystemClock.uptimeMillis() < limit) SystemClock.sleep(25)
        assertTrue(condition())
    }
}
