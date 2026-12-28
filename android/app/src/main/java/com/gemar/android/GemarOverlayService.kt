package com.gemar.android

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import kotlin.math.cos
import kotlin.math.sin

class GemarOverlayService : Service() {
    private lateinit var windowManager: WindowManager
    private lateinit var root: FrameLayout
    private var expanded = false
    private var menuItems = listOf<View>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        root = FrameLayout(this)
        val size = dp(72)
        val params = WindowManager.LayoutParams(
            size,
            size,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(12)
            y = dp(110)
        }

        val ring = Button(this).apply {
            text = "G"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 20f
            setBackgroundResource(android.R.drawable.btn_star_big_on)
            setOnClickListener { toggleMenu() }
        }
        root.addView(ring, FrameLayout.LayoutParams(size, size).apply {
            gravity = Gravity.CENTER
        })
        root.setOnTouchListener(dragTouch(params))
        windowManager.addView(root, params)
        ring.animate().rotationBy(360f).setDuration(2400).withEndAction {
            ring.animate().rotationBy(360f).setDuration(2400).start()
        }.start()
    }

    private fun toggleMenu() {
        expanded = !expanded
        menuItems.forEach(windowManager::removeView)
        menuItems = emptyList()
        if (!expanded) return

        val options = listOf(
            "VOZ" to { launchGemar("voice") },
            "CHAT" to { launchGemar("chat") },
            "CAM" to { startActivity(Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }) },
            "CAP" to { GemarBridge.takeScreenshot() },
            "ABRIR" to { launchGemar("panel") },
            "AJUSTES" to { launchGemar("panel") }
        )
        options.forEachIndexed { index, (label, action) ->
            val button = Button(this).apply {
                text = label
                textSize = 9f
                setTextColor(0xFFFFFFFF.toInt())
                setBackgroundColor(0xFF6D28D9.toInt())
                setOnClickListener { action(); toggleMenu() }
            }
            val angle = Math.toRadians((120 + index * 48).toDouble())
            val distance = dp(82)
            val itemParams = WindowManager.LayoutParams(
                dp(58), dp(58),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = dp(12) + (cos(angle) * distance).toInt()
                y = dp(110) + (sin(angle) * distance).toInt()
            }
            windowManager.addView(button, itemParams)
            menuItems = menuItems + button
        }
    }

    private fun launchGemar(tab: String) {
        startActivity(Intent(this, MainActivity::class.java).apply {
            putExtra("gemar_tab", tab)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        })
    }

    private fun dragTouch(params: WindowManager.LayoutParams) =
        object : View.OnTouchListener {
            private var downX = 0
            private var downY = 0
            private var startX = 0
            private var startY = 0

            override fun onTouch(view: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX.toInt()
                        downY = event.rawY.toInt()
                        startX = params.x
                        startY = params.y
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = startX + (downX - event.rawX.toInt())
                        params.y = startY + (event.rawY.toInt() - downY)
                        windowManager.updateViewLayout(root, params)
                    }
                }
                return false
            }
        }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        menuItems.forEach { runCatching { windowManager.removeView(it) } }
        runCatching { windowManager.removeView(root) }
        super.onDestroy()
    }
}
