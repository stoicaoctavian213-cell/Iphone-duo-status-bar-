package com.example.ringstatusbar

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.TargetApi
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.view.Gravity
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import kotlin.math.abs
import kotlin.math.roundToInt

class OverlayService : Service() {

    companion object {
        const val ACTION_UPDATE_LAYOUT = "com.example.ringstatusbar.ACTION_UPDATE_LAYOUT"

        /** true, пока оверлей реально добавлен на экран. */
        @Volatile
        var isRunning = false
            private set
    }

    private lateinit var wm: WindowManager
    private lateinit var view: StatusBarView
    private lateinit var lp: WindowManager.LayoutParams
    private val handler = Handler(Looper.getMainLooper())
    private var animator: ValueAnimator? = null

    // 0 = обычный iOS-статус-бар (с процентом в батарее), 1 = кольцо
    private var mode = 0
    private var isAdded = false
    private var netRegistered = false
    private var signalRegistered = false
    private var telephonyCb: Any? = null
    private var phoneListener: PhoneStateListener? = null

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, i: Intent) {
            if (!::view.isInitialized) return
            val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).let { if (it > 0) it else 100 }
            val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            if (l >= 0) {
                val f = (l / sc.toFloat()).coerceIn(0f, 1f)
                view.batteryLevel = f
                view.batteryPercent = (f * 100f).roundToInt().coerceIn(0, 100)
                view.isCharging = st == BatteryManager.BATTERY_STATUS_CHARGING
                view.isPlugged = plugged != 0
            }
        }
    }

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) {
            handler.post {
                if (::view.isInitialized) view.wifiOn = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            }
        }

        override fun onLost(n: Network) {
            handler.post {
                if (::view.isInitialized) view.wifiOn = false
            }
        }
    }

    @TargetApi(31)
    private inner class SignalCallback : TelephonyCallback(),
        TelephonyCallback.SignalStrengthsListener {
        override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
            view.signalLevel = signalStrength.level
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Сервис запущен через startForegroundService — startForeground обязателен в любом случае,
        // иначе система убьёт приложение (ForegroundServiceDidNotStartInTimeException).
        startAsForeground()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        view = StatusBarView(this).apply {
            bgColor = Color.TRANSPARENT
            onBarClick = { cycleMode() }
        }

        // восстановить последний режим
        mode = OverlayConfig.loadMode(this)
        view.progress = if (mode == 1) 1f else 0f

        lp = buildLayoutParams()
        wm.addView(view, lp)
        isAdded = true
        isRunning = true

        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(batteryReceiver, filter)
        }
        sticky?.let { batteryReceiver.onReceive(this, it) }

        try {
            (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager)
                .registerDefaultNetworkCallback(netCallback)
            netRegistered = true
        } catch (_: Exception) { }

        registerSignal()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        if (!::view.isInitialized || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_UPDATE_LAYOUT && isAdded) {
            applyLayoutParams()
            registerSignal() // на случай, если разрешение выдали уже после запуска
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isAdded) applyLayoutParams()
    }

    private fun computeDimensions(): Pair<Int, Int> {
        val density = resources.displayMetrics.density
        val sbId = resources.getIdentifier("status_bar_height", "dimen", "android")
        val baseH = if (sbId > 0) resources.getDimensionPixelSize(sbId) else (24 * density).toInt()
        val baseW = maxOf((150f * baseH / 80f + 10 * density).toInt(), (130 * density).toInt())
        val scale = OverlayConfig.loadScalePercent(this) / 100f
        val w = (baseW * scale).toInt().coerceAtLeast((40 * density).toInt())
        val h = (baseH * scale).toInt().coerceAtLeast((16 * density).toInt())
        return w to h
    }

    private fun buildLayoutParams(): WindowManager.LayoutParams {
        val (w, h) = computeDimensions()
        val density = resources.displayMetrics.density
        val offsetX = (OverlayConfig.loadOffsetXdp(this) * density).toInt()
        val offsetY = (OverlayConfig.loadOffsetYdp(this) * density).toInt()

        return WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = offsetX
            y = offsetY
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun applyLayoutParams() {
        val (w, h) = computeDimensions()
        val density = resources.displayMetrics.density
        lp.width = w
        lp.height = h
        lp.x = (OverlayConfig.loadOffsetXdp(this) * density).toInt()
        lp.y = (OverlayConfig.loadOffsetYdp(this) * density).toInt()
        try {
            wm.updateViewLayout(view, lp)
            view.invalidate()
        } catch (_: Exception) { }
    }

    private fun cycleMode() {
        mode = if (mode == 0) 1 else 0
        OverlayConfig.saveMode(this, mode)
        pollSignal()
        animateProgressTo(if (mode == 1) 1f else 0f)
    }

    private fun animateProgressTo(target: Float) {
        animator?.cancel()
        val from = view.progress
        animator = ValueAnimator.ofFloat(from, target).apply {
            duration = (1200f * abs(target - from)).toLong().coerceAtLeast(150L)
            interpolator = LinearInterpolator()
            addUpdateListener { view.progress = it.animatedValue as Float }
            start()
        }
    }

    // ---- Сигнал сети: обновляется «вживую», а не только при тапе ----

    private fun registerSignal() {
        if (signalRegistered) return
        val tm = getSystemService(TELEPHONY_SERVICE) as? TelephonyManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                val cb = SignalCallback()
                tm.registerTelephonyCallback(mainExecutor, cb)
                telephonyCb = cb
            } else {
                @Suppress("DEPRECATION")
                val l = object : PhoneStateListener() {
                    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
                    override fun onSignalStrengthsChanged(signalStrength: SignalStrength?) {
                        signalStrength?.let { view.signalLevel = it.level }
                    }
                }
                @Suppress("DEPRECATION")
                tm.listen(l, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS)
                phoneListener = l
            }
            signalRegistered = true
        } catch (_: SecurityException) { }
        pollSignal()
    }

    private fun pollSignal() {
        if (!::view.isInitialized) return
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return
        try {
            val tm = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
            tm.signalStrength?.let { view.signalLevel = it.level }
        } catch (_: SecurityException) { }
    }

    private fun unregisterSignal() {
        if (!signalRegistered) return
        try {
            val tm = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
            if (Build.VERSION.SDK_INT >= 31) {
                (telephonyCb as? TelephonyCallback)?.let { tm.unregisterTelephonyCallback(it) }
            } else {
                @Suppress("DEPRECATION")
                phoneListener?.let { tm.listen(it, PhoneStateListener.LISTEN_NONE) }
            }
        } catch (_: Exception) { }
        signalRegistered = false
    }

    private fun startAsForeground() {
        val chId = "ring_status_bar"
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(chId, "Aether Ring Bar", NotificationManager.IMPORTANCE_MIN)
        )
        val n = Notification.Builder(this, chId)
            .setContentTitle("Aether Ring Bar работает")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    override fun onDestroy() {
        isRunning = false
        isAdded = false
        animator?.cancel()
        handler.removeCallbacksAndMessages(null)
        unregisterSignal()
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) { }
        if (netRegistered) {
            try {
                (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager)
                    .unregisterNetworkCallback(netCallback)
            } catch (_: Exception) { }
        }
        if (::wm.isInitialized && ::view.isInitialized) {
            try { wm.removeView(view) } catch (_: Exception) { }
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
