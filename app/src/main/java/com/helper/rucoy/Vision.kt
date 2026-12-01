package com.helper.rucoy

import kotlin.math.abs
import kotlin.math.hypot

/** وحش: (x,y) نقطة الضغط، (tx,ty) موقعه بالمربعات نسبةً لك، d المسافة، hp نسبة دمه (0..1) */
class Mob(val x: Int, val y: Int, val tx: Float, val ty: Float, val d: Float, val hp: Float)

/** خريطة المربعات حولك (عشب/تراب = ممكن تمشي). تحسب كل مربع مرة وحدة. */
class Grid(private val px: IntArray) {
    private val cache = ByteArray(19 * 9)

    fun walk(i: Int, j: Int): Boolean {
        if (i < -9 || i > 9 || j < -4 || j > 4) return false
        val k = (j + 4) * 19 + (i + 9)
        if (cache[k].toInt() == 0) cache[k] = if (Vision.walkable(px, i, j)) 1 else 2
        return cache[k].toInt() == 1
    }

    /** كل المربعات على الخط المستقيم من مكانك للمربع (i,j) لازم تكون ماشية */
    fun lineClear(i: Int, j: Int): Boolean {
        val n = maxOf(abs(i), abs(j))
        if (n == 0) return true
        for (t in 1..n) {
            val ii = Math.round(i * t / n.toFloat())
            val jj = Math.round(j * t / n.toFloat())
            if (!walk(ii, jj)) return false
        }
        return true
    }
}

/** رؤية حاسوبية عادية (بدون ذكاء اصطناعي): ألوان فقط. */
object Vision {
    private const val W = Cfg.W
    private const val H = Cfg.H

    private fun rr(p: Int) = (p shr 16) and 255
    private fun gg(p: Int) = (p shr 8) and 255
    private fun bb(p: Int) = p and 255

    /** نسبة الدم من آخر بكسل أحمر في الشريط */
    fun hp(px: IntArray): Float {
        var maxX = -1
        for (y in intArrayOf(8, 12, 30, 33)) {
            for (x in Cfg.HP_X0..(Cfg.HP_X1 + 4)) {
                val p = px[y * W + x]
                if (rr(p) > 170 && gg(p) < 90 && bb(p) < 90 && x > maxX) maxX = x
            }
        }
        if (maxX < 0) return 0f
        val m = minOf(maxX, Cfg.HP_X1)
        return (m - Cfg.HP_X0 + 1).toFloat() / (Cfg.HP_X1 - Cfg.HP_X0 + 1)
    }

    /** نسبة المانا من آخر بكسل أزرق */
    fun mana(px: IntArray): Float {
        var maxX = -1
        for (y in intArrayOf(46, 48, 50)) {
            for (x in Cfg.HP_X0..(Cfg.HP_X1 + 4)) {
                val p = px[y * W + x]
                if (bb(p) > 200 && rr(p) < 110 && gg(p) > 150 && x > maxX) maxX = x
            }
        }
        if (maxX < 0) return 0f
        val m = minOf(maxX, Cfg.HP_X1)
        return (m - Cfg.HP_X0 + 1).toFloat() / (Cfg.HP_X1 - Cfg.HP_X0 + 1)
    }

    /** هل اللعبة ظاهرة فعلاً؟ (شريط الدم الأحمر + شريط المانا الأزرق/الرمادي). يمنع الضغط داخل تطبيق ثاني. */
    fun gameVisible(px: IntArray): Boolean {
        var red = 0
        var track = 0
        for (x in Cfg.HP_X0..Cfg.HP_X1) {
            val p = px[8 * W + x]
            if (rr(p) > 170 && gg(p) < 90 && bb(p) < 90) red++
            val q = px[48 * W + x]
            val blue = bb(q) > 200 && rr(q) < 110 && gg(q) > 150
            val grey = abs(rr(q) - 104) < 12 && abs(gg(q) - 104) < 12 && abs(bb(q) - 104) < 12
            if (blue || grey) track++
        }
        return red >= 1 && track >= 100
    }

    /** أيقونة الأسهم تكون صفراء لما تكون جاهزة ورمادية لما لا */
    fun skillReady(px: IntArray): Boolean {
        var n = 0
        for (y in 340 until 460) {
            for (x in 70 until 190) {
                val p = px[y * W + x]
                if (rr(p) > 200 && gg(p) > 180 && bb(p) < 90) n++
            }
        }
        return n > 300
    }

    private fun isBar(p: Int) = abs(rr(p) - 28) < 25 && abs(gg(p) - 185) < 30 && abs(bb(p) - 73) < 30
    private fun isGrass(p: Int) = abs(rr(p) - 51) < 8 && abs(gg(p) - 116) < 8 && abs(bb(p) - 51) < 8
    private fun isDirt(p: Int) = abs(rr(p) - 76) < 10 && abs(gg(p) - 63) < 10 && abs(bb(p) - 15) < 12

    private fun runEnd(px: IntArray, y: Int, from: Int): Int {
        var x = from
        while (x < 1480 && isBar(px[y * W + x])) x++
        return x
    }

    /** عدد البكسلات البيضاء فوق الشريط = اسم الوحش (يستبعد اللاعبين الثانيين لأن أسماءهم ملونة) */
    private fun whites(px: IntArray, s: Int, y0: Int): Int {
        var n = 0
        val xa = maxOf(0, s - 45)
        val xb = minOf(W - 1, s + 120)
        for (y in maxOf(0, y0 - 20) until maxOf(0, y0 - 3)) {
            for (x in xa..xb) {
                val p = px[y * W + x]
                if (rr(p) > 225 && gg(p) > 225 && bb(p) > 225) n++
            }
        }
        return n
    }

    private class G(var s: Int, var e: Int, val y0: Int, var y1: Int)

    /**
     * الوحوش = شريط دم أخضر + اسم أبيض فوقه. الشريط يقصر كل ما نقص دم الوحش (يبدأ من اليسار)،
     * فنحسب نسبة دمه من الطول. مرتبة من الأقرب للأبعد.
     */
    fun monsters(px: IntArray): List<Mob> {
        val groups = ArrayList<G>()
        for (y in 20 until H) {
            var x = 190
            while (x < 1480) {
                if (isBar(px[y * W + x])) {
                    val s = x
                    x = runEnd(px, y, x)
                    // جسر لفجوة صغيرة (رقم ضرر فوق الشريط)
                    val lim = minOf(1480, x + 12)
                    var ge = x
                    while (ge < lim && !isBar(px[y * W + ge])) ge++
                    if (ge < lim) {
                        val x2 = runEnd(px, y, ge)
                        if (x2 - s <= 80) x = x2
                    }
                    val e = x - 1
                    val len = e - s + 1
                    if (len in 10..95) {
                        var found = false
                        for (g in groups) {
                            if (abs(g.s - s) <= 12 && (y - g.y1) in 0..2) {
                                g.y1 = y
                                g.s = minOf(g.s, s)
                                g.e = maxOf(g.e, e)
                                found = true
                                break
                            }
                        }
                        if (!found) groups.add(G(s, e, y, y))
                    }
                } else {
                    x++
                }
            }
        }
        val out = ArrayList<Mob>()
        for (g in groups) {
            val h = g.y1 - g.y0 + 1
            if (h < 3 || h > 10) continue
            if (g.s <= 192 || g.e >= 1478) continue          // مقصوص بالواجهة
            if (g.y0 >= 700) continue
            if (g.y0 < 100 && g.s > 1000) continue            // أيقونات الواجهة فوق يمين
            val len = g.e - g.s + 1
            val cx = g.s + 38
            // شريطي واسمي أنا (وممكن رقم الضرر يقطع الشريط): منطقة ثابتة فوق الشخصية
            if (g.s in (Cfg.PX - 100)..(Cfg.PX + 30) && g.y0 in 270..335) continue
            if (whites(px, g.s, g.y0) < 250) continue
            val ty = g.y0 + 60
            val dx = (cx - Cfg.PX).toFloat() / Cfg.TILE
            val dy = (ty - Cfg.PY).toFloat() / Cfg.TILE
            out.add(Mob(cx, ty, dx, dy, hypot(dx, dy), minOf(1f, len / 77f)))
        }
        out.sortBy { it.d }
        return out
    }

    /** هل نقطة الضغط خارج أزرار الواجهة؟ */
    fun tappable(x: Int, y: Int): Boolean {
        if (x < 190 || x > 1480 || y < 90 || y > 690) return false
        if (x > 1290 && y > 620) return false
        return true
    }

    /** هل المربع (i,j) بالنسبة للشخصية عشب أو تراب (يعني ممكن نمشي عليه)؟ */
    fun walkable(px: IntArray, i: Int, j: Int): Boolean {
        val cx = Cfg.PX + i * Cfg.TILE
        val cy = Cfg.PY + j * Cfg.TILE
        if (cx - 43 < 190 || cx + 43 > 1470 || cy - 43 < 90 || cy + 43 > 690) return false
        if (cx + 43 > 1290 && cy + 43 > 620) return false
        var n = 0
        var t = 0
        var dy = -30
        while (dy <= 30) {
            var dx = -30
            while (dx <= 30) {
                val p = px[(cy + dy) * W + (cx + dx)]
                t++
                if (isGrass(p) || isDirt(p)) n++
                dx += 10
            }
            dy += 10
        }
        return n * 2 >= t
    }

    /** غرض ذهبي على الأرض (أكوام الذهب): أقرب مربع فيه بكسلات صفراء كثيرة */
    fun loot(px: IntArray): IntArray? {
        var best: IntArray? = null
        var bestD = 99f
        for (j in -4..4) {
            for (i in -9..9) {
                if (i == 0 && (j == 0 || j == -1)) continue          // الشخصية نفسها (شعرها أصفر)
                val cx = Cfg.PX + i * Cfg.TILE
                val cy = Cfg.PY + j * Cfg.TILE
                if (cx - 43 < 190 || cx + 43 > 1470 || cy - 43 < 90 || cy + 43 > 690) continue
                if (cx + 43 < 860 && cy + 43 > 625) continue          // نص الشات الأصفر
                var n = 0
                for (y in (cy - 43) until (cy + 43)) {
                    for (x in (cx - 43) until (cx + 43)) {
                        val p = px[y * W + x]
                        if (rr(p) > 225 && gg(p) in 171..234 && bb(p) < 90) n++
                    }
                }
                if (n >= 30) {
                    val d = hypot(i.toFloat(), j.toFloat())
                    if (d < bestD) {
                        bestD = d
                        best = intArrayOf(i, j)
                    }
                }
            }
        }
        return best
    }
}
