package dev.arceas.cocauto

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var statusTv: TextView
    private lateinit var logTv: TextView
    private val ui = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { refresh(); ui.postDelayed(this, 700) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun button(label: String, bg: Int, onClick: () -> Unit) = Button(this).apply {
        text = label
        setTextColor(Color.WHITE)
        setBackgroundColor(bg)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply { topMargin = dp(10) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(36), dp(20), dp(20))
        }
        root.addView(TextView(this).apply { text = "CoC Auto Attacker"; textSize = 22f; setTextColor(Color.BLACK) })
        statusTv = TextView(this).apply { textSize = 14f; setPadding(0, dp(8), 0, dp(4)) }
        root.addView(statusTv)

        root.addView(button("1. Enable accessibility service", 0xFF546E7A.toInt()) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(button("2. START (opens Clash of Clans)", 0xFF2E7D32.toInt()) { start() })
        root.addView(button("EMERGENCY STOP", 0xFFD32F2F.toInt()) {
            BotService.instance?.stopBot("STOP button in app")
        })

        root.addView(TextView(this).apply {
            text = "Open a war base preview or scouted base first. Stop any time: red STOP at the top of the game, " +
                "Volume Down, or this button. Automated play can get a Clash of Clans account banned."
            textSize = 12f
            setPadding(0, dp(12), 0, dp(8))
        })
        logTv = TextView(this).apply { textSize = 11f; typeface = android.graphics.Typeface.MONOSPACE; gravity = Gravity.START }
        root.addView(ScrollView(this).apply { addView(logTv) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun start() {
        val svc = BotService.instance
        if (svc == null) { Toast.makeText(this, "Enable the accessibility service first", Toast.LENGTH_LONG).show(); return }
        val launch = packageManager.getLaunchIntentForPackage(BotService.COC)
        if (launch == null) { Toast.makeText(this, "Clash of Clans is not installed", Toast.LENGTH_LONG).show(); return }
        startActivity(launch)
        if (!svc.startBot()) Toast.makeText(this, "Already running", Toast.LENGTH_SHORT).show()
    }

    private fun refresh() {
        val on = BotService.instance != null
        statusTv.text = when {
            Bus.running -> "Status: RUNNING"
            on -> "Status: ready (accessibility service on)"
            else -> "Status: accessibility service is OFF"
        }
        logTv.text = Bus.dump()
    }

    override fun onResume() { super.onResume(); ui.post(tick) }
    override fun onPause() { super.onPause(); ui.removeCallbacks(tick) }
}
