package app.drobr.eko.watch

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Pasos y paseos con el contador de pasos del reloj.
 * - Pasos de hoy, meta adaptativa (media de tus últimos días, un poco por encima) y racha de días cumplidos.
 * - Caminar le sienta bien a Eko: cada 1000 pasos sube su juego y su cariño.
 */
object Steps {
    data class Update(val today: Int, val goal: Int, val streak: Int, val hitNow: Boolean)

    private fun dayKey(offset: Int = 0): String {
        val c = Calendar.getInstance(); c.add(Calendar.DAY_OF_YEAR, offset)
        return SimpleDateFormat("yyyyMMdd", Locale.US).format(c.time)
    }

    /** Se llama con el valor del contador (pasos acumulados desde que se encendió el reloj). */
    fun onCounter(ctx: Context, total: Float): Update {
        val p = Needs.prefs(ctx)
        val e = p.edit()
        val last = p.getFloat("sLast", -1f)
        val delta = when {
            last < 0f -> 0
            total < last -> total.toInt()          // el reloj se ha reiniciado
            else -> (total - last).toInt()
        }
        e.putFloat("sLast", total)

        val today = dayKey()
        var day = p.getString("sDay", today)!!
        var steps = p.getInt("sToday", 0)
        var goal = p.getInt("sGoal", 5000)
        var credited = p.getInt("sCredited", 0)
        if (day != today) {
            // día nuevo: guarda el de ayer en el historial y recalcula la meta
            val hist = (p.getString("sHist", "") ?: "").split(",").filter { it.isNotBlank() }.map { it.toInt() }.toMutableList()
            hist += steps
            while (hist.size > 7) hist.removeAt(0)
            e.putString("sHist", hist.joinToString(","))
            val real = hist.filter { it > 300 }
            if (real.size >= 3) goal = ((real.average() * 1.05 / 500).roundToInt() * 500).coerceIn(3000, 12000)
            steps = 0; credited = 0; day = today
        }
        steps += delta

        // le sienta bien: cada 1000 pasos
        val k = steps / 1000
        if (k > credited) {
            val n = k - credited
            Needs.give(ctx, Need.JUEGO, 6f * n)
            Needs.give(ctx, Need.CARINO, 3f * n)
            credited = k
        }

        // meta y racha
        var streak = p.getInt("sStreak", 0)
        val hitDay = p.getString("sHitDay", "")
        var hitNow = false
        if (steps >= goal && hitDay != today) {
            streak = if (hitDay == dayKey(-1)) streak + 1 else 1
            e.putString("sHitDay", today)
            e.putBoolean("sCelebrate", true)      // Eko lo celebra la próxima vez que lo veas
            hitNow = true
        }
        e.putString("sDay", day).putInt("sToday", steps).putInt("sGoal", goal)
            .putInt("sCredited", credited).putInt("sStreak", streak).apply()
        return Update(steps, goal, shownStreak(streak, if (hitNow) today else hitDay), hitNow)
    }

    private fun shownStreak(streak: Int, hitDay: String?) =
        if (hitDay == dayKey() || hitDay == dayKey(-1)) streak else 0

    /** ¿Hay una meta cumplida sin celebrar? (y la marca como celebrada) */
    fun takeCelebration(ctx: Context): Boolean {
        val p = Needs.prefs(ctx)
        if (!p.getBoolean("sCelebrate", false)) return false
        p.edit().putBoolean("sCelebrate", false).apply()
        return true
    }

    fun read(ctx: Context): Update {
        val p = Needs.prefs(ctx)
        val sameDay = p.getString("sDay", "") == dayKey()
        return Update(if (sameDay) p.getInt("sToday", 0) else 0, p.getInt("sGoal", 5000),
            shownStreak(p.getInt("sStreak", 0), p.getString("sHitDay", "")), false)
    }

    /** Lee el contador una vez (para el latido en segundo plano). Espera como mucho 3 s. */
    fun sample(ctx: Context): Update? {
        val sm = ctx.getSystemService(SensorManager::class.java) ?: return null
        val sensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return null
        var value = -1f
        val latch = CountDownLatch(1)
        val l = object : SensorEventListener {
            override fun onSensorChanged(ev: SensorEvent) { value = ev.values[0]; latch.countDown() }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        return try {
            if (!sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_NORMAL)) return null
            latch.await(3, TimeUnit.SECONDS)
            if (value < 0f) null else onCounter(ctx, value)
        } catch (e: SecurityException) { null } finally { sm.unregisterListener(l) }
    }

    /** Con la app abierta: escucha el contador y sabe si estás caminando ahora mismo. */
    class Live(private val ctx: Context, private val onUpdate: (Update) -> Unit) : SensorEventListener {
        private val sm = ctx.getSystemService(SensorManager::class.java)
        private val recent = ArrayDeque<Pair<Long, Float>>()
        var walkingNow = false; private set

        fun start() {
            val s = sm?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return
            runCatching { sm.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL) }
        }
        fun stop() { runCatching { sm?.unregisterListener(this) } }

        override fun onSensorChanged(ev: SensorEvent) {
            val now = System.currentTimeMillis()
            recent.addLast(now to ev.values[0])
            while (recent.isNotEmpty() && now - recent.first().first > 45_000) recent.removeFirst()
            walkingNow = recent.size > 1 && recent.last().second - recent.first().second >= 30
            onUpdate(onCounter(ctx, ev.values[0]))
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}

        /** Si llevas 20 s sin dar pasos, ya no estás caminando. */
        fun tick() {
            if (recent.isNotEmpty() && System.currentTimeMillis() - recent.last().first > 20_000) walkingNow = false
        }
    }

    fun fmt(n: Int): String = String.format(Locale("es", "ES"), "%,d", n).replace(',', '.')
}
