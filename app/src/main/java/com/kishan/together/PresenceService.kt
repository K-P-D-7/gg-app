package com.kishan.together

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class PresenceService : Service() {
    private var eventId = 100
    private val handler = Handler(Looper.getMainLooper())
    private val grab = ScreenGrab(this)

    /** Every minute: re-check whether the phone is in use (in case a screen event was missed) and send a "still here" ping. */
    private val tick = object : Runnable {
        override fun run() {
            val inUse = (getSystemService(POWER_SERVICE) as PowerManager).isInteractive && !locked()
            val t = SystemClock.elapsedRealtime()
            val up = SystemClock.uptimeMillis()
            // A real pause: over 2.5 min without a tick while in use, and the phone was awake the whole gap
            // (uptime stops during sleep, so a sleeping phone or a late screen-off event doesn't count).
            if (inUse && Repo.active && inUseSince > 0 && t - lastTick > 150_000 && (up - lastTickUp) > (t - lastTick) * 9 / 10) Repo.markFrozen()
            if (inUse) { lastTick = t; lastTickUp = up; grab.capture(false) }
            if (inUse != Repo.active) active(inUse) else Repo.beat()
            Repo.checkHides()
            handler.postDelayed(this, 60_000)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_USER_PRESENT -> { resetWatch(); active(true); grab.capture(true) }
                Intent.ACTION_SCREEN_ON -> { resetWatch(); if (!locked()) active(true); grab.capture(true) }
                Intent.ACTION_SCREEN_OFF -> active(false)
            }
        }
    }

    // Freeze detection: while the phone is in use the minute timer should fire every ~60 s.
    // If it didn't fire for over 2.5 minutes of continuous use, the system paused (froze) this app.
    private var inUseSince = 0L
    private var lastTick = 0L
    private var lastTickUp = 0L

    /** The screen just came on, so any gap before now was the phone being off, not a pause. */
    private fun resetWatch() {
        inUseSince = SystemClock.elapsedRealtime()
        lastTick = inUseSince
        lastTickUp = SystemClock.uptimeMillis()
    }

    private fun active(on: Boolean) {
        if (on && !Repo.active) resetWatch()
        if (!on) inUseSince = 0
        Repo.setActive(on)
    }

    private fun locked() = (getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("running", "Running", NotificationManager.IMPORTANCE_MIN))
        nm.createNotificationChannel(NotificationChannel("alerts", "Alerts", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel("chat", "Chat messages", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel("change", "Status & profile changes", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel("talk", "Wants to talk", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 300, 150, 300, 150, 300)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })

        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, "running")
            .setSmallIcon(android.R.drawable.presence_online)
            .setContentTitle("Presence is sharing your status")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            if (Build.VERSION.SDK_INT >= 30) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            startForeground(1, n, type)
        } else startForeground(1, n)

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(this, receiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)

        Repo.onEvent = { kind, text -> alert(kind, text) }
        Repo.start()
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        active(pm.isInteractive && !locked())
        handler.postDelayed(tick, 60_000)
    }

    /** Some phones kill the service when the app is swiped away; ask for a restart right away. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        KeepAlive.kick(this)
        super.onTaskRemoved(rootIntent)
    }

    private fun alert(kind: String, text: String) {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (kind == "chat") intent.putExtra("chat", true)
        val open = PendingIntent.getActivity(
            this, if (kind == "chat") 1 else 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(this, when (kind) { "talk" -> "talk"; "chat" -> "chat"; "change" -> "change"; else -> "alerts" })
            .setSmallIcon(android.R.drawable.presence_online)
            .setContentTitle(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(eventId++, n)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.hasExtra("projection") == true) {
            @Suppress("DEPRECATION")
            val data = intent.getParcelableExtra<Intent>("projection")
            val code = intent.getIntExtra("projectionResult", -1)
            if (data != null) grab.setup(code, data)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        unregisterReceiver(receiver)
        Repo.onEvent = null
        grab.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(ctx: Context) =
            ContextCompat.startForegroundService(ctx, Intent(ctx, PresenceService::class.java))
    }
}
