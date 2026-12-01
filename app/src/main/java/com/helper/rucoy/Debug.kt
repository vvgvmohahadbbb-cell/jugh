package com.helper.rucoy

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.provider.MediaStore
import java.io.File

/** يحفظ صورة من الشاشة مع رسم اللي شافه البوت (وحوش، مربعات ماشية/ممنوعة) — ابعتها لي لو صار خلل. */
object Debug {
    fun save(ctx: Context, px: IntArray, mobs: List<Mob>, status: String): String {
        val bmp = Bitmap.createBitmap(Cfg.W, Cfg.H, Bitmap.Config.ARGB_8888)
        bmp.setPixels(px, 0, Cfg.W, 0, 0, Cfg.W, Cfg.H)
        val c = Canvas(bmp)
        val fill = Paint()
        val line = Paint()
        line.style = Paint.Style.STROKE
        line.strokeWidth = 4f
        val txt = Paint()
        txt.textSize = 30f
        txt.color = Color.WHITE
        txt.setShadowLayer(4f, 0f, 0f, Color.BLACK)

        val grid = Grid(px)
        for (j in -4..4) {
            for (i in -9..9) {
                val cx = Cfg.PX + i * Cfg.TILE
                val cy = Cfg.PY + j * Cfg.TILE
                fill.color = if (grid.walk(i, j)) 0x2800FF00 else 0x40FF0000
                c.drawRect(
                    (cx - 41).toFloat(), (cy - 41).toFloat(), (cx + 41).toFloat(), (cy + 41).toFloat(), fill
                )
            }
        }
        line.color = Color.CYAN
        c.drawCircle(Cfg.PX.toFloat(), Cfg.PY.toFloat(), 40f, line)
        line.color = Color.MAGENTA
        for (m in mobs) {
            c.drawRect((m.x - 43).toFloat(), (m.y - 43).toFloat(), (m.x + 43).toFloat(), (m.y + 43).toFloat(), line)
            c.drawText("%.1f hp%d%%".format(m.d, (m.hp * 100).toInt()), (m.x - 40).toFloat(), (m.y + 70).toFloat(), txt)
        }
        c.drawText("hp=%.2f mana=%.2f skill=%s".format(Vision.hp(px), Vision.mana(px), Vision.skillReady(px)), 200f, 700f, txt)

        val name = "rucoy_${System.currentTimeMillis()}.png"
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues()
            v.put(MediaStore.Images.Media.DISPLAY_NAME, name)
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/RucoyAssist")
            val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)
            if (uri != null) {
                ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            return "Pictures/RucoyAssist/$name"
        }
        val dir = ctx.getExternalFilesDir(null) ?: return "فشل الحفظ"
        File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return File(dir, name).absolutePath
    }
}
