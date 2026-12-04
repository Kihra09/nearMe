package com.offlinemsg

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.offlinemsg.data.AppDb
import kotlinx.coroutines.*
import kotlin.math.abs

/** Floating chat head showing total unread. Drag it; tap it to open nearMe. Needs "display over other apps". */
class ChatHeadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wm: WindowManager? = null
    private var head: TextView? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startFg()
        val w = getSystemService(WINDOW_SERVICE) as WindowManager
        wm = w
        val tv = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.WHITE)
            textSize = 14f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(22, 22, 22, 22)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFFFF3D9A.toInt())
                setStroke(4, 0xFF805980.toInt())
            }
            text = "nM"
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = 300 }
        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f; var moved = false
        tv.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = lp.x; sy = lp.y; tx = e.rawX; ty = e.rawY; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - tx).toInt(); val dy = (e.rawY - ty).toInt()
                    if (abs(dx) > 12 || abs(dy) > 12) moved = true
                    lp.x = sx + dx; lp.y = sy + dy
                    w.updateViewLayout(tv, lp); true
                }
                MotionEvent.ACTION_UP -> { if (!moved) openApp(); true }
                else -> false
            }
        }
        try {
            w.addView(tv, lp)
        } catch (e: Exception) {
            stopSelf(); return
        }
        head = tv
        scope.launch {
            AppDb.get(applicationContext).messages().unreadCounts().collect { rows ->
                val n = rows.sumOf { it.n }
                tv.text = if (n > 0) n.toString() else "nM"
            }
        }
    }

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("head", "Chat head", NotificationManager.IMPORTANCE_MIN))
        val n = NotificationCompat.Builder(this, "head")
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("nearMe chat head")
            .setContentText("Shows unread messages")
            .setOngoing(true).build()
        ServiceCompat.startForeground(this, 2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    override fun onDestroy() {
        scope.cancel()
        head?.let { runCatching { wm?.removeView(it) } }
        super.onDestroy()
    }

    companion object {
        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, ChatHeadService::class.java))
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, ChatHeadService::class.java)) }
    }
}
