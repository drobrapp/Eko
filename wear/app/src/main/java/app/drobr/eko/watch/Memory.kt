package app.drobr.eko.watch

import android.content.Context
import java.util.Calendar

/**
 * Lo que Eko recuerda: cuándo le diste de comer, jugasteis, le hiciste mimos, le hablaste…
 * y lo que ha hecho mientras no estabas. Con eso te habla de vuestra historia.
 */
object Memory {
    fun record(ctx: Context, kind: String) =
        Needs.prefs(ctx).edit().putLong("m_$kind", System.currentTimeMillis()).apply()

    private fun last(ctx: Context, kind: String) = Needs.prefs(ctx).getLong("m_$kind", 0L)

    private fun dayStart(offset: Int = 0): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        c.add(Calendar.DAY_OF_YEAR, offset)
        return c.timeInMillis
    }
    private fun hourOf(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.HOUR_OF_DAY)

    /** Un recuerdo vuestro, si hay alguno que contar. */
    fun recall(ctx: Context): String? {
        val now = System.currentTimeMillis()
        val today = dayStart(); val yesterday = dayStart(-1)
        val p = Needs.prefs(ctx)
        val out = ArrayList<String>()
        val fed = last(ctx, "fed")
        if (fed >= today && hourOf(fed) < 12 && Calendar.getInstance().get(Calendar.HOUR_OF_DAY) >= 14)
            out += "Esta mañana me diste galleta, ¡estaba buenísima!"
        val played = last(ctx, "played")
        if (played in yesterday until today) out += "Ayer jugamos a la pelota, ¿repetimos?"
        if (played in 1 until now - 3 * 86_400_000L) out += "Hace días que no jugamos…"
        val pet = last(ctx, "pet")
        if (pet in 1 until now - 2 * 86_400_000L) out += "Hace mucho que no me haces mimitos…"
        val talked = last(ctx, "talked")
        if (talked in yesterday until today) out += "Ayer estuvimos charlando, me gustó"
        val hist = (p.getString("sHist", "") ?: "").split(",").filter { it.isNotBlank() }.mapNotNull { it.toIntOrNull() }
        val yd = hist.lastOrNull() ?: 0
        if (p.getString("sDay", "") != null && yd >= p.getInt("sGoal", 5000) && yd > 0)
            out += "Ayer caminamos ${Steps.fmt(yd)} pasos, ¡qué piernas!"
        val st = Steps.read(ctx).streak
        if (st >= 3) out += "Llevamos $st días seguidos caminando"
        return out.randomOrNull()
    }

    /** Lo que ha hecho mientras no estabas (si ha pasado un rato). */
    data class Away(val line: String, val inside: Boolean?, val x: Float)

    fun whileAway(ctx: Context, awayMs: Long, rainy: Boolean, hour: Float, nightNow: Boolean, inside: Boolean): Away? {
        if (awayMs < 30 * 60_000L) return null
        val x = 140f + kotlin.random.Random.nextFloat() * 200f
        val opts = ArrayList<Away>()
        if (rainy && !inside) opts += Away("He entrado en casa porque empezó a llover", true, 233f)
        if (hour in 7f..11.5f && last(ctx, "coffee") < dayStart()) {
            record(ctx, "coffee"); opts += Away("Me he tomado un café mientras no estabas", null, x)
        }
        if (nightNow) opts += Away("He estado leyendo un rato junto a la farola", false, 175f)
        if (awayMs > 3 * 3_600_000L && !nightNow) opts += Away("He echado una siestecita", true, 233f)
        if (!rainy && !nightNow) opts += Away("He estado paseando por el camino", false, x)
        if (!rainy) opts += Away("He estado mirando las nubes", false, 233f)
        opts += Away("He estado ordenando la casa", true, 140f)
        return opts.random()
    }
}
