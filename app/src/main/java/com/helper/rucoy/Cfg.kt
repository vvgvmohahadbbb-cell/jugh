package com.helper.rucoy

import android.content.Context

/** كل الإحداثيات بالنسبة لشاشة مرجعية 1600x720 (نفس فيديوك). التطبيق يحوّلها تلقائياً لشاشة جوالك. */
object Cfg {
    const val W = 1600
    const val H = 720

    // مركز الشخصية على الشاشة + حجم المربع (tile)
    const val PX = 832
    const val PY = 372
    const val TILE = 86

    // شريط الدم والمانا (أعلى اليسار)
    const val HP_X0 = 68
    const val HP_X1 = 486

    // أزرار
    const val SKILL_X = 135
    const val SKILL_Y = 405
    const val MANA_POT_X = 135
    const val MANA_POT_Y = 525
    const val HP_POT_X = 135
    const val HP_POT_Y = 650
    const val HAND_X = 1555
    const val HAND_Y = 172

    // إعدادات يغيّرها المستخدم من التطبيق
    @Volatile var hpDrink = 0.55f      // يشرب بوشن الدم تحت هذه النسبة
    @Volatile var mpDrink = 0.20f      // يشرب بوشن المانا تحت هذه النسبة
    @Volatile var minDist = 2.5f       // أقل مسافة (مربعات) قبل ما يبتعد عن الوحش
    @Volatile var rangeTiles = 6.5f    // أبعد مسافة للهجوم والمهارة
    @Volatile var attackGapMs = 3000L  // إذا دم الهدف ما تغيّر هذي المدة، يعيد الضغط عليه
    @Volatile var idleMs = 2500L       // كم ينتظر الوحوش قبل ما يبدأ الدورية
    @Volatile var patrolSide = 8f      // طول ضلع مربع الدورية (مربعات)
    @Volatile var leash = 16f          // أبعد مسافة عن نقطة البداية
    @Volatile var msPerTile = 380L     // زمن قطع مربع واحد (لمعرفة متى وصل)

    fun load(c: Context) {
        val p = c.getSharedPreferences("cfg2", Context.MODE_PRIVATE)
        hpDrink = p.getFloat("hp", 55f) / 100f
        mpDrink = p.getFloat("mp", 20f) / 100f
        minDist = p.getFloat("min", 2.5f)
        rangeTiles = p.getFloat("range", 6.5f)
        attackGapMs = p.getLong("gap", 3000L)
        idleMs = p.getLong("idle", 2500L)
        patrolSide = p.getFloat("side", 8f)
        leash = p.getFloat("leash", 16f)
        msPerTile = p.getLong("mpt", 380L)
    }

    fun save(
        c: Context, hp: Float, mp: Float, min: Float, range: Float, gap: Long,
        idle: Long, side: Float, leashV: Float, mpt: Long
    ) {
        c.getSharedPreferences("cfg2", Context.MODE_PRIVATE).edit()
            .putFloat("hp", hp.coerceIn(5f, 95f))
            .putFloat("mp", mp.coerceIn(0f, 95f))
            .putFloat("min", min.coerceIn(1f, 6f))
            .putFloat("range", range.coerceIn(2f, 9f))
            .putLong("gap", gap.coerceIn(1000L, 15000L))
            .putLong("idle", idle.coerceIn(0L, 60000L))
            .putFloat("side", side.coerceIn(3f, 20f))
            .putFloat("leash", leashV.coerceIn(5f, 40f))
            .putLong("mpt", mpt.coerceIn(150L, 900L))
            .apply()
        load(c)
    }
}
