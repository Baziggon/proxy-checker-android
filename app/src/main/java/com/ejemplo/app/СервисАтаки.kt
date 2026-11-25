package com.ejemplo.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/**
 * Foreground Service для удержания фоновой активности, Wakelock и WifiLock,
 * чтобы Android не гасил сокеты и сетевой стек при выключении экрана или сворачивании.
 */
class СервисАтаки : Service() {

    companion object {
        const val КАНАЛ_ID = "hefesto_stress_service"
        const val ДЕЙСТВИЕ_СТАРТ = "com.ejemplo.app.START_STRESS"
        const val ДЕЙСТВИЕ_СТОП = "com.ejemplo.app.STOP_STRESS"

        fun запустить(контекст: Context) {
            val intent = Intent(контекст, СервисАтаки::class.java).apply {
                action = ДЕЙСТВИЕ_СТАРТ
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    контекст.startForegroundService(intent)
                } else {
                    контекст.startService(intent)
                }
            } catch (_: Exception) {}
        }

        fun остановить(контекст: Context) {
            val intent = Intent(контекст, СервисАтаки::class.java).apply {
                action = ДЕЙСТВИЕ_СТОП
            }
            try {
                контекст.startService(intent)
            } catch (_: Exception) {}
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        создатьКанал()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ДЕЙСТВИЕ_СТОП) {
            снятьБлокировки()
            stopForeground(true)
            stopSelf()
            return START_NOT_STICKY
        }

        захватитьБлокировки()
        val notification = собратьУведомление("Проверка прокси активна в фоне...")
        startForeground(1001, notification)
        return START_STICKY
    }

    override fun onDestroy() {
        снятьБлокировки()
        super.onDestroy()
    }

    private fun захватитьБлокировки() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Hefesto::StressWakeLock")?.apply {
                    setReferenceCounted(false)
                    acquire(2 * 60 * 60 * 1000L) // максимум на 2 часа
                }
            }
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                @Suppress("DEPRECATION")
                wifiLock = wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Hefesto::StressWifiLock")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } catch (_: Exception) {}
    }

    private fun снятьБлокировки() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
            wifiLock?.let { if (it.isHeld) it.release() }
            wifiLock = null
        } catch (_: Exception) {}
    }

    private fun создатьКанал() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                КАНАЛ_ID,
                "Служба проверки прокси",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Удержание сетевого соединения и процессора во время проверки прокси"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun собратьУведомление(текст: String): Notification {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, КАНАЛ_ID)
                .setContentTitle("Чекер прокси")
                .setContentText(текст)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Чекер прокси")
                .setContentText(текст)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setOngoing(true)
                .build()
        }
    }
}
