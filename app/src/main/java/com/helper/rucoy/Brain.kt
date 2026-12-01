package com.helper.rucoy

import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.hypot

/**
 * عقل البوت — منظّم بدون عشوائية:
 *  • يثبّت على هدف واحد ويكمله (الجريح أولاً)، ويعيد الضغط فقط إذا دم الهدف ما عاد يتغير.
 *  • يبتعد عن الوحوش لمربع محسوب (يبقى بمدى الهجوم، بعيد عن الوحوش، مكان مفتوح).
 *  • يستنى بمكانه إذا في وحوش تظهر، وإذا ما ظهرت يمشي دورية مربعة ثابتة داخل حدود محددة.
 *  • يجمع أي غرض ينزل: يروح لمكان موت الوحش + أكوام الذهب.
 *  • يراقب البوشن: إذا الدم ما عاد يرتفع يوقف وينبّهك.
 */
class Brain(
    private val tapRef: (Int, Int) -> Unit,
    private val alert: (String) -> Unit
) {
    var status = ""
    var kills = 0
    var hpPots = 0
    var mpPots = 0
    var lastMobs: List<Mob> = emptyList()

    private class Lock(var tx: Float, var ty: Float, var x: Int, var y: Int, var hp: Float, var changeT: Long)
    private class Spot(var i: Int, var j: Int, val t: Long)

    // أوقات آخر الأفعال
    private var lastHpPot = 0L
    private var lastMpPot = 0L
    private var lastSkill = 0L
    private var lastAttack = 0L
    private var lastKite = 0L
    private var lastHand = 0L
    private var lastLootWalk = 0L
    private var lastMoveT = 0L
    private var settleUntil = 0L
    private var idleSince = 0L
    private var invisibleSince = 0L
    private var alertedInvisible = false

    // مراقبة البوشن
    private var hpBefore = 0f
    private var hpCheckAt = 0L
    private var hpFail = 0

    // الهدف
    private var locked: Lock? = null
    private var needTap = false

    // أماكن موت الوحوش
    private var prevMobs: List<Mob> = emptyList()
    private val cand = ArrayList<Spot>()
    private val killSpots = ArrayList<Spot>()
    private var pendingHand = 0
    private var lastLootKey = -1
    private var lastLootKeyT = 0L

    // الدورية + التتبع (من الضغطات اللي أرسلناها)
    private val patrolDirs = arrayOf(intArrayOf(1, 0), intArrayOf(0, 1), intArrayOf(-1, 0), intArrayOf(0, -1))
    private var pH = 0
    private var legDone = 0f
    private var blocked = 0
    private var odoX = 0
    private var odoY = 0
    private var returning = false

    fun reset() {
        locked = null; needTap = false
        prevMobs = emptyList(); cand.clear(); killSpots.clear(); pendingHand = 0
        pH = 0; legDone = 0f; blocked = 0; odoX = 0; odoY = 0; returning = false
        idleSince = 0L; settleUntil = 0L; hpFail = 0; hpCheckAt = 0L
        invisibleSince = 0L; alertedInvisible = false
    }

    private fun tile(i: Int, j: Int) = tapRef(Cfg.PX + i * Cfg.TILE, Cfg.PY + j * Cfg.TILE)

    /** حرّك الشخصية i,j مربعات ثم حدّث التتبع وأماكن الغنائم */
    private fun move(i: Int, j: Int, now: Long) {
        tile(i, j)
        odoX += i; odoY += j
        for (s in killSpots) { s.i -= i; s.j -= j }
        for (s in cand) { s.i -= i; s.j -= j }
        lastMoveT = now
        settleUntil = now + (hypot(i.toFloat(), j.toFloat()) * Cfg.msPerTile).toLong() + 150L
    }

    fun step(px: IntArray) {
        val now = SystemClock.uptimeMillis()

        if (!Vision.gameVisible(px)) {
            if (invisibleSince == 0L) invisibleSince = now
            status = "اللعبة مو ظاهرة - واقف مؤقتاً"
            prevMobs = emptyList(); cand.clear(); locked = null
            if (!alertedInvisible && now - invisibleSince > 30000L) {
                alertedInvisible = true
                alert("اللعبة مو ظاهرة من 30 ثانية")
            }
            return
        }
        invisibleSince = 0L; alertedInvisible = false

        val hp = Vision.hp(px)
        val mp = Vision.mana(px)
        val mobs = Vision.monsters(px)
        lastMobs = mobs
        val grid = Grid(px)
        val settled = now >= settleUntil

        potions(hp, mp, now)
        trackKills(mobs, now)
        prevMobs = mobs

        val head = "دم ${(hp * 100).toInt()}%  مانا ${(mp * 100).toInt()}%  وحوش ${mobs.size}"
        if (mobs.isEmpty()) {
            locked = null
            if (idleSince == 0L) idleSince = now
            status = head + "  " + calm(px, grid, now, settled)
        } else {
            idleSince = 0L
            status = head + "  " + fight(px, grid, mobs, hp, mp, now, settled)
        }
    }

    // ------------------------------------------------------------------ بوشن
    private fun potions(hp: Float, mp: Float, now: Long) {
        if (hpCheckAt != 0L && now >= hpCheckAt) {
            hpCheckAt = 0L
            if (hp < Cfg.hpDrink && hp <= hpBefore + 0.01f) hpFail++ else hpFail = 0
            if (hpFail >= 4) {
                hpFail = 0
                alert("البوشن ما عم يرفع الدم (يمكن خلصت). وقفت البوت.")
                return
            }
        }
        if (hp < Cfg.hpDrink && now - lastHpPot > 1000L) {
            tapRef(Cfg.HP_POT_X, Cfg.HP_POT_Y)
            lastHpPot = now; hpBefore = hp; hpCheckAt = now + 1600L; hpPots++
        }
        if (mp < Cfg.mpDrink && now - lastMpPot > 1300L) {
            tapRef(Cfg.MANA_POT_X, Cfg.MANA_POT_Y)
            lastMpPot = now; mpPots++
        }
    }

    // ------------------------------------------------------------------ تتبع القتلى
    private fun trackKills(mobs: List<Mob>, now: Long) {
        // وحش كان موجود واختفى (وإحنا ما تحركنا) = غالباً مات → الغرض ينزل مكانه
        if (now - lastMoveT > 1200L) {
            for (pm in prevMobs) {
                if (!Vision.tappable(pm.x, pm.y) || pm.d > Cfg.rangeTiles + 1.5f) continue
                var still = false
                for (m in mobs) {
                    if (hypot(m.tx - pm.tx, m.ty - pm.ty) < 1.4f) { still = true; break }
                }
                if (!still) cand.add(Spot(Math.round(pm.tx), Math.round(pm.ty), now))
            }
        }
        val itr = cand.iterator()
        while (itr.hasNext()) {
            val c = itr.next()
            var back = false
            for (m in mobs) if (hypot(m.tx - c.i, m.ty - c.j) < 1.4f) { back = true; break }
            if (back) itr.remove()
            else if (now - c.t >= 900L) { killSpots.add(c); kills++; itr.remove() }
        }
        killSpots.removeAll { now - it.t > 12000L }
    }

    // ------------------------------------------------------------------ قتال
    private fun pick(mobs: List<Mob>): Mob? {
        var best: Mob? = null
        var bs = 1e9f
        for (m in mobs) {
            if (!Vision.tappable(m.x, m.y)) continue
            val sc = m.d - (if (m.hp < 0.7f) 1.0f else 0f)   // الجريح أولاً
            if (sc < bs) { bs = sc; best = m }
        }
        return best
    }

    private fun fight(px: IntArray, grid: Grid, mobs: List<Mob>, hp: Float, mp: Float, now: Long, settled: Boolean): String {
        // ثبّت الهدف: نكمل نفس الوحش لين يموت
        val cur = locked
        if (cur != null) {
            var near: Mob? = null
            var nd = 1.6f
            for (m in mobs) {
                val dd = hypot(m.tx - cur.tx, m.ty - cur.ty)
                if (dd < nd) { nd = dd; near = m }
            }
            if (near != null) {
                if (abs(near.hp - cur.hp) > 0.02f) cur.changeT = now
                cur.tx = near.tx; cur.ty = near.ty; cur.x = near.x; cur.y = near.y; cur.hp = near.hp
            } else {
                locked = null
            }
        }
        if (locked == null) {
            val m = pick(mobs)
            if (m != null) {
                locked = Lock(m.tx, m.ty, m.x, m.y, m.hp, now)
                needTap = true
            }
        }
        val t = locked ?: return "⚔ وحوش خارج المتناول"
        val tDist = hypot(t.tx, t.ty)

        // مهارة الأسهم: كلما كانت جاهزة وفي مانا (ما تتعارض مع المشي)
        if (Vision.skillReady(px) && mp > 0.06f && tDist <= Cfg.rangeTiles && now - lastSkill > 650L) {
            tapRef(Cfg.SKILL_X, Cfg.SKILL_Y); lastSkill = now
        }

        // ابتعاد: إذا الوحش قرّب أكثر من المسموح (أو الدم قليل)
        val dMin = mobs.first().d
        val emergency = hp < 0.35f
        var tag = "⚔ يقاتل"
        if (settled && now - lastKite > 1500L && (dMin < Cfg.minDist || (emergency && dMin < Cfg.minDist + 2f))) {
            var plan = planKite(grid, mobs, t, false)
            if (plan == null && emergency) plan = planKite(grid, mobs, t, true)
            if (plan != null) {
                move(plan[0], plan[1], now)
                lastKite = now
                needTap = true          // المشي يلغي الهدف: لازم نضغط عليه من جديد بعد الوصول
                return "⚔ ↩ ابتعاد"
            }
        }
        if (!settled) return "$tag (يمشي)"

        // هجوم: نضغط على الوحش لما يكون هدف جديد، أو إذا دمه ما عاد يتغير (يعني ما عم نضربه)
        val idle = now - t.changeT > Cfg.attackGapMs
        if (needTap || (idle && now - lastAttack > Cfg.attackGapMs)) {
            tapRef(t.x, t.y)
            lastAttack = now; needTap = false; t.changeT = now
        }
        // اليد لجمع الغنائم
        if (now - lastHand > 4000L) {
            tapRef(Cfg.HAND_X, Cfg.HAND_Y); lastHand = now
        }
        return tag
    }

    /** يدوّر على أحسن مربع قريب: بعيد عن الوحوش، لسا بمدى الهجوم، ومكانه مفتوح (مش زاوية) */
    private fun planKite(grid: Grid, mobs: List<Mob>, t: Lock, relax: Boolean): IntArray? {
        val curMin = mobs.first().d
        val ideal = minOf(Cfg.rangeTiles - 1f, 5f)
        var best: IntArray? = null
        var bestScore = -1e9f
        for (j in -4..4) {
            for (i in -6..6) {
                if (i == 0 && j == 0) continue
                val dist = hypot(i.toFloat(), j.toFloat())
                if (dist > 4.6f) continue
                if (!grid.lineClear(i, j)) continue
                var minD = 99f
                for (m in mobs) {
                    val dd = hypot(m.tx - i, m.ty - j)
                    if (dd < minD) minD = dd
                }
                if (minD < curMin + 0.8f) continue                 // لازم يصير أبعد فعلاً
                val dT = hypot(t.tx - i, t.ty - j)
                if (!relax && dT > Cfg.rangeTiles) continue        // لسا نقدر نضرب الهدف
                var open = 0
                for (dj in -1..1) {
                    for (di in -1..1) {
                        if ((di != 0 || dj != 0) && grid.walk(i + di, j + dj)) open++
                    }
                }
                val score = 3f * minD - 0.6f * dist + 0.25f * open - 0.5f * abs(dT - ideal)
                if (score > bestScore) {
                    bestScore = score
                    best = intArrayOf(i, j)
                }
            }
        }
        return best
    }

    // ------------------------------------------------------------------ ما في وحوش
    private fun calm(px: IntArray, grid: Grid, now: Long, settled: Boolean): String {
        if (!settled) return "🚶 يمشي"

        // اليد بعد الوصول لمكان الغنيمة
        if (pendingHand > 0) {
            tapRef(Cfg.HAND_X, Cfg.HAND_Y); lastHand = now
            pendingHand--
            return "🎁 يجمع"
        }
        // روح لمكان آخر وحش مات (أي غرض نزل: معدات، ذهب، غيره)
        if (killSpots.isNotEmpty()) {
            val sp = killSpots.removeAt(0)
            val x = Cfg.PX + sp.i * Cfg.TILE
            val y = Cfg.PY + sp.j * Cfg.TILE
            if (Vision.tappable(x, y) && (sp.i != 0 || sp.j != 0)) {
                move(sp.i, sp.j, now)
                pendingHand = 2
                return "🎁 رايح للغنيمة"
            }
        }
        // كومة ذهب ظاهرة؟
        val loot = Vision.loot(px)
        if (loot != null && now - lastLootWalk > 4000L) {
            val key = loot[0] * 100 + loot[1]
            if (!(key == lastLootKey && now - lastLootKeyT < 15000L)) {
                lastLootKey = key; lastLootKeyT = now; lastLootWalk = now
                move(loot[0], loot[1], now)
                pendingHand = 2
                return "🎁 رايح للذهب"
            }
        }
        // انتظر شوي مكانك (الوحوش غالباً تظهر قريب)
        if (now - idleSince < Cfg.idleMs) {
            if (now - lastHand > 5000L) { tapRef(Cfg.HAND_X, Cfg.HAND_Y); lastHand = now }
            return "⏳ ينتظر وحوش"
        }
        return patrol(grid, now)
    }

    private fun tryMove(grid: Grid, dx: Int, dy: Int, maxK: Int, now: Long): Boolean {
        var k = maxK
        while (k >= 1 && !grid.lineClear(dx * k, dy * k)) k--
        if (k < 1) return false
        move(dx * k, dy * k, now)
        return true
    }

    /** دورية مربعة ثابتة (شرق، جنوب، غرب، شمال) حول نقطة البداية، وترجع إذا ابتعدت أكثر من الحد */
    private fun patrol(grid: Grid, now: Long): String {
        val dist = hypot(odoX.toFloat(), odoY.toFloat())
        if (dist > Cfg.leash) returning = true
        if (returning && dist <= Cfg.leash * 0.5f) returning = false

        if (returning) {
            val sx = if (odoX > 0) -1 else if (odoX < 0) 1 else 0
            val sy = if (odoY > 0) -1 else if (odoY < 0) 1 else 0
            val horizFirst = abs(odoX) >= abs(odoY)
            val tries = if (horizFirst) listOf(intArrayOf(sx, 0), intArrayOf(0, sy)) else listOf(intArrayOf(0, sy), intArrayOf(sx, 0))
            for (d in tries) {
                if (d[0] == 0 && d[1] == 0) continue
                val remain = if (d[0] != 0) abs(odoX) else abs(odoY)
                if (tryMove(grid, d[0], d[1], minOf(4, remain), now)) return "↩ يرجع لنقطة البداية"
            }
            pH = (pH + 1) % 4; legDone = 0f   // مسدود: غيّر اتجاه الدورية
            return "↩ مسدود، يلف"
        }

        val d = patrolDirs[pH]
        val remain = (Cfg.patrolSide - legDone).toInt().coerceAtLeast(1)
        if (tryMove(grid, d[0], d[1], minOf(4, remain), now)) {
            legDone += minOf(4, remain)
            if (legDone >= Cfg.patrolSide) { pH = (pH + 1) % 4; legDone = 0f }
            blocked = 0
            return "🔎 دورية"
        }
        // اتجاه مسدود (شجر/جدار): لف مع عقارب الساعة
        pH = (pH + 1) % 4; legDone = 0f; blocked++
        if (blocked >= 4) {
            blocked = 0
            return "🔎 محاصر - ينتظر"
        }
        return "🔎 دورية (لف)"
    }
}
