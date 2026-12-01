package com.helper.rucoy

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var fHp: EditText
    private lateinit var fMp: EditText
    private lateinit var fMin: EditText
    private lateinit var fRange: EditText
    private lateinit var fGap: EditText
    private lateinit var fIdle: EditText
    private lateinit var fSide: EditText
    private lateinit var fLeash: EditText
    private lateinit var fMpt: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Cfg.load(this)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(pad, pad, pad, pad)

        col.addView(label("Rucoy Assist", 22f))
        col.addView(label("افتح اللعبة بنفسك، وبعدها اضغط ▶ من الزر العائم فوق الشاشة. وتقدر توقفه بأي وقت.", 14f))

        col.addView(button("١) تفعيل خدمة إمكانية الوصول") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        col.addView(button("٢) السماح بالظهور فوق التطبيقات") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })

        fHp = field(col, "يشرب بوشن الدم تحت (%)", Math.round(Cfg.hpDrink * 100f).toString())
        fMp = field(col, "يشرب بوشن المانا تحت (%)", Math.round(Cfg.mpDrink * 100f).toString())
        fMin = field(col, "أقل مسافة من الوحش قبل ما يبتعد (مربعات)", Cfg.minDist.toString())
        fRange = field(col, "أبعد مسافة للهجوم والمهارة (مربعات)", Cfg.rangeTiles.toString())
        fGap = field(col, "يعيد الضغط على الوحش إذا دمه ما تغيّر (ميلي ثانية)", Cfg.attackGapMs.toString())
        fIdle = field(col, "ينتظر وحوش قبل الدورية (ميلي ثانية)", Cfg.idleMs.toString())
        fSide = field(col, "ضلع مربع الدورية (مربعات)", Cfg.patrolSide.toString())
        fLeash = field(col, "أبعد مسافة عن نقطة البداية (مربعات)", Cfg.leash.toString())
        fMpt = field(col, "زمن قطع مربع واحد (ميلي ثانية) - زوّده إذا الشخصية بطيئة", Cfg.msPerTile.toString())

        col.addView(button("٣) تشغيل") { startBot() })
        col.addView(button("إيقاف نهائي") { stopService(Intent(this, BotService::class.java)) })

        val sv = ScrollView(this)
        sv.addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(sv)
    }

    private fun label(t: String, size: Float): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setPadding(0, 8, 0, 8)
        return v
    }

    private fun button(t: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = t
        b.setOnClickListener { onClick() }
        return b
    }

    private fun field(parent: LinearLayout, title: String, value: String): EditText {
        parent.addView(label(title, 13f))
        val e = EditText(this)
        e.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        e.setText(value)
        parent.addView(e)
        return e
    }

    /** يقبل الأرقام العربية (٥٥) والفاصلة العربية */
    private fun num(e: EditText, def: Float): Float {
        val sb = StringBuilder()
        for (c in e.text.toString().trim()) {
            val ch: Char = when (c) {
                in '\u0660'..'\u0669' -> '0' + (c - '\u0660')
                in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0')
                '\u066B', '\u060C', ',' -> '.'
                else -> c
            }
            sb.append(ch)
        }
        return sb.toString().toFloatOrNull() ?: def
    }

    private fun startBot() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "اسمح بالظهور فوق التطبيقات أولاً (الخطوة ٢)", Toast.LENGTH_LONG).show()
            return
        }
        if (BotAccessibilityService.instance == null) {
            Toast.makeText(this, "فعّل خدمة إمكانية الوصول أولاً (الخطوة ١)", Toast.LENGTH_LONG).show()
            return
        }
        Cfg.save(
            this, num(fHp, 55f), num(fMp, 20f), num(fMin, 2.5f), num(fRange, 6.5f),
            num(fGap, 3000f).toLong(), num(fIdle, 2500f).toLong(), num(fSide, 8f),
            num(fLeash, 16f), num(fMpt, 380f).toLong()
        )
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        startActivityForResult(mpm.createScreenCaptureIntent(), 77)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 77 && resultCode == RESULT_OK && data != null) {
            val i = Intent(this, BotService::class.java)
            i.putExtra("code", resultCode)
            i.putExtra("data", data)
            startForegroundService(i)
            Toast.makeText(this, "افتح Rucoy ثم اضغط ▶ من الزر العائم", Toast.LENGTH_LONG).show()
            moveTaskToBack(true)
        }
    }
}
