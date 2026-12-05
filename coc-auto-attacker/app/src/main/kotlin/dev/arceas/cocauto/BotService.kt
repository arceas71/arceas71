package dev.arceas.cocauto

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The only component that touches or reads the screen. Every tap and every screenshot is refused
 * unless Clash of Clans is the active window (and the service config is also limited to that package).
 */
class BotService : AccessibilityService() {

    companion object {
        const val COC = "com.supercell.clashofclans"
        @Volatile var instance: BotService? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private val shotExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var engine: BotEngine? = null
    private var overlay: View? = null
    private var lastShot = 0L

    override fun onServiceConnected() {
        instance = this
        Bus.log("Accessibility service connected.")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() { stopBot("interrupted") }

    override fun onUnbind(intent: Intent?): Boolean {
        stopBot("service disabled")
        instance = null
        return super.onUnbind(intent)
    }

    /** Volume Down while the bot runs = emergency stop (the key still reaches the system). */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (Bus.running && event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && event.action == KeyEvent.ACTION_DOWN) {
            stopBot("Volume Down")
        }
        return false
    }

    fun isCoc(): Boolean {
        val root = rootInActiveWindow ?: return false
        val ok = root.packageName?.toString() == COC
        root.recycle()
        return ok
    }

    fun startBot(): Boolean {
        if (engine?.isAlive == true) return false
        val e = BotEngine(this)
        engine = e
        Bus.running = true
        showOverlay()
        e.start()
        return true
    }

    fun stopBot(reason: String) {
        val e = engine ?: return
        Bus.log("STOP requested ($reason)")
        e.requestStop()
    }

    fun onEngineFinished() {
        Bus.running = false
        engine = null
        main.post { removeOverlay() }
    }

    // ---- screen capture (AccessibilityService.takeScreenshot, API 30+, no MediaProjection) ----

    fun capture(): Bitmap? {
        if (!isCoc()) return null
        val wait = 400 - (SystemClock.elapsedRealtime() - lastShot)   // API limits screenshots to ~3/s
        if (wait > 0) SystemClock.sleep(wait)
        lastShot = SystemClock.elapsedRealtime()
        val latch = CountDownLatch(1)
        var out: Bitmap? = null
        takeScreenshot(Display.DEFAULT_DISPLAY, shotExecutor, object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                try {
                    val hb = result.hardwareBuffer
                    val hw = Bitmap.wrapHardwareBuffer(hb, result.colorSpace)
                    out = hw?.copy(Bitmap.Config.ARGB_8888, false)
                    hw?.recycle()
                    hb.close()
                } finally {
                    latch.countDown()
                }
            }

            override fun onFailure(errorCode: Int) { latch.countDown() }
        })
        latch.await(3, TimeUnit.SECONDS)
        return out
    }

    // ---- gestures ----

    fun tap(x: Float, y: Float, durationMs: Long = 40): Boolean {
        if (!isCoc()) return false
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        val latch = CountDownLatch(1)
        var ok = false
        val posted = dispatchGesture(gesture, object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) { ok = true; latch.countDown() }
            override fun onCancelled(g: GestureDescription?) { latch.countDown() }
        }, null)
        if (!posted) return false
        latch.await(2, TimeUnit.SECONDS)
        return ok
    }

    // ---- floating emergency stop (accessibility overlay: no extra permission) ----

    private fun showOverlay() {
        main.post {
            if (overlay != null) return@post
            val d = resources.displayMetrics.density
            val btn = Button(this).apply {
                text = "■ STOP"
                textSize = 13f
                setTextColor(Color.WHITE)
                setBackgroundColor(0xFFD32F2F.toInt())
                setOnClickListener { stopBot("STOP button") }
            }
            val lp = WindowManager.LayoutParams(
                (110 * d).toInt(), (40 * d).toInt(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            )
            lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            lp.y = (2 * d).toInt()
            (getSystemService(WINDOW_SERVICE) as WindowManager).addView(btn, lp)
            overlay = btn
        }
    }

    private fun removeOverlay() {
        val v = overlay ?: return
        try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(v) } catch (_: Exception) {}
        overlay = null
    }
}
