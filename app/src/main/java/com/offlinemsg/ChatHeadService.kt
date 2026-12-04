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
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.offlinemsg.crypto.Identity
import com.offlinemsg.data.AppDb
import com.offlinemsg.data.ContactEntity
import com.offlinemsg.data.MessageEntity
import com.offlinemsg.data.Repo
import kotlinx.coroutines.*
import kotlin.math.abs

/**
 * Chat head: a floating friend avatar (unread badge). Tap = open a small chat window that floats over
 * other apps, so you can keep using the phone. Tap the title to switch friend. Needs "display over other apps".
 * Colours: NSO / POLLYGRID window style.
 */
class ChatHeadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var wm: WindowManager
    private lateinit var bubble: FrameLayout
    private lateinit var bubbleLp: WindowManager.LayoutParams
    private lateinit var panel: LinearLayout
    private lateinit var panelLp: WindowManager.LayoutParams
    private lateinit var letter: TextView
    private lateinit var badge: TextView
    private lateinit var title: TextView
    private lateinit var msgBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private var panelShown = false
    private var chatCode: String? = null
    private var contacts: List<ContactEntity> = emptyList()
    private var msgJob: Job? = null

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun box(fill: Int, stroke: Int, w: Int) = GradientDrawable().apply { setColor(fill); setStroke(dp(w), stroke) }
    private fun btn(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label; setTextColor(0xFF2A2670.toInt()); textSize = 13f; setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
        background = box(0xFFDCCBF7.toInt(), 0xFF805980.toInt(), 2); setPadding(dp(8), dp(3), dp(8), dp(3))
        setOnClickListener { onClick() }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startFg()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        try { buildBubble(); buildPanel() } catch (e: Exception) { stopSelf(); return }
        try { wm.addView(bubble, bubbleLp) } catch (e: Exception) { stopSelf(); return }
        val db = AppDb.get(applicationContext)
        val me = Identity.get(applicationContext).body
        scope.launch { db.contacts().all().collect { contacts = it.filter { c -> c.friendCode != me } } }
        scope.launch {
            db.messages().unreadCounts().collect { rows ->
                val total = rows.sumOf { it.n }
                badge.text = total.toString()
                badge.visibility = if (total > 0) View.VISIBLE else View.GONE
                // with the window closed, jump the head to whoever just wrote to you
                if (!panelShown) rows.filter { it.n > 0 && it.friendCode != me }.maxByOrNull { it.n }
                    ?.let { if (it.friendCode != chatCode) pick(it.friendCode) }
            }
        }
        if (contacts.isNotEmpty()) pick(contacts.first().friendCode)
    }

    private fun pick(code: String) {
        chatCode = code
        val c = contacts.firstOrNull { it.friendCode == code }
        val name = c?.nickname ?: "Friend"
        letter.text = name.take(1).uppercase()
        val tints = listOf(0xFFFF6EB4.toInt(), 0xFFA678FF.toInt(), 0xFF6EC9FF.toInt(), 0xFFFF3D9A.toInt())
        letter.background = box(tints[abs(name.hashCode()) % tints.size], 0xFF805980.toInt(), 3)
        title.text = name
        msgJob?.cancel()
        val db = AppDb.get(applicationContext)
        msgJob = scope.launch {
            db.messages().forContact(code).collect { list ->
                render(list)
                if (panelShown) Repo.markRead(db, code)
            }
        }
    }

    private fun cycle() {
        if (contacts.isEmpty()) return
        val i = contacts.indexOfFirst { it.friendCode == chatCode }
        pick(contacts[(i + 1) % contacts.size].friendCode)
    }

    private fun render(list: List<MessageEntity>) {
        msgBox.removeAllViews()
        list.takeLast(40).forEach { m ->
            val tv = TextView(this).apply {
                text = when {
                    m.bodyText.startsWith("img:") -> "[photo]"
                    m.bodyText.startsWith("sticker:") -> m.bodyText.removePrefix("sticker:")
                    else -> m.bodyText
                }
                textSize = 13f
                setTypeface(Typeface.MONOSPACE)
                setTextColor(if (m.isOutgoing) 0xFF123318.toInt() else 0xFF2A2670.toInt())
                background = box(if (m.isOutgoing) 0xFF52E85C.toInt() else 0xFFCCE2FF.toInt(), 0xFF805980.toInt(), 2)
                setPadding(dp(8), dp(5), dp(8), dp(5))
                maxWidth = dp(200)
            }
            msgBox.addView(tv, LinearLayout.LayoutParams(WRAP, WRAP).apply {
                gravity = if (m.isOutgoing) Gravity.END else Gravity.START
                topMargin = dp(6)
            })
        }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun togglePanel() {
        if (panelShown) {
            runCatching { wm.removeView(panel) }
            panelShown = false
        } else {
            panelLp.x = bubbleLp.x.coerceAtLeast(0)
            panelLp.y = (bubbleLp.y + dp(64)).coerceAtLeast(0)
            try { wm.addView(panel, panelLp) } catch (e: Exception) { return }
            panelShown = true
            chatCode?.let { code -> scope.launch { Repo.markRead(AppDb.get(applicationContext), code) } }
        }
    }

    private fun buildBubble() {
        letter = TextView(this).apply {
            gravity = Gravity.CENTER; setTextColor(0xFFFFFFFF.toInt()); textSize = 20f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD); text = "nM"
            background = box(0xFFFF6EB4.toInt(), 0xFF805980.toInt(), 3)
        }
        badge = TextView(this).apply {
            gravity = Gravity.CENTER; setTextColor(0xFFFFFFFF.toInt()); textSize = 10f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD); background = box(0xFFFF3D9A.toInt(), 0xFF805980.toInt(), 2)
            setPadding(dp(4), 0, dp(4), 0); visibility = View.GONE
        }
        bubble = FrameLayout(this)
        bubble.addView(letter, FrameLayout.LayoutParams(dp(56), dp(56)))
        bubble.addView(badge, FrameLayout.LayoutParams(WRAP, dp(18), Gravity.END or Gravity.TOP))
        bubbleLp = WindowManager.LayoutParams(WRAP, WRAP, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START; x = 0; y = dp(300)
        }
        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f; var moved = false
        bubble.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = bubbleLp.x; sy = bubbleLp.y; tx = e.rawX; ty = e.rawY; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - tx).toInt(); val dy = (e.rawY - ty).toInt()
                    if (abs(dx) > 12 || abs(dy) > 12) moved = true
                    bubbleLp.x = sx + dx; bubbleLp.y = sy + dy
                    wm.updateViewLayout(bubble, bubbleLp); true
                }
                MotionEvent.ACTION_UP -> { if (!moved) togglePanel(); true }
                else -> false
            }
        }
    }

    private fun buildPanel() {
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = box(0xFFF09AEB.toInt(), 0xFF805980.toInt(), 2)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF5B3FD6.toInt()); setPadding(dp(8), dp(6), dp(6), dp(6))
        }
        title = TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt()); textSize = 14f; setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            text = "nearMe"; setOnClickListener { cycle() }
        }
        bar.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(btn("_") { togglePanel() })
        panel.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP))

        msgBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(4)) }
        scroll = ScrollView(this).apply { addView(msgBox) }
        panel.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        input = EditText(this).apply {
            hint = "message"; textSize = 13f; setTypeface(Typeface.MONOSPACE); setTextColor(0xFF2A2670.toInt())
            setHintTextColor(0x882A2670.toInt()); maxLines = 3
            background = box(0xFFFFFFFF.toInt(), 0xFF805980.toInt(), 2); setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        row.addView(input, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(btn("SEND") {
            val t = input.text.toString().trim()
            if (t.isNotEmpty()) {
                input.setText("")
                val code = chatCode ?: return@btn
                scope.launch { Repo.send(applicationContext, code, t) }
            }
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(6) })
        panel.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))

        panelLp = WindowManager.LayoutParams(dp(290), dp(360), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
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
            .setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build()
        ServiceCompat.startForeground(this, 2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    override fun onDestroy() {
        msgJob?.cancel()
        scope.cancel()
        runCatching { if (panelShown) wm.removeView(panel) }
        runCatching { wm.removeView(bubble) }
        super.onDestroy()
    }

    companion object {
        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, ChatHeadService::class.java))
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, ChatHeadService::class.java)) }
    }
}
