package com.yourorg.editorbenchmark

import android.os.Build
import androidx.benchmark.macro.*
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TARGET = "com.yourorg.appname.benchmark"
private val phone get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

private fun seed() {
    phone.wakeUp()
    phone.executeShellCommand("am start -W -n $TARGET/com.yourorg.appname.SeedActivity")
    phone.waitForIdle()
    phone.executeShellCommand("am force-stop $TARGET")
}

private fun MacrobenchmarkScope.openEditor() {
    startActivityAndWait()
    val fixture = phone.wait(Until.findObject(By.text("Scrub fixture")), 10000)
    checkNotNull(fixture) { "Fixture not visible. Unlock the benchmark device." }.click()
    check(phone.wait(Until.hasObject(By.desc("Play")), 10000)) { "Editor did not load" }
}

private fun scrub() {
    val play = checkNotNull(phone.findObject(By.desc("Play")))
    val row = play.visibleCenter.y + (80 * android.content.res.Resources.getSystem().displayMetrics.density).toInt()
    val left = phone.displayWidth / 5
    val right = phone.displayWidth - left
    check(phone.swipe(right, row, left, row, 80))
    check(phone.swipe(left, row, right, row, 80))
}

@RunWith(AndroidJUnit4::class)
class EditorBenchmark {
    @get:Rule val benchmark = MacrobenchmarkRule()
    @Before fun prepare() = seed()

    @Test fun coldStartup() = benchmark.measureRepeated(
        packageName = TARGET,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require),
        startupMode = StartupMode.COLD,
        iterations = 5,
        setupBlock = { pressHome() },
    ) { startActivityAndWait() }

    @Test fun pausedScrub() = benchmark.measureRepeated(
        packageName = TARGET,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require),
        iterations = 5,
        setupBlock = {
            killProcess()
            openEditor()
            Thread.sleep(4000)
        },
    ) { scrub() }
}

@RunWith(AndroidJUnit4::class)
class CaptureProfile {
    @get:Rule val profile = BaselineProfileRule()
    @Test fun editor() {
        seed()
        profile.collect(packageName = TARGET, filterPredicate = { it.contains("Lcom/yourorg/appname/") }) {
            pressHome()
            openEditor()
            scrub()
        }
    }
}
