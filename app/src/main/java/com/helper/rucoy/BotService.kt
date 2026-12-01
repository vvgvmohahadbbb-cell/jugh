package com.helper.rucoy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** يلتقط الشاشة، يشغّل العقل (Brain)، ويعرض زر عائم للتشغيل والإيقاف. */
class BotService : Service() {

    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var vd: VirtualDisplay? = null
    private var worker: Thread? = null
    @Volatile private var alive = false
    @Volatile private var running = false
    @Volatile private var resetFlag = false
    @Volatile private var dbgRequested = false
    @Volatile private var runStart = 0L

    private lateinit var wm: WindowManager
    private var overlay: View? = null
    private var statusTv: TextView? = null
    private var toggleBtn: Button? = null
    private val ui = Handler(Looper.getMainLooper())

    private var realW = 0
    private var realH = 0
    private var padBmp: Bitmap? = null
    private var tmp: IntArray? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startFg()   // لازم أول شي، وإلا أندرويد يقفل التطبيق
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (alive) return START_NOT_STICKY   // شغّال أصلاً
        val code = intent.getIntExtra("code", 0)
        @Suppress("DEPRECATION")
        val data = intent.getParcelableExtra<Intent>("data")
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            Cfg.load(this)
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
            setupProjection(code, data)
            addOverlay()
            alive = true
            startWorker()
        } catch (e: Exception) {
            Log.e("RucoyAssist", "start failed", e)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("bot", "Rucoy Assist", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "bot")
            .setContentTitle("Rucoy Assist")
            .setContentText("شغّال")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, n)
        }
    }

    private fun setupProjection(code: Int, data: Intent) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val p = mpm.getMediaProjection(code, data)
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                ui.post { stopSelf() }
            }
        }, ui)
        projection = p

        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        realW = maxOf(dm.widthPixels, dm.heightPixels)
        realH = minOf(dm.widthPixels, dm.heightPixels)
        val r = ImageReader.newInstance(realW, realH, PixelFormat.RGBA_8888, 2)
        reader = r
        vd = p.createVirtualDisplay(
            "rucoy-bot", realW, realH, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null
        )
    }

    private fun addOverlay() {
        val dp = resources.displayMetrics.density
        val root = LinearLayout(this)
        root.orientation = LinearLayout.HORIZONTAL
        root.gravity = Gravity.CENTER_VERTICAL
        root.setBackgroundColor(0xAA000000.toInt())
        root.setPadding((4 * dp).toInt(), (2 * dp).toInt(), (4 * dp).toInt(), (2 * dp).toInt())

        val toggle = Button(this)
        toggle.text = "▶"
        toggle.minWidth = 0
        toggle.minimumWidth = 0
        toggle.setOnClickListener {
            running = !running
            toggle.text = if (running) "⏸" else "▶"
            if (running) {
                resetFlag = true
                runStart = SystemClock.uptimeMillis()
            } else {
                setStatus("متوقف")
            }
        }
        toggleBtn = toggle

        val tv = TextView(this)
        tv.setTextColor(Color.WHITE)
        tv.textSize = 11f
        tv.text = "متوقف - اضغط ▶"
        tv.setPadding((6 * dp).toInt(), 0, (6 * dp).toInt(), 0)
        statusTv = tv

        val cam = Button(this)
        cam.text = "📷"
        cam.minWidth = 0
        cam.minimumWidth = 0
        cam.setOnClickListener { dbgRequested = true }

        val close = Button(this)
        close.text = "✕"
        close.minWidth = 0
        close.minimumWidth = 0
        close.setOnClickListener { stopSelf() }

        root.addView(toggle)
        root.addView(tv)
        root.addView(cam)
        root.addView(close)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.y = 0
        wm.addView(root, lp)
        overlay = root
    }

    private fun setStatus(s: String) {
        ui.post { statusTv?.text = s }
    }

    /** تنبيه: يوقف البوت ويهتز الجوال ويطلع إشعار */
    private fun onAlert(msg: String) {
        running = false
        ui.post {
            toggleBtn?.text = "▶"
            statusTv?.text = msg
            try {
                val v = getSystemService(Vibrator::class.java)
                v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 250, 500, 250, 500), -1))
            } catch (e: Exception) {
                Log.e("RucoyAssist", "vibrate failed", e)
            }
            try {
                val nm = getSystemService(NotificationManager::class.java)
                val n = Notification.Builder(this, "bot")
                    .setContentTitle("Rucoy Assist - تنبيه")
                    .setContentText(msg)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .build()
                nm.notify(2, n)
            } catch (e: Exception) {
                Log.e("RucoyAssist", "notify failed", e)
            }
        }
    }

    private fun tapReal(refX: Int, refY: Int) {
        if (!running) return   // إذا ضغطت إيقاف، لا يكمل أي ضغطة
        val acc = BotAccessibilityService.instance ?: return
        val x = refX * realW / Cfg.W.toFloat()
        val y = refY * realH / Cfg.H.toFloat()
        acc.tap(x, y)
        try { Thread.sleep(60) } catch (ie: InterruptedException) {}
    }

    private fun grab(img: Image, out: IntArray) {
        val plane = img.planes[0]
        val padW = plane.rowStride / plane.pixelStride
        var bmp = padBmp
        if (bmp == null || bmp.width != padW) {
            bmp = Bitmap.createBitmap(padW, realH, Bitmap.Config.ARGB_8888)
            padBmp = bmp
        }
        plane.buffer.rewind()
        bmp!!.copyPixelsFromBuffer(plane.buffer)
        img.close()
        if (realW == Cfg.W && realH == Cfg.H) {
            bmp.getPixels(out, 0, Cfg.W, 0, 0, Cfg.W, Cfg.H)
        } else {
            val t = tmp ?: IntArray(realW * realH).also { tmp = it }
            bmp.getPixels(t, 0, realW, 0, 0, realW, realH)
            for (y in 0 until Cfg.H) {
                val sy = y * realH / Cfg.H
                for (x in 0 until Cfg.W) {
                    out[y * Cfg.W + x] = t[sy * realW + x * realW / Cfg.W]
                }
            }
        }
    }

    private fun startWorker() {
        val t = Thread {
            val px = IntArray(Cfg.W * Cfg.H)
            val brain = Brain({ x, y -> tapReal(x, y) }, { msg -> onAlert(msg) })
            while (alive) {
                try {
                    val wantDbg = dbgRequested
                    if (!running && !wantDbg) {
                        Thread.sleep(250)
                        continue
                    }
                    if (running && BotAccessibilityService.instance == null) {
                        setStatus("فعّل خدمة إمكانية الوصول")
                        Thread.sleep(600)
                        continue
                    }
                    val img = reader?.acquireLatestImage()
                    if (img == null) {
                        Thread.sleep(80)
                        continue
                    }
                    grab(img, px)
                    if (wantDbg) {
                        dbgRequested = false
                        val where = Debug.save(this, px, Vision.monsters(px), brain.status)
                        ui.post { Toast.makeText(this, "انحفظت: $where", Toast.LENGTH_LONG).show() }
                        if (!running) continue
                    }
                    if (resetFlag) {
                        resetFlag = false
                        brain.reset()
                    }
                    brain.step(px)
                    val mins = (SystemClock.uptimeMillis() - runStart) / 60000L
                    setStatus("${brain.status} | قتل ${brain.kills} | بوشن ${brain.hpPots}/${brain.mpPots} | ${mins}د")
                    Thread.sleep(200)
                } catch (e: InterruptedException) {
                    break
                } catch (e: Exception) {
                    Log.e("RucoyAssist", "loop error", e)
                    try { Thread.sleep(300) } catch (ie: InterruptedException) { break }
                }
            }
        }
        t.name = "bot-loop"
        t.start()
        worker = t
    }

    override fun onDestroy() {
        alive = false
        running = false
        worker?.interrupt()
        try { overlay?.let { wm.removeView(it) } } catch (ex: Exception) {}
        try { vd?.release() } catch (ex: Exception) {}
        try { reader?.close() } catch (ex: Exception) {}
        try { projection?.stop() } catch (ex: Exception) {}
        super.onDestroy()
    }
}
