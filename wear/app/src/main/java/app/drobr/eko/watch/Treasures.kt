package app.drobr.eko.watch

import android.content.Context
import java.time.LocalDate
import kotlin.random.Random

/** Tesoros que Eko encuentra contigo: comunes, raros y especiales (sus complementos), según la estación. */
object Treasures {
    enum class Tier(val label: String) { COMUN("COMÚN"), RARO("RARO"), ESPECIAL("ESPECIAL") }
    /** season: "todo", "invierno", "primavera", "verano", "otono". cumple: solo sale el 24 de enero. */
    data class T(val id: String, val name: String, val art: String, val tier: Tier, val season: String = "todo", val onlyBirthday: Boolean = false)

    private fun c(id: String, name: String, art: String, s: String = "todo") = T(id, name, art, Tier.COMUN, s)
    private fun r(id: String, name: String, art: String, s: String = "todo") = T(id, name, art, Tier.RARO, s)
    private fun e(id: String, name: String, art: String, s: String = "todo", bday: Boolean = false) = T(id, name, art, Tier.ESPECIAL, s, bday)

    val all = listOf(
        // ----- comunes -----
        c("semilla", "Semilla misteriosa", "seed.webp"), c("pelota", "Pelota de trapo", "juggle-ball.webp"),
        c("piedra", "Piedra bonita", "t/piedra.webp"), c("pluma", "Pluma azul", "t/pluma.webp"),
        c("caramelo", "Caramelo", "t/caramelo.webp"), c("ramita", "Ramita", "t/ramita.webp"), c("botella", "Botella vacía", "t/botella.webp"),
        c("copo", "Copo de nieve", "clay/snow.webp", "invierno"), c("pina", "Piña de pino", "t/pina.webp", "invierno"),
        c("bellota", "Bellota", "t/bellota.webp", "invierno"), c("acebo", "Ramita de acebo", "t/acebo.webp", "invierno"),
        c("mandarina", "Mandarina", "t/mandarina.webp", "invierno"), c("castana_asada", "Castaña asada", "t/castana_asada.webp", "invierno"),
        c("turron", "Turrón", "t/turron.webp", "invierno"),
        c("flor", "Florecita", "t/flor.webp", "primavera"), c("margarita", "Margarita", "t/margarita.webp", "primavera"),
        c("mariquita", "Mariquita", "t/mariquita.webp", "primavera"), c("brote", "Brote", "t/brote.webp", "primavera"),
        c("huevo", "Huevito azul", "t/huevo.webp", "primavera"), c("trebol", "Trébol", "t/trebol.webp", "primavera"),
        c("fresa", "Fresa", "t/fresa.webp", "primavera"),
        c("concha", "Concha", "t/concha.webp", "verano"), c("estrella_mar", "Estrella de mar", "t/estrella_mar.webp", "verano"),
        c("piedra_playa", "Piedrecita de playa", "t/piedra_playa.webp", "verano"), c("sandia", "Trocito de sandía", "t/sandia.webp", "verano"),
        c("polo", "Polo de fresa", "t/polo.webp", "verano"), c("abanico", "Abanico", "t/abanico.webp", "verano"),
        c("cerezas", "Cerezas", "t/cerezas.webp", "verano"),
        c("hoja", "Hoja de otoño", "t/hoja.webp", "otono"), c("seta", "Seta", "t/seta.webp", "otono"),
        c("castana", "Castaña", "t/castana.webp", "otono"), c("manzana", "Manzana", "t/manzana.webp", "otono"),
        c("arce", "Hoja de arce", "t/arce.webp", "otono"), c("calabacita", "Calabacita", "t/calabacita.webp", "otono"),
        c("nuez", "Nuez", "t/nuez.webp", "otono"),
        // ----- raros -----
        r("medalla", "Medalla dorada", "medal.webp"), r("varita", "Varita mágica", "wand.webp"), r("trofeo", "Trofeo", "deco-trophy.webp"),
        r("brujula", "Brújula", "t/brujula.webp"), r("llave", "Llave antigua", "t/llave.webp"), r("farolillo", "Farolillo", "t/farolillo.webp"),
        r("botella_mensaje", "Botella con mensaje", "t/botella_mensaje.webp"), r("globo", "Globo verde", "balloon.webp"),
        r("bola_nieve", "Bola de nieve", "t/bola_nieve.webp", "invierno"),
        r("trebol4", "Trébol de cuatro hojas", "t/trebol4.webp", "primavera"), r("cometa", "Cometa", "t/cometa.webp", "primavera"),
        r("regadera", "Regadera", "t/regadera.webp", "primavera"),
        r("caracola", "Caracola", "t/caracola.webp", "verano"), r("cubo", "Cubo de playa", "t/cubo.webp", "verano"),
        r("paraguas", "Paraguas", "umbrella.webp", "otono"), r("cesta", "Cesta de setas", "t/cesta.webp", "otono"),
        // ----- especiales: complementos que Eko se puede poner -----
        e("corona", "Corona de rey", "hat-crown.webp"), e("pajarita", "Pajarita roja", "bowtie.webp"),
        e("gafas", "Gafas de leer", "glasses.webp"), e("gafas_sol", "Gafas de sol", "t/gafas_sol.webp"),
        e("santa", "Gorro de Papá Noel", "hat-santa.webp", "invierno"), e("duende", "Gorro de duende", "hat-elf.webp", "invierno"),
        e("reno", "Cuernos de reno", "hat-antler.webp", "invierno"), e("bufanda", "Bufanda", "scarf.webp", "invierno"),
        e("cumple", "Gorro de cumple", "hat-party.webp", "invierno", bday = true),
        e("corona_flores", "Corona de flores", "t/corona_flores.webp", "primavera"),
        e("sombrero_paja", "Sombrero de paja", "t/sombrero_paja.webp", "verano"),
        e("bruja", "Sombrero de bruja", "hat-witch.webp", "otono"), e("capa", "Capa de vampiro", "cape-vampire.webp", "otono"),
        e("calabaza", "Gorro de calabaza", "hat-pumpkin.webp", "otono"),
    )
    fun byId(id: String) = all.firstOrNull { it.id == id }

    enum class Why { STEPS, GOAL, STREAK, STREAK30, DATE }
    private const val MAX_PER_DAY = 3

    private fun list(ctx: Context, key: String) = Needs.prefs(ctx).getString(key, "")!!.split(',').filter { it.isNotEmpty() }
    fun owned(ctx: Context) = list(ctx, "tOwned")
    fun pending(ctx: Context) = list(ctx, "tPending")
    fun has(ctx: Context, id: String) = id in owned(ctx)

    fun season(d: LocalDate = LocalDate.now()) = when (d.monthValue) { 12, 1, 2 -> "invierno"; 3, 4, 5 -> "primavera"; 6, 7, 8 -> "verano"; else -> "otono" }
    private fun birthday(d: LocalDate = LocalDate.now()) = d.monthValue == 1 && d.dayOfMonth == 24

    /** Mete un regalo en la cola: 65 % común, 25 % raro, 10 % especial; sin repetir y como mucho 3 al día. */
    private fun grant(ctx: Context, why: Why): Boolean {
        val p = Needs.prefs(ctx); val today = LocalDate.now().toString()
        val count = if (p.getString("tDay", "") == today) p.getInt("tCount", 0) else 0
        if (count >= MAX_PER_DAY) return false
        val taken = owned(ctx) + pending(ctx); val sea = season(); val bday = birthday()
        val pool = all.filter { it.id !in taken && (it.season == "todo" || it.season == sea) && (!it.onlyBirthday || bday) }
        if (pool.isEmpty()) return false
        val roll = Random.nextFloat()
        val want = when (why) {
            Why.STREAK30 -> Tier.ESPECIAL
            Why.STREAK -> if (roll < .25f) Tier.ESPECIAL else Tier.RARO
            Why.DATE -> Tier.ESPECIAL
            else -> if (roll < .10f) Tier.ESPECIAL else if (roll < .35f) Tier.RARO else Tier.COMUN
        }
        // el gorro de cumple, ese día, es el regalo
        val pick = pool.firstOrNull { it.onlyBirthday && bday && why == Why.DATE }
            ?: pool.filter { it.tier == want }.randomOrNull()
            ?: pool.filter { it.tier.ordinal >= want.ordinal }.randomOrNull()
            ?: pool.random()
        p.edit().putString("tPending", (pending(ctx) + pick.id).joinToString(","))
            .putString("tDay", today).putInt("tCount", count + 1).apply()
        return true
    }

    /** Revisa si toca regalo: cada 2.000 pasos (50 %), meta del día, rachas de 7 y 30 días, y fechas señaladas. */
    fun check(ctx: Context, steps: Int, goal: Int, streak: Int) {
        val p = Needs.prefs(ctx); val d = LocalDate.now(); val today = d.toString()
        val mark = if (p.getString("tStepDay", "") == today) p.getInt("tStepMark", 0) else 0
        val now = steps / 2000
        if (now > mark) {
            for (i in mark until now) if (Random.nextFloat() < .5f) grant(ctx, Why.STEPS)
            p.edit().putString("tStepDay", today).putInt("tStepMark", now).apply()
        }
        if (steps >= goal && goal > 0 && p.getString("tGoalDay", "") != today) { grant(ctx, Why.GOAL); p.edit().putString("tGoalDay", today).apply() }
        if (streak >= 7 && streak % 7 == 0 && p.getString("tStreakDay", "") != today) {
            grant(ctx, if (streak % 30 == 0) Why.STREAK30 else Why.STREAK); p.edit().putString("tStreakDay", today).apply()
        } else if (streak >= 30 && streak % 30 == 0 && p.getString("tStreakDay", "") != today) {
            grant(ctx, Why.STREAK30); p.edit().putString("tStreakDay", today).apply()
        }
        // en el mes de cada fiesta sale seguro al menos un complemento de esa fiesta (aunque ya lleves 3 regalos hoy)
        val fest = when (d.monthValue) { 12 -> listOf("santa", "duende", "reno"); 10 -> listOf("calabaza", "bruja", "capa"); else -> null }
        val monthKey = "${d.year}-${d.monthValue}"
        if (fest != null && p.getString("tFestMonth", "") != monthKey) {
            val taken = owned(ctx) + pending(ctx)
            if (fest.none { it in taken }) p.edit().putString("tPending", (pending(ctx) + fest.first()).joinToString(",")).apply()
            p.edit().putString("tFestMonth", monthKey).apply()
        }
        // tu cumpleaños, Nochebuena y Halloween: un especial de regalo
        val special = birthday(d) || (d.monthValue == 12 && d.dayOfMonth == 24) || (d.monthValue == 10 && d.dayOfMonth == 31)
        if (special && p.getString("tDateDay", "") != today) { grant(ctx, Why.DATE); p.edit().putString("tDateDay", today).apply() }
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
