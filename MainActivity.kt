package com.example.ringstatusbar

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.abs

class MainActivity : Activity() {

    private companion object {
        val BG = Color.parseColor("#0D1117")
        val CARD = Color.parseColor("#161B22")
        val STROKE = Color.parseColor("#232B36")
        val TEXT = Color.parseColor("#E6EDF3")
        val MUTED = Color.parseColor("#8B98A5")
        val ACCENT = Color.parseColor("#34C759")
        val DANGER = Color.parseColor("#FF453A")
        val TRACK = Color.parseColor("#2A333F")
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }

    private class StatusRow(val dot: View, val value: TextView)
    private class SliderRow(val seek: SeekBar)

    private lateinit var toggleBtn: Button
    private lateinit var rowOverlay: StatusRow
    private lateinit var rowA11y: StatusRow
    private lateinit var rowPhone: StatusRow
    private var rowNotif: StatusRow? = null

    private lateinit var preview: StatusBarView
    private lateinit var segNormal: TextView
    private lateinit var segRing: TextView
    private lateinit var chipCharge: TextView
    private var previewMode = 0
    private var previewAnim: ValueAnimator? = null

    private lateinit var scaleRow: SliderRow
    private lateinit var xRow: SliderRow
    private lateinit var yRow: SliderRow

    // ---------- helpers ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float) = v * resources.displayMetrics.density

    private fun rounded(color: Int, radiusDp: Float, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dpf(radiusDp)
        if (stroke != 0) setStroke(dp(1), stroke)
    }

    private fun text(s: String, sizeSp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = sizeSp
        setTextColor(color)
        if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun card(parent: LinearLayout, title: String? = null): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(CARD, 20f, STROKE)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        parent.addView(c, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(14) })
        if (title != null) c.addView(text(title, 17f, TEXT, true))
        return c
    }

    // ---------- UI ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(28))
        }

        // Заголовок
        root.addView(text("Aether Ring Bar", 28f, TEXT, true))
        root.addView(
            text("Статус-бар в стиле iPhone поверх Android", 15f, MUTED),
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(2) }
        )

        buildPreview(root)
        buildStatus(root)

        // Кнопка запуска
        toggleBtn = Button(this).apply {
            isAllCaps = false
            textSize = 17f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            stateListAnimator = null
            setOnClickListener { onToggleClicked() }
        }
        root.addView(toggleBtn, LinearLayout.LayoutParams(MATCH, dp(58)).apply { topMargin = dp(18) })

        buildSliders(root)

        val hint = text(
            "Тап по статус-бару на экране переключает режим: обычный ↔ кольцо. " +
                "Режим запоминается.",
            13f, MUTED
        )
        root.addView(hint, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(16) })

        val scroll = ScrollView(this).apply {
            setBackgroundColor(BG)
            isFillViewport = true
            addView(root)
        }
        setContentView(scroll)
        refreshUi()
    }

    private fun buildPreview(root: LinearLayout) {
        val panel = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#5F8FB0"), Color.parseColor("#B8A88F"))
            ).apply { cornerRadius = dpf(20f) }
            clipToOutline = true
        }
        preview = StatusBarView(this).apply {
            batteryLevel = .91f
            batteryPercent = 91
            signalLevel = 3
            onBarClick = { setPreviewMode(1 - previewMode) }
        }
        panel.addView(
            text("Предпросмотр", 13f, Color.argb(210, 255, 255, 255)),
            FrameLayout.LayoutParams(WRAP, WRAP, Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dp(18) }
        )
        panel.addView(preview, FrameLayout.LayoutParams(MATCH, dp(72), Gravity.CENTER_VERTICAL))
        root.addView(panel, LinearLayout.LayoutParams(MATCH, dp(112)).apply { topMargin = dp(18) })

        // переключатель режима + зарядка
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(CARD, 14f, STROKE)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        segNormal = segItem("Обычный") { setPreviewMode(0) }
        segRing = segItem("Кольцо") { setPreviewMode(1) }
        seg.addView(segNormal, LinearLayout.LayoutParams(0, dp(38), 1f))
        seg.addView(segRing, LinearLayout.LayoutParams(0, dp(38), 1f))
        row.addView(seg, LinearLayout.LayoutParams(0, WRAP, 1f))

        chipCharge = text("⚡ Зарядка", 14f, TEXT, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), 0, dp(16), 0)
            setOnClickListener {
                preview.isCharging = !preview.isCharging
                styleChip()
            }
        }
        row.addView(chipCharge, LinearLayout.LayoutParams(WRAP, dp(46)).apply { leftMargin = dp(10) })
        root.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
        styleSeg()
        styleChip()
    }

    private fun segItem(label: String, onClick: () -> Unit) = text(label, 14f, TEXT, true).apply {
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    private fun styleSeg() {
        val items = listOf(segNormal to 0, segRing to 1)
        for ((tv, i) in items) {
            if (i == previewMode) {
                tv.background = rounded(ACCENT, 11f)
                tv.setTextColor(Color.BLACK)
            } else {
                tv.setBackgroundColor(Color.TRANSPARENT)
                tv.setTextColor(TEXT)
            }
        }
    }

    private fun styleChip() {
        if (preview.isCharging) {
            chipCharge.background = rounded(ACCENT, 14f)
            chipCharge.setTextColor(Color.BLACK)
        } else {
            chipCharge.background = rounded(CARD, 14f, STROKE)
            chipCharge.setTextColor(TEXT)
        }
    }

    private fun setPreviewMode(m: Int) {
        previewMode = m
        styleSeg()
        previewAnim?.cancel()
        val from = preview.progress
        val to = if (m == 1) 1f else 0f
        previewAnim = ValueAnimator.ofFloat(from, to).apply {
            duration = (1200f * abs(to - from)).toLong().coerceAtLeast(150L)
            interpolator = LinearInterpolator()
            addUpdateListener { preview.progress = it.animatedValue as Float }
            start()
        }
    }

    private fun buildStatus(root: LinearLayout) {
        val c = card(root, "Готовность")
        rowOverlay = statusRow(c, "Поверх других окон") { askPermissions() }
        rowA11y = statusRow(c, "Специальные возможности") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        rowPhone = statusRow(c, "Сигнал сети") { requestRuntimePermissionsIfNeeded() }
        if (Build.VERSION.SDK_INT >= 33) {
            rowNotif = statusRow(c, "Уведомления") { requestRuntimePermissionsIfNeeded() }
        }
        c.addView(
            text("Нажмите на пункт, чтобы выдать разрешение", 12f, MUTED),
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(10) }
        )
    }

    private fun statusRow(parent: LinearLayout, title: String, onClick: () -> Unit): StatusRow {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(4))
            setOnClickListener { onClick() }
        }
        val dot = View(this)
        row.addView(dot, LinearLayout.LayoutParams(dp(10), dp(10)).apply { rightMargin = dp(12) })
        row.addView(text(title, 15f, TEXT), LinearLayout.LayoutParams(0, WRAP, 1f))
        val value = text("", 14f, MUTED, true)
        row.addView(value)
        parent.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        return StatusRow(dot, value)
    }

    private fun setRow(r: StatusRow, ok: Boolean, okText: String, noText: String) {
        r.dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (ok) ACCENT else Color.parseColor("#4A5562"))
        }
        r.value.text = if (ok) okText else noText
        r.value.setTextColor(if (ok) ACCENT else MUTED)
    }

    private fun buildSliders(root: LinearLayout) {
        val c = card(root, "Размер и положение")
        val s0 = OverlayConfig.loadScalePercent(this)
        val x0 = OverlayConfig.loadOffsetXdp(this)
        val y0 = OverlayConfig.loadOffsetYdp(this)

        scaleRow = sliderRow(c, "Размер", 150, s0 - 50, { "${it + 50}%" }) {
            OverlayConfig.saveScalePercent(this, it + 50)
            notifyOverlayUpdated()
        }
        xRow = sliderRow(c, "По горизонтали", 600, x0 + 300, { "${it - 300} dp" }) {
            OverlayConfig.saveOffsetXdp(this, it - 300)
            notifyOverlayUpdated()
        }
        yRow = sliderRow(c, "По вертикали", 320, y0 + 120, { "${it - 120} dp" }) {
            OverlayConfig.saveOffsetYdp(this, it - 120)
            notifyOverlayUpdated()
        }

        val reset = Button(this).apply {
            isAllCaps = false
            textSize = 14f
            text = "Сбросить"
            setTextColor(TEXT)
            background = rounded(Color.TRANSPARENT, 14f, STROKE)
            stateListAnimator = null
            setOnClickListener {
                scaleRow.seek.progress = 50
                xRow.seek.progress = 300
                yRow.seek.progress = 120
            }
        }
        c.addView(reset, LinearLayout.LayoutParams(MATCH, dp(44)).apply { topMargin = dp(18) })
    }

    private fun sliderRow(
        parent: LinearLayout,
        title: String,
        maxValue: Int,
        initial: Int,
        format: (Int) -> String,
        onValue: (Int) -> Unit
    ): SliderRow {
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(text(title, 15f, TEXT), LinearLayout.LayoutParams(0, WRAP, 1f))
        val v = text(format(initial), 14f, ACCENT, true)
        head.addView(v)
        parent.addView(head, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(16) })

        val sb = SeekBar(this).apply {
            max = maxValue
            progress = initial
            progressTintList = ColorStateList.valueOf(ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(TRACK)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    v.text = format(progress)
                    onValue(progress)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        parent.addView(sb, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
        return SliderRow(sb)
    }

    // ---------- логика ----------

    private fun onToggleClicked() {
        if (!Settings.canDrawOverlays(this)) {
            askPermissions()
            return
        }
        requestRuntimePermissionsIfNeeded()
        val i = Intent(this, OverlayService::class.java)
        val wasRunning = OverlayService.isRunning
        if (wasRunning) stopService(i) else startForegroundService(i)
        // сервис стартует/останавливается асинхронно — кнопку обновляем сразу, состояние проверяем позже
        styleToggle(!wasRunning)
        toggleBtn.postDelayed({ refreshUi() }, 400)
    }

    private fun styleToggle(running: Boolean) {
        if (running) {
            toggleBtn.text = "Остановить"
            toggleBtn.setTextColor(Color.WHITE)
            toggleBtn.background = rounded(Color.parseColor("#3A1F22"), 18f, DANGER)
        } else {
            toggleBtn.text = "Запустить"
            toggleBtn.setTextColor(Color.BLACK)
            toggleBtn.background = rounded(ACCENT, 18f)
        }
    }

    private fun notifyOverlayUpdated() {
        if (!OverlayService.isRunning || !Settings.canDrawOverlays(this)) return
        val i = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_UPDATE_LAYOUT
        }
        startForegroundService(i)
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    override fun onDestroy() {
        previewAnim?.cancel()
        super.onDestroy()
    }

    private fun refreshUi() {
        val overlayOk = Settings.canDrawOverlays(this)
        val a11yOk = StatusBarAccessibilityService.isEnabled(this)
        val phoneOk = checkSelfPermission(Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
        val notifOk = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

        setRow(rowOverlay, overlayOk, "Разрешено", "Выдать")
        setRow(rowA11y, a11yOk, "Включено", "Включить")
        setRow(rowPhone, phoneOk, "Разрешено", "Выдать")
        rowNotif?.let { setRow(it, notifOk, "Разрешено", "Выдать") }
        styleToggle(OverlayService.isRunning)
    }

    private fun askPermissions() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            return
        }
        requestRuntimePermissionsIfNeeded()
    }

    private fun requestRuntimePermissionsIfNeeded() {
        val need = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            need += Manifest.permission.READ_PHONE_STATE
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            need += Manifest.permission.POST_NOTIFICATIONS
        }
        if (need.isNotEmpty()) {
            requestPermissions(need.toTypedArray(), 1)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshUi()
        notifyOverlayUpdated() // сервис подхватит новое разрешение (сигнал сети)
    }
}
