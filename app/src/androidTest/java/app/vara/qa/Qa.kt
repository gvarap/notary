package app.vara.qa

import android.graphics.Rect
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import java.io.File

/** Screenshots, keyboard state and a log for the walkthrough on a real emulator. */
object Qa {
    val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    val device: UiDevice get() = UiDevice.getInstance(instrumentation)
    private val prefix: String get() = InstrumentationRegistry.getArguments().getString("qaPrefix") ?: "run"
    val dir: File get() = File(instrumentation.targetContext.getExternalFilesDir(null), "qa").apply { mkdirs() }

    fun log(msg: String) {
        Log.i("NotaryQA", msg)
        File(dir, "$prefix-log.txt").appendText(msg + "\n")
    }

    fun shot(name: String) {
        device.waitForIdle(2_000)
        Thread.sleep(500)
        val f = File(dir, "$prefix-$name.png")
        device.takeScreenshot(f, 0.5f, 70)
        log("shot $name")
    }

    fun imeShown(): Boolean {
        val out = device.executeShellCommand("dumpsys input_method")
        return out.contains("mInputShown=true") || out.contains("isInputViewShown=true") || out.contains("mIsInputViewShown=true")
    }

    fun waitForIme(shown: Boolean = true, ms: Long = 4_000): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (imeShown() == shown) return true
            Thread.sleep(150)
        }
        return imeShown() == shown
    }

    fun boundsOfText(text: String): Rect? = device.findObject(By.text(text))?.visibleBounds

    fun boundsOfDesc(desc: String): Rect? = device.findObject(By.desc(desc))?.visibleBounds

    val screen: Rect get() = Rect(0, 0, device.displayWidth, device.displayHeight)

    /** Records where things are, waits for the keyboard, and checks that nothing moved. */
    fun checkStillWhenKeyboardOpens(step: String, vararg texts: String): String {
        val before = texts.associateWith { boundsOfText(it) }
        val ime = waitForIme(true)
        device.waitForIdle(1_500)
        Thread.sleep(400)
        val after = texts.associateWith { boundsOfText(it) }
        val moved = texts.filter { before[it] != null && after[it] != null && before[it] != after[it] }
        val msg = "$step: keyboard shown=$ime, before=$before, after=$after, moved=$moved"
        log(msg)
        return if (moved.isEmpty()) "" else msg
    }
}
