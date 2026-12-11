package app.drobr.eko.watch

import android.content.Context
import java.time.LocalDate
import kotlin.random.Random

/** Tesoros que Eko encuentra contigo: regalos por pasos, meta, rachas y fechas especiales. */
object Treasures {
    data class T(val id: String, val name: String, val art: String, val rare: Boolean = false, val season: String? = null)

    val all = listOf(
        T("corona", "Corona de rey", "hat-crown.webp", rare = true),
        T("pajarita", "Pajarita roja", "bowtie.webp"),
        T("medalla", "Medalla dorada", "medal.webp"),
        T("globo", "Globo verde", "balloon.webp"),
        T("semilla", "Semilla misteriosa", "seed.webp"),
        T("varita", "Varita mágica", "wand.webp", rare = true),
        T("trofeo", "Trofeo de campeón", "deco-trophy.webp", rare = true),
        T("pelota", "Pelota de trapo", "juggle-ball.webp"),
        T("bruja", "Sombrero de bruja", "hat-witch.webp", season = "halloween"),
        T("capa", "Capa de vampiro", "cape-vampire.webp", season = "halloween"),
        T("duende", "Gorro de duende", "hat-elf.webp", season = "navidad"),
        T("reno", "Cuernos de reno", "hat-antler.webp", season = "navidad"),
        T("cumple", "Gorro de cumple", "hat-party.webp", season = "cumple"),
    )
    fun byId(id: String) = all.firstOrNull { it.id == id }

    enum class Why { STEPS, GOAL, STREAK, SEASON }
    private const val MAX_PER_DAY = 3

    private fun list(ctx: Context, key: String) = Needs.prefs(ctx).getString(key, "")!!.split(',').filter { it.isNotEmpty() }
    fun owned(ctx: Context) = list(ctx, "tOwned")
    fun pending(ctx: Context) = list(ctx, "tPending")

    fun season(d: LocalDate = LocalDate.now()): String? {
        val m = d.monthValue; val day = d.dayOfMonth
        return when {
            m == 1 && day == 24 -> "cumple"
            m == 12 || (m == 1 && day <= 6) -> "navidad"
            (m == 10 && day >= 25) || (m == 11 && day == 1) -> "halloween"
            else -> null
        }
    }

    /** Mete un regalo en la cola (sin repetir y como mucho 3 al día). */
    private fun grant(ctx: Context, why: Why): Boolean {
        val p = Needs.prefs(ctx); val today = LocalDate.now().toString()
        val count = if (p.getString("tDay", "") == today) p.getInt("tCount", 0) else 0
        if (count >= MAX_PER_DAY) return false
        val taken = owned(ctx) + pending(ctx)
        var pool = all.filter { it.id !in taken }
        pool = if (why == Why.SEASON) pool.filter { it.season == season() } else pool.filter { it.season == null }
        if (pool.isEmpty()) return false
        val rares = pool.filter { it.rare }; val commons = pool.filter { !it.rare }
        val pick = when {
            why == Why.STREAK && rares.isNotEmpty() -> rares.random()
            commons.isEmpty() -> rares.random()
            rares.isNotEmpty() && Random.nextFloat() < .15f -> rares.random()
            else -> commons.random()
        }
        p.edit().putString("tPending", (pending(ctx) + pick.id).joinToString(","))
            .putString("tDay", today).putInt("tCount", count + 1).apply()
        return true
    }

    /** Revisa si toca regalo: cada 2.000 pasos (50 %), meta del día, racha de 7 días y fechas especiales. */
    fun check(ctx: Context, steps: Int, goal: Int, streak: Int) {
        val p = Needs.prefs(ctx); val today = LocalDate.now().toString()
        val mark = if (p.getString("tStepDay", "") == today) p.getInt("tStepMark", 0) else 0
        val now = steps / 2000
        if (now > mark) {
            for (i in mark until now) if (Random.nextFloat() < .5f) grant(ctx, Why.STEPS)
            p.edit().putString("tStepDay", today).putInt("tStepMark", now).apply()
        }
        if (steps >= goal && goal > 0 && p.getString("tGoalDay", "") != today) { grant(ctx, Why.GOAL); p.edit().putString("tGoalDay", today).apply() }
        if (streak >= 7 && streak % 7 == 0 && p.getString("tStreakDay", "") != today) { grant(ctx, Why.STREAK); p.edit().putString("tStreakDay", today).apply() }
        if (season() != null && p.getString("tSeasonDay", "") != today) { grant(ctx, Why.SEASON); p.edit().putString("tSeasonDay", today).apply() }
    }

    /** Abre el siguiente regalo: pasa de la cola a la colección. */
    fun open(ctx: Context): T? {
        val q = pending(ctx); if (q.isEmpty()) return null
        val t = byId(q.first())
        Needs.prefs(ctx).edit().putString("tPending", q.drop(1).joinToString(","))
            .putString("tOwned", (owned(ctx) + q.first()).distinct().joinToString(",")).apply()
        return t
    }
}
