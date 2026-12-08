package app.drobr.eko.watch

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL

/**
 * El tiempo real de Granada (Open-Meteo: gratis y sin cuenta). Se consulta como mucho una vez cada hora
 * y se guarda, así el mundo de Eko sabe si llueve, nieva, hay nubes o hace frío aunque no haya conexión.
 */
object Weather {
    private const val LAT = 37.18
    private const val LON = -3.60
    private const val EVERY = 60 * 60_000L

    enum class Sky { CLEAR, CLOUDS, OVERCAST, FOG, RAIN, SNOW, STORM }

    data class Now(val sky: Sky, val temp: Float, val known: Boolean)

    fun read(ctx: Context): Now {
        val p = Needs.prefs(ctx)
        val at = p.getLong("wAt", 0)
        if (at == 0L || System.currentTimeMillis() - at > 6 * EVERY) return Now(Sky.CLEAR, 15f, false)
        return Now(sky(p.getInt("wCode", 0)), p.getFloat("wTemp", 15f), true)
    }

    private fun sky(code: Int) = when (code) {
        0 -> Sky.CLEAR
        1, 2 -> Sky.CLOUDS
        3 -> Sky.OVERCAST
        45, 48 -> Sky.FOG
        in 51..67, in 80..82 -> Sky.RAIN
        in 71..77, 85, 86 -> Sky.SNOW
        in 95..99 -> Sky.STORM
        else -> Sky.CLOUDS
    }

    /** Pide el tiempo en segundo plano si el guardado tiene más de una hora. */
    fun refresh(ctx: Context) {
        val p = Needs.prefs(ctx)
        if (System.currentTimeMillis() - p.getLong("wAt", 0) < EVERY) return
        Thread {
            runCatching {
                val url = URL("https://api.open-meteo.com/v1/forecast?latitude=$LAT&longitude=$LON&current=temperature_2m,weather_code")
                val con = (url.openConnection() as HttpURLConnection).apply { connectTimeout = 8000; readTimeout = 8000 }
                val body = con.inputStream.bufferedReader().use { it.readText() }
                con.disconnect()
                val cur = body.substringAfter("\"current\":{", "")
                val code = Regex("\"weather_code\":(\\d+)").find(cur)?.groupValues?.get(1)?.toInt() ?: return@runCatching
                val temp = Regex("\"temperature_2m\":(-?[\\d.]+)").find(cur)?.groupValues?.get(1)?.toFloat() ?: 15f
                p.edit().putInt("wCode", code).putFloat("wTemp", temp).putLong("wAt", System.currentTimeMillis()).apply()
            }
        }.start()
    }
}
