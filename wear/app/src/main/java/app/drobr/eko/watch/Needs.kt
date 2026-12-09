package app.drobr.eko.watch

import android.content.Context
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** Las necesidades de Eko (0 = lo necesita mucho, 100 = está feliz). Bajan solas con el tiempo. Nunca muere. */
enum class Need(val key: String, val perHour: Float) {
    HAMBRE("hambre", 7f),
    JUEGO("juego", 9f),
    CARINO("carino", 6f),
    SUENO("sueno", 4.5f),
}

object Needs {
    private const val PREFS = "eko"

    class State(val v: FloatArray, var sleeping: Boolean, var lastSeen: Long) {
        operator fun get(n: Need) = v[n.ordinal]
        fun lowest(): Need = Need.values().minBy { v[it.ordinal] }
        fun mood(): Mood {
            val low = v.min()
            return when {
                sleeping -> Mood.DORMIDO
                low < 20 -> Mood.TRISTE
                v[Need.HAMBRE.ordinal] < 35 -> Mood.HAMBRE
                v[Need.SUENO.ordinal] < 30 -> Mood.SUENO
                v[Need.JUEGO.ordinal] < 35 -> Mood.ABURRIDO
                v.average() > 70 -> Mood.CONTENTO
                else -> Mood.NORMAL
            }
        }
    }

    enum class Mood { NORMAL, CONTENTO, TRISTE, HAMBRE, ABURRIDO, SUENO, DORMIDO }

    /** Carga el estado y le aplica el paso del tiempo desde la última vez. */
    fun load(ctx: Context): State {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = p.getLong("t", now)
        val s = State(
            FloatArray(4) { p.getFloat(Need.values()[it].key, 80f) },
            p.getBoolean("sleeping", false),
            p.getLong("seen", now),
        )
        val hours = max(0f, (now - last) / 3_600_000f)
        if (hours > 0f) {
            for (n in Need.values()) {
                var d = -n.perHour * hours
                if (s.sleeping) d = if (n == Need.SUENO) 22f * hours else d * 0.4f
                s.v[n.ordinal] = min(100f, max(0f, s.v[n.ordinal] + d))
            }
            // Se despierta solo cuando ya ha descansado
            if (s.sleeping && s[Need.SUENO] >= 100f) s.sleeping = false
        }
        save(ctx, s)
        return s
    }

    fun save(ctx: Context, s: State) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            Need.values().forEach { putFloat(it.key, s.v[it.ordinal]) }
            putBoolean("sleeping", s.sleeping)
            putLong("seen", s.lastSeen)
            putLong("t", System.currentTimeMillis())
        }.apply()
    }

    fun give(ctx: Context, n: Need, amount: Float): State {
        val s = load(ctx)
        s.v[n.ordinal] = min(100f, s.v[n.ordinal] + amount)
        if (n == Need.SUENO) s.sleeping = true
        save(ctx, s)
        return s
    }

    fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** Lo que dice Eko. Muchas frases por situación para que no se repita. */
object Lines {
    private val calls = mapOf(
        Need.HAMBRE to listOf(
            "Oye… mi tripa hace ruidos raros",
            "¿Hay algo de comer por ahí?",
            "Tengo un hambre de piedra",
            "Me comería una galletita…",
            "¿Me das algo? Solo un poquito",
        ),
        Need.JUEGO to listOf(
            "¿Jugamos un ratito?",
            "Me aburro muchísimo",
            "¡Vamos a hacer algo!",
            "¿Me lanzas la pelota?",
            "Llevo rato mirando la pared",
        ),
        Need.CARINO to listOf(
            "Te echo de menos",
            "¿Sigues ahí?",
            "Hace mucho que no me haces caso…",
            "Un mimito y ya está, de verdad",
            "Estoy aquí, por si acaso",
        ),
        Need.SUENO to listOf(
            "Se me cierran los ojitos…",
            "Tengo sueñooo",
            "¿Me acuestas?",
            "Bostezo y bostezo",
        ),
    )
    private val thanks = mapOf(
        Need.HAMBRE to listOf("¡Ñam! Qué rico", "Mmm, justo lo que quería", "Gracias, ya estoy lleno"),
        Need.JUEGO to listOf("¡Otra, otra!", "¡Qué divertido!", "Te he ganado, ¿eh?"),
        Need.CARINO to listOf("Jijiji, cosquillas", "Qué gustito", "Me encanta cuando haces eso"),
        Need.SUENO to listOf("Buenas noches…", "Zzz…", "Hasta luego…"),
    )
    private val back = listOf("¡Ya era hora! Te esperaba", "¡Has vuelto!", "Hola, hola, hola", "¡Te estaba buscando!")
    private val idle = listOf("Hola", "¿Qué tal?", "Aquí estoy", "Hoy es un buen día", "Tralarí…")

    fun call(n: Need) = calls.getValue(n).random()
    fun thanks(n: Need) = thanks.getValue(n).random()
    fun back() = back.random()
    fun idle() = idle.random()
    fun later() = listOf("Vale… te espero aquí", "Bueno, luego entonces", "Vale, vale").random()
    /** Lo que te cuenta si le preguntas cómo está (mantener pulsado en el paisaje). */
    fun feel(s: Needs.State, steps: Int): String {
        val low = s.lowest()
        return when {
            s[low] < 20f -> when (low) {
                Need.HAMBRE -> "Me muero de hambre…"
                Need.JUEGO -> "Me aburro muchísimo…"
                Need.CARINO -> "Me siento un poco solo…"
                Need.SUENO -> "No puedo más de sueño…"
            }
            s[low] < 45f -> when (low) {
                Need.HAMBRE -> "Tengo un poco de hambre"
                Need.JUEGO -> "Me apetece jugar un rato"
                Need.CARINO -> "Me vendrían bien unos mimitos"
                Need.SUENO -> "Tengo algo de sueño"
            }
            s.v.average() > 75 -> listOf("¡Estoy genial!", "Hoy me siento de maravilla", "¡Feliz como una perdiz!").random()
            steps > 1000 && Random.nextBoolean() -> "Bien. Hoy llevamos ${Steps.fmt(steps)} pasos"
            else -> listOf("Bien, aquí tranquilo", "Estoy bien, ¿y tú?", "Todo en orden por aquí").random()
        }
    }
    fun wake() = listOf("Mmm… ¿ya es de día?", "¡Buenos días!", "Uaaah… hola").random()
}
