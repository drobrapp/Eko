package app.drobr.eko.watch

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.SurfaceHolder
import androidx.wear.watchface.CanvasType
import androidx.wear.watchface.ComplicationSlot
import androidx.wear.watchface.ComplicationSlotsManager
import androidx.wear.watchface.DrawMode
import androidx.wear.watchface.Renderer
import androidx.wear.watchface.TapEvent
import androidx.wear.watchface.TapType
import androidx.wear.watchface.WatchFace
import androidx.wear.watchface.WatchFaceService
import androidx.wear.watchface.WatchFaceType
import androidx.wear.watchface.WatchState
import androidx.wear.watchface.style.CurrentUserStyleRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** La esfera de Eko: la hora arriba y Eko asomado al cristal; cuando quiere algo, se aleja y te lo pide. */
class EkoFace : WatchFaceService() {
    override suspend fun createWatchFace(
        surfaceHolder: SurfaceHolder,
        watchState: WatchState,
        complicationSlotsManager: ComplicationSlotsManager,
        currentUserStyleRepository: CurrentUserStyleRepository,
    ): WatchFace {
        val r = EkoFaceRenderer(this, surfaceHolder, watchState, currentUserStyleRepository)
        return WatchFace(WatchFaceType.DIGITAL, r).setTapListener(r)
    }
}

class EkoFaceRenderer(
    private val ctx: Context,
    surfaceHolder: SurfaceHolder,
    watchState: WatchState,
    repo: CurrentUserStyleRepository,
) : Renderer.CanvasRenderer2<EkoFaceRenderer.Assets>(surfaceHolder, repo, watchState, CanvasType.HARDWARE, 33L, false),
    WatchFace.TapListener {

    class Assets : Renderer.SharedAssets { override fun onDestroy() {} }
    override suspend fun createSharedAssets() = Assets()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)   // sin "immediate": arranca cuando la esfera ya está montada
    override fun onDestroy() { live.stop(); scope.cancel(); super.onDestroy() }

    // ---------- arte ----------
    private fun art(n: String): Bitmap = ctx.assets.open("art/$n").use { BitmapFactory.decodeStream(it) }
    private val bSun = art("sun.webp"); private val bMoon = art("moon.webp"); private val bCloud = art("cloud.webp")
    private val bCookie = art("cookie.webp"); private val bBall = art("ball.webp"); private val bHeart = art("fx-heart.webp")
    private val bZ = art("z.webp"); private val bMic = art("mic.webp")
    private val img = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()

    // ---------- tiempo ----------
    private val t0 = System.nanoTime()
    private fun now() = (System.nanoTime() - t0) / 1e9f
    private var last = 0f
    private var u = 1f; private var w = 0f; private var h = 0f
    private val visibleNow = watchState.isVisible   // para saber desde cualquier sitio si la esfera se está viendo
    private fun X(v: Float) = v * u

    // ---------- estado de Eko en la esfera ----------
    private var s = Needs.load(ctx)
    private var far = false            // false = asomado de cerca; true = se ha alejado y te pide algo
    private var farT = 0f              // 0..1 transición
    private var askNeed: Need? = null; private var askLine = ""; private var askUntil = 0f
    private var sayLine = ""; private var sayUntil = 0f
    private var nextBlink = 2f; private var lookX = 0f; private var nextLook = 3f
    private var hello = -9f; private var lastReload = -99f
    // esconderse y asomarse
    private var hidden = false; private var hideT = 0f; private var nextHide = 30f; private var showAt = 0f
    private var lastVisibleMs = 0L
    // charla: de vez en cuando se aleja un momento para contarte algo
    private var chatting = false; private var nextChat = 40f; private var lastChat = ""
    // gestos
    private var waveAt = -9f; private var squishAt = -9f; private var sneezeAt = -9f; private var yawnAt = -9f; private var nextSneeze = 60f
    private var lookY = 0f
    // pillarlo haciendo cosas: 1 taza, 2 libro, 3 palomitas, 4 pelota, 5 mirar nubes, 6 estirarse
    private var doing = 0; private var doAt = -99f; private var noticeAt = -99f; private var noticed = false
    // te sigue con la mirada al inclinar el reloj
    private var tiltUntil = -9f; private var gx = 0f; private var gy = 0f; private var tiltOn = false
    private val tiltL = object : android.hardware.SensorEventListener {
        override fun onSensorChanged(e: android.hardware.SensorEvent) { gx = e.values[0]; gy = e.values[1] }
        override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {}
    }
    // toques: guiños, mejillas, y si le das mucho se enfada
    private var winkL = -9f; private var winkR = -9f; private var blushUntil = -9f; private var grumpyUntil = -9f
    private val pokes = ArrayDeque<Float>()
    // hipo y rutina de pasos
    private var hipAt = -99f; private var nextHip = 200f + Random.nextFloat() * 200f
    private var stepsSeen = -1; private var stepsChangedMs = System.currentTimeMillis(); private var lastNudgeMs = 0L
    private var snowy = false; private var lastTouch = -99f
    private var lastWxTry = -999f
    private var riseUntil = -9f; private var riseT = 0f   // sube un poco (comer, mimos, pillarlo a sus cosas)
    // regalos: 0 nada, 1 esperando a que lo abras, 2 abierto (se ve el tesoro)
    private var giftPhase = 0; private var giftAt = -99f; private var openAt = -99f; private var giftT = 0f
    private var giftItem: Treasures.T? = null; private var giftBmp: Bitmap? = null; private var giftPending = 0
    private var closeSay = ""; private var closeSayUntil = -9f
    private var galleryOpen = false; private var galleryPage = 0; private var galleryAt = -99f
    private var wakeTapAt = -9f; private var playAt = -99f; private var crownOn = false; private var permAsked = false
    private val tBmps = HashMap<String, Bitmap>()
    private fun tBmp(t: Treasures.T) = tBmps.getOrPut(t.id) { art(t.art) }
    // lo que pasa en el reloj
    private var charging = false; private var lastCheck = -99f
    private var walkingYou = false; private var cheerUntil = 0f
    private var eatAt = -99f; private var petAt = -99f     // comiendo galleta / recibiendo mimos
    private var hourNow = 12f; private var riseNow = 8f; private var sunX = 233f
    private var monthNow = 1; private var dayNow = 1; private var glassesUntil = 0f
    private var rainy = false; private var chilly = false
    private var wxNow: Weather.Now? = null; private var nightNow = 0f; private var stepsToday = 0; private var battPct = 100
    private val live = Steps.Live(ctx) { u -> if (u.hitNow && Steps.takeCelebration(ctx)) celebrate() }

    private fun onVisible() {
        s = Needs.load(ctx)
        hello = now()
        // sin necesidades que se gastan: de vez en cuando, por gusto, te pide algo (como mucho cada 20 min)
        val p0 = Needs.prefs(ctx); val nowMs = System.currentTimeMillis()
        if (!asleep() && !Quiet.night() && nowMs - p0.getLong("askAt", 0) > 20 * 60_000L && Random.nextFloat() < .2f) {
            p0.edit().putLong("askAt", nowMs).apply(); ask(wish())
        } else {
            val p = Needs.prefs(ctx)
            val msg = p.getString("faceMsg", "") ?: ""
            if (msg.isNotEmpty() && System.currentTimeMillis() - p.getLong("faceMsgAt", 0) < 3_600_000L) {
                p.edit().putString("faceMsg", "").apply()
                say(msg, 6f)
            }
        }
    }

    /** Cada vez que levantas la muñeca. */
    private fun onWake() {
        val t = now()
        hello = t
        val nowMs = System.currentTimeMillis(); val away = if (lastVisibleMs == 0L) 0L else nowMs - lastVisibleMs; lastVisibleMs = nowMs
        if (hidden) { if (Random.nextFloat() < .6f) { hidden = false; nextHide = t + 30f + Random.nextFloat() * 30f } ; return }
        if (Steps.takeCelebration(ctx)) { celebrate(); return }
        if (away > 3_600_000L && !asleep() && !far) { say("¡Has vuelto!", 3.5f); cheerUntil = t + 2f }
        tiltStart()
        refreshOwned()
        crownOn = wear.isEmpty() && "corona" in ownedSet && Random.nextFloat() < .25f   // si tiene la corona, a veces se la pone
        if (giftPending > 0) return   // hay regalo esperando: que sea lo primero que veas
        // llevas mucho rato sin moverte (de día): te propone un paseo
        if (!far && !asleep() && hourNow in 10f..21f && nowMs - stepsChangedMs > 75 * 60_000L && nowMs - lastNudgeMs > 2 * 3_600_000L) {
            lastNudgeMs = nowMs
            say(listOf("Llevamos mucho rato quietos… ¿damos un paseo?", "¿Estiramos las piernas un poquito?", "¡Me apetece andar! ¿Vamos?").random(), 4.5f); return
        }
        if (!far && !asleep() && !charging && hourNow >= 7f && hourNow < 23f && Random.nextFloat() < .45f) { startDoing(t); return }
        if (hourNow >= riseNow - .5f && hourNow < riseNow + 1.5f && Random.nextFloat() < .5f) yawnAt = t + 1.2f   // bostezo mañanero
        if (t > glassesUntil && Random.nextFloat() < (if (hourNow >= 19f) .25f else .1f)) glassesUntil = t + 60f + Random.nextFloat() * 120f   // gafas porque le apetece
        if (!far && Random.nextFloat() < .4f) scope.launch { kotlinx.coroutines.delay(1300); chat() }        // y a veces te cuenta algo
    }

    private fun tiltStart() {
        if (visibleNow.value != true) return
        tiltUntil = now() + 6f
        if (tiltOn) return
        val sm = ctx.getSystemService(android.hardware.SensorManager::class.java) ?: return
        val sn = sm.getDefaultSensor(android.hardware.Sensor.TYPE_GRAVITY) ?: return
        tiltOn = runCatching { sm.registerListener(tiltL, sn, android.hardware.SensorManager.SENSOR_DELAY_UI) }.getOrDefault(false)
    }
    private fun tiltStop() {
        if (!tiltOn) return
        runCatching { ctx.getSystemService(android.hardware.SensorManager::class.java)?.unregisterListener(tiltL) }; tiltOn = false
    }

    /** Al levantar la muñeca a veces lo pillas haciendo sus cosas; al verte, lo deja y te saluda. */
    private fun startDoing(t: Float) {
        val h = hourNow; val dow = java.time.LocalDate.now().dayOfWeek.value
        val opts = mutableListOf(4, 5)
        if (h < riseNow + 2.5f) opts += listOf(6, 6, 1, 1)
        if (h in 16f..20f) opts += listOf(1, 1)
        if (h in 10f..19.5f) opts += 2
        if (h >= 19.5f) opts += if (dow == 5 || dow == 6) listOf(3, 3, 3) else listOf(2, 2, 2)
        doing = opts.random(); doAt = t; noticeAt = t + 1.8f + Random.nextFloat() * .9f; noticed = false
        hello = -9f
    }
    private val greets = listOf("¡Ay, hola!", "¡Me has pillado!", "¡Hola! Estaba a mis cosas", "¡Anda, eres tú!", "¡Ups! ¡Hola!")

    private fun celebrate() {
        val st = Steps.read(ctx)
        hidden = false
        say("¡Meta cumplida! ${Steps.fmt(st.today)} pasos", 5f); cheerUntil = now() + 5f
        Buzz.joy(ctx)
    }

    /** Qué le apetece ahora (según la hora, sin barras que se vacían). */
    private fun wish(): Need {
        val opts = mutableListOf(Need.HAMBRE, Need.JUEGO, Need.CARINO, Need.CARINO)
        if (hourNow in 13f..15.5f || hourNow in 17f..19f) opts += listOf(Need.HAMBRE, Need.HAMBRE)
        return opts.random()
    }
    private fun wishLine(n: Need) = when (n) {
        Need.HAMBRE -> listOf("¿Me das una galleta?", "¿Merendamos algo?", "Me apetece una galletita…")
        Need.JUEGO -> listOf("¿Jugamos al escondite?", "¿Echamos una partidita?", "¡Me aburro! ¿Jugamos?")
        Need.CARINO -> listOf("¿Me das mimos?", "Quiero mimitos…", "¿Un abracito?")
        Need.SUENO -> listOf("Tengo sueñito… ¿me acuestas?", "Se me cierran los ojitos…")
    }.random()
    /** Duerme solo: de las 00:00 hasta que amanece, o mientras se carga. Dos toques lo despiertan media hora. */
    private var wakeUntilMs = 0L
    private fun asleep() = (charging || hourNow < riseNow) && System.currentTimeMillis() > wakeUntilMs
    /** Te pide algo con un bocadillo, sin abrir el menú: los iconos solo salen cuando tú tocas a Eko. */
    private var wishNeed: Need? = null; private var wishUntil = -9f
    private fun ask(n: Need) {
        wishNeed = n; wishUntil = now() + 60f   // si abres el menú en el próximo minuto, lo que quería da saltitos
        say(wishLine(n), 5f)
    }
    /** Habla asomado (bocadillo sobre su cabeza), sin alejarse. */
    private fun say(text: String, dur: Float) { closeSay = text; closeSayUntil = now() + dur; nextHide = max(nextHide, now() + dur + 5f) }

    private fun back() { far = false; askNeed = null; sayUntil = 0f; chatting = false }

    /** Algo que contarte según cómo está, tus pasos, el tiempo o la hora. */
    private fun chatLine(): String? {
        val out = ArrayList<String>()
        val n = s
        out += listOf("Qué bien me lo paso contigo", "¡Hoy estoy de maravilla!")
        // pasos
        val st = Steps.read(ctx)
        if (st.today > 0) out += "Llevamos ${Steps.fmt(st.today)} pasos hoy"
        val left = st.goal - st.today
        if (left in 1..1500) out += "¡Ya casi! Nos faltan ${Steps.fmt(left)} pasos"
        else if (left > 0 && hourNow >= 12f) out += "Nos faltan ${Steps.fmt(left)} pasos para la meta"
        if (st.today >= st.goal) out += "¡Hoy ya hemos cumplido la meta!"
        if (st.streak >= 2) out += "Llevamos ${st.streak} días seguidos caminando"
        if (st.today < 500 && hourNow in 11f..20f) out += "¿Salimos a dar una vuelta?"
        // tiempo y hora
        val wx = Weather.read(ctx)
        if (wx.known) {
            out += "Hace ${wx.temp.toInt()} grados fuera"
            if (rainy) out += "Está lloviendo… mejor quedarnos aquí"
            if (wx.sky == Weather.Sky.CLEAR && hourNow in 10f..18f) out += "¡Qué sol hace hoy!"
            if (wx.sky == Weather.Sky.SNOW) out += "¡Está nevando! Quiero atrapar un copo…"
            if (hourNow in 13.5f..15.5f) out += "Me suenan las tripas… ¿ya es hora de comer?"
            if (hourNow in 17f..19.5f) out += "Esta hora es de algo calentito, ¿no?"
            if (hourNow >= 22f) out += "Se me cierran los ojitos…"
            if (wx.temp < 9f) out += "Brrr, qué frío"
        }
        if (hourNow < riseNow + 2f) out += "¡Buenos días!"
        if (hourNow >= 22f) out += "Ya es tarde… ¿a dormir?"
        // un recuerdo vuestro
        Memory.recall(ctx)?.let { out += it }
        val pick = out.filter { it != lastChat }.randomOrNull() ?: return null
        lastChat = pick
        return pick
    }

    private fun chat() {
        if (asleep() || far) return
        val l = chatLine() ?: return
        say(l, 4.5f)
    }

    // ---------- toques ----------
    override fun onTapEvent(tapType: Int, tapEvent: TapEvent, complicationSlot: ComplicationSlot?) {
        if (tapType != TapType.UP) return
        val x = tapEvent.xPos / u; val y = tapEvent.yPos / u
        Quiet.interactUntil = System.currentTimeMillis() + 15_000L
        lastTouch = now()
        // sin permisos todavía: abre la pantallita que los pide (una vez por encendido de la esfera)
        if (!permAsked && PermActivity.wanted().any { ctx.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }) {
            permAsked = true; runCatching { ctx.startActivity(Intent(ctx, PermActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }; return
        }
        if (gameOn) { gameTap(x, y); return }
        if (closetOpen) { closetTap(x, y); return }
        if (galleryOpen) {   // galería: cada toque pasa de página; tras la última, se cierra
            galleryPage++; galleryAt = now(); if (galleryPage >= (Treasures.all.size + 8) / 9) galleryOpen = false
            Buzz.tick(ctx); return
        }
        if (giftPhase == 1) { if (now() - giftAt > .6f) openGift(); return }
        if (giftPhase == 2) { if (now() - openAt > .9f) giftDone(); return }
        if (doing != 0) { if (now() < noticeAt) noticeAt = now(); return }   // estaba a sus cosas: te ve y te saluda
        if (!far && !hidden && y >= 200f && !asleep()) {
            val t = now()
            pokes.addLast(t); while (pokes.isNotEmpty() && t - pokes.first() > 3f) pokes.removeFirst()
            if (pokes.size >= 6) {   // demasiados toquecitos seguidos: se enfada un poco
                pokes.clear(); grumpyUntil = t + 3.5f
                say(listOf("¡Ya vale, que me desgastas!", "¡Eh! Un poco de respeto…", "¡Para, que me mareo!").random(), 3.5f); Buzz.tick(ctx); return
            }
            // guiño si le tocas un ojo, se sonroja si le tocas la mejilla
            if (hypot(x - 183f, y - 424f) < 24f) { winkL = t + .45f; Buzz.tick(ctx); return }
            if (hypot(x - 283f, y - 424f) < 24f) { winkR = t + .45f; Buzz.tick(ctx); return }
            if (y > 400f && abs(abs(x - 233f) - 72f) < 34f) { blushUntil = t + 2.2f; Voice.giggle(ctx); Buzz.tick(ctx); return }
        }
        if (!far) {
            if (hidden) { hidden = false; hello = now(); nextHide = now() + 30f + Random.nextFloat() * 30f; Buzz.tick(ctx); return }
            if (y < 200f) { galleryOpen = true; galleryPage = 0; galleryAt = now(); Buzz.tick(ctx); return }   // tocar la hora: tus tesoros
            if (y < 360f && !asleep()) { squishAt = now(); Voice.giggle(ctx); Buzz.tick(ctx); return }   // tocarle la frente: se aplasta y se ríe
            if (asleep()) {
                // dormido: un toque y murmura; otro toque enseguida y se despierta
                val t = now()
                if (t - wakeTapAt < 3f) {
                    wakeUntilMs = System.currentTimeMillis() + 30 * 60_000L; wakeTapAt = -9f   // despierto media hora
                    hello = t + .6f; yawnAt = t; closeSay = Lines.wake(); closeSayUntil = t + 3.5f
                    Voice.yawn(ctx); Buzz.tick(ctx)
                } else { wakeTapAt = t; closeSay = "Zzz… (toca otra vez para despertarlo)"; closeSayUntil = t + 3f }
                return
            }
            far = true; askNeed = if (now() < wishUntil) wishNeed else null; askUntil = now() + 12f   // tocar a Eko: abre el menú
            askLine = askNeed?.let { wishLine(it) } ?: ""
            Buzz.tick(ctx); return
        }
        // lejos: botones a los lados y Eko en el centro
        when {
            chatting -> back()                                        // charlando: un toque y vuelve a asomarse
            menuPos.any { hypot(x - it.second[0], y - it.second[1]) < 38f } ->
                act(menuPos.first { hypot(x - it.second[0], y - it.second[1]) < 38f }.first)
            y > 200f && abs(x - 233f) < 120f -> back()                // tocar a Eko lejos: vuelve a asomarse
            else -> back()
        }
    }

    // ---------- escondite ----------
    private var gameOn = false; private var round = 0; private var caught = 0
    private var peekAt = 0f; private var peekLen = 1.8f; private var gameAngle = 0f; private var roundDone = false; private var caughtAt = -9f
    private fun startGame() {
        val t = now(); back(); hidden = false; gameOn = true; round = 0; caught = 0
        closeSay = "¡Al escondite! Búscame…"; closeSayUntil = t + 1.6f
        nextRound(t + 1.6f); Buzz.tick(ctx)
    }
    private fun nextRound(from: Float) {
        round++; roundDone = false; caughtAt = -9f
        val sides = listOf(0f, 90f, 180f, -90f).filter { it != gameAngle }
        gameAngle = sides.random()
        peekAt = from + .6f + Random.nextFloat() * .9f
        peekLen = when (round) { 1 -> 1.9f; 2 -> 1.5f; else -> 1.15f }
    }
    /** Cuánto asoma (0 escondido, 1 asomado del todo). Si lo pillas, se esconde rapidito. */
    private fun peekAmt(t: Float): Float {
        if (caughtAt > 0f) return (1f - (t - caughtAt) / .35f).coerceIn(0f, 1f)
        val p = t - peekAt
        if (p < 0f || p > peekLen) return 0f
        val up = (p / .25f).coerceAtMost(1f); val down = ((peekLen - p) / .25f).coerceAtMost(1f)
        return min(up, down)
    }
    private fun gameTick(t: Float) {
        if (!gameOn) return
        val over = if (caughtAt > 0f) t - caughtAt > .5f else t - peekAt > peekLen + .2f
        if (!over || roundDone) return
        roundDone = true
        if (round < 3) nextRound(t)
        else {
            gameOn = false; gameAngle = 0f; hello = t
            s = Needs.give(ctx, Need.JUEGO, 10f + caught * 8f); Memory.record(ctx, "play")
            closeSay = when (caught) { 3 -> "¡3 de 3! ¡Eres un crack!"; 0 -> "¡Jaja, no me has visto ni una vez!"; else -> "¡Me has pillado $caught de 3!" }
            closeSayUntil = t + 3.5f; Voice.say(ctx, closeSay, Voice.Mood.HAPPY); Buzz.thanks(ctx)
        }
    }
    private fun gameTap(x: Float, y: Float) {
        val t = now(); if (caughtAt > 0f || peekAmt(t) < .3f) return
        val hit = when (gameAngle) { 0f -> y > 290f; 180f -> y < 176f; 90f -> x < 176f; else -> x > 290f }
        if (hit) { caught++; caughtAt = t; squishAt = t; Voice.giggle(ctx); Buzz.tick(ctx) }
    }

    private fun act(n: Need) {
        Pulse.clear(ctx)
        when (n) {
            Need.HAMBRE -> { s = Needs.give(ctx, Need.HAMBRE, 30f); Memory.record(ctx, "fed"); Voice.nom(ctx) }
            Need.CARINO -> { s = Needs.give(ctx, Need.CARINO, 15f); Memory.record(ctx, "pet"); Voice.giggle(ctx) }
            Need.SUENO -> { back(); refreshOwned(); closetOpen = true; closetPage = 0; closetAt = now(); Buzz.tick(ctx); return }   // el armario
            Need.JUEGO -> { startGame(); return }
        }
        Buzz.thanks(ctx)
        val t = now()
        when (n) { Need.HAMBRE -> eatAt = t; Need.CARINO -> petAt = t; else -> {} }
        // no se aleja: vuelve a asomarse y sube un poco más para que se vea cómo come o recibe mimos
        back(); riseUntil = t + 3.6f
        closeSay = if (n == Need.HAMBRE) "Ñam, ñam…" else Lines.thanks(n); closeSayUntil = t + 4.2f
        EkoTile.refresh(ctx)
    }


    // ---------- cielo (como en el valle: el sol recorre el cielo y las nubes pasan) ----------
    private val SUNRISE = floatArrayOf(8.4f, 8f, 7.4f, 7.7f, 7f, 6.8f, 7f, 7.5f, 7.9f, 8.3f, 7.8f, 8.2f)
    private val SUNSET = floatArrayOf(18f, 18.7f, 19.3f, 20.9f, 21.4f, 21.8f, 21.8f, 21.3f, 20.5f, 19.7f, 18.1f, 17.9f)
    private val sky = Paint()
    private var skyKey = -1f
    private val clouds = arrayOf(floatArrayOf(-15f, 85f, 150f, 7f), floatArrayOf(320f, 140f, 118f, 10f), floatArrayOf(150f, 30f, 100f, 5f))
    private val stars = List(55) { floatArrayOf(Random.nextFloat() * 466f, Random.nextFloat() * 300f, .6f + Random.nextFloat() * 1.4f, Random.nextFloat() * 6f) }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowP = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.SCREEN }

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(sh: Int) = (((a shr sh) and 255) + (((b shr sh) and 255) - ((a shr sh) and 255)) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun drawSky(c: Canvas, dt: Float, t: Float, z: ZonedDateTime) {
        val m = z.monthValue - 1
        val hr = z.hour + z.minute / 60f
        val rise = SUNRISE[m]; val set = SUNSET[m]
        hourNow = hr; riseNow = rise
        val night = when {
            hr < rise - .5f || hr > set + 1f -> 1f
            hr < rise + .5f -> 1f - (hr - (rise - .5f))
            hr > set -> hr - set
            else -> 0f
        }.coerceIn(0f, 1f)
        val dusk = (1f - abs(night - .5f) * 2f).coerceIn(0f, 1f)
        val wx = Weather.read(ctx); wxNow = wx; nightNow = night
        rainy = wx.sky == Weather.Sky.RAIN || wx.sky == Weather.Sky.STORM
        snowy = wx.sky == Weather.Sky.SNOW
        chilly = wx.known && wx.temp < 9f
        val gloom = when (wx.sky) { Weather.Sky.OVERCAST, Weather.Sky.FOG -> .35f; Weather.Sky.RAIN, Weather.Sky.SNOW -> .5f; Weather.Sky.STORM -> .65f; else -> 0f }
        val key = night + dusk * 3f + gloom * 7f
        if (abs(key - skyKey) > .004f) {
            skyKey = key
            var top = mix(mix(0x96C4E8, 0xA4AEBC, gloom), 0x282E5C, night); var bot = mix(mix(0xFADEC8, 0xCACCD2, gloom), 0x7A628C, night)
            bot = mix(bot, 0xF5AA82, dusk * .6f); top = mix(top, 0x6C78B4, dusk * .35f)
            sky.shader = LinearGradient(0f, 0f, 0f, h, top, bot, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w, h, sky)
        if (night > 0f) for (st in stars) {
            dot.color = 0xFFFFFAE6.toInt(); dot.alpha = (night * (150 + 100 * sin(t * 1.3f + st[3]))).toInt().coerceIn(0, 255)
            c.drawCircle(X(st[0]), X(st[1]), X(st[2]), dot)
        }
        // sol grande que recorre el cielo de izquierda a derecha según la hora
        if (night < 1f) {
            val p = ((hr - rise) / (set - rise)).coerceIn(0f, 1f)
            // arco bajo: sale por la izquierda, a mediodía pasa medio escondido tras la cabeza de Eko y se pone por la derecha
            val cx = 75f + p * 316f; val cy = 262f - sin(PI.toFloat() * p) * 122f
            sunX = cx
            glow(c, cx, cy, 175f, 0xFFECAA, (1 - night) * (1 - gloom) * .47f)
            img.alpha = ((1 - night) * (1 - gloom * 1.3f).coerceIn(0f, 1f) * 255).toInt()
            put(c, bSun, cx - 110f, cy - 110f, 220f)
        }
        if (night > 0f) {
            val nl = 24f - (set - rise)
            val p = (((hr - set + 24f) % 24f) / nl).coerceIn(0f, 1f)
            val cx = 75f + p * 316f; val cy = 262f - sin(PI.toFloat() * p) * 122f
            glow(c, cx, cy, 130f, 0xFFF0C8, night * .3f)
            img.alpha = (night * 255).toInt(); put(c, bMoon, cx - 75f, cy - 82f, 150f)
        }
        img.alpha = 255
        val n = when (wx.sky) { Weather.Sky.CLEAR -> 1; Weather.Sky.CLOUDS -> 2; else -> 3 }
        for ((i, cl) in clouds.withIndex()) {
            if (i >= n) break
            cl[0] += cl[3] * dt
            if (cl[0] > 480f) cl[0] = -cl[2]
            img.alpha = ((1f - night * .55f) * 255).toInt()
            put(c, bCloud, cl[0], cl[1], cl[2])
        }
        img.alpha = 255
    }

    private fun put(c: Canvas, b: Bitmap, x: Float, y: Float, wr: Float) {
        dst.set(X(x), X(y), X(x + wr), X(y + wr * b.height / b.width)); c.drawBitmap(b, null, dst, img)
    }
    private fun glow(c: Canvas, x: Float, y: Float, r: Float, rgb: Int, a: Float) {
        if (a <= .01f) return
        val col = ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or rgb
        glowP.shader = RadialGradient(X(x), X(y), X(r), intArrayOf(col, col and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        c.drawCircle(X(x), X(y), X(r), glowP)
    }

    // ---------- hora ----------
    private val timeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, 700, false)
        setShadowLayer(6f, 0f, 2f, 0x33000000)
    }
    private val dateP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); letterSpacing = .06f
        setShadowLayer(4f, 0f, 1f, 0x33000000)
    }
    private val dateFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale("es", "ES"))

    // ---------- hora y fecha de plastilina (letras de Aitor) ----------
    private val clayG = HashMap<Char, Bitmap>().apply {
        for (ch in "0123456789ABCDEFGIJLMNOPRSTUVY") put(ch, art("clay/$ch.webp"))
        put(':', art("clay/colon.webp")); put('°', art("clay/deg.webp")); put('%', art("clay/pct.webp"))
    }
    // sombras suaves ya calculadas (en el lienzo de la esfera las sombras de imágenes no van)
    private val clayS = HashMap<Char, Pair<Bitmap, IntArray>>().apply {
        val bp = Paint().apply { maskFilter = android.graphics.BlurMaskFilter(9f, android.graphics.BlurMaskFilter.Blur.NORMAL) }
        for ((ch, b) in clayG) { val off = IntArray(2); put(ch, b.extractAlpha(bp, off) to off) }
    }
    private val clayP = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val clayShadowP = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = 0x73281E3C }
    private fun tintOf(r: Float, g: Float, b: Float) = android.graphics.ColorMatrixColorFilter(floatArrayOf(r, 0f, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, 0f, b, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
    private val peach = tintOf(.98f, .63f, .56f)          // rosa melocotón de las mejillas
    private val peachLight = tintOf(1f, .8f, .74f)        // más claro para que se lea sobre el gorro rojo
    private val days = arrayOf("LUN", "MAR", "MIE", "JUE", "VIE", "SAB", "DOM")
    private val months = arrayOf("ENE", "FEB", "MAR", "ABR", "MAY", "JUN", "JUL", "AGO", "SEP", "OCT", "NOV", "DIC")
    private fun clayH(ch: Char, h: Float) = when { ch == ':' -> h * .62f; ch == '°' -> h * .45f; ch == '%' -> h * .85f; ch.isLetter() -> h * .85f; else -> h }
    private fun clayW(ch: Char, h: Float): Float { val b = clayG[ch] ?: return h * .6f; return b.width * clayH(ch, h) / b.height }
    /** Escribe un texto con las letras de plastilina, centrado en x, con la parte de arriba en top. [tint] = índices a colorear. */
    private fun drawClay(c: Canvas, text: String, top: Float, h: Float, alpha: Float, tint: IntRange? = null, tintF: android.graphics.ColorFilter? = null) {
        val gap = h * .03f; val space = h * .3f
        var wsum = 0f; for (ch in text) wsum += if (ch == ' ') space else clayW(ch, h) + gap
        var x = X(233f) - wsum / 2
        clayP.alpha = (alpha * 255).toInt(); clayShadowP.alpha = (alpha * 115).toInt()
        for ((i, ch) in text.withIndex()) {
            if (ch == ' ') { x += space; continue }
            val b = clayG[ch]
            val gh = clayH(ch, h); val gw = clayW(ch, h); val y = if (ch == '°') top else top + (h - gh) / 2
            if (b == null) {   // letra que aún no tengo en plastilina: la escribo normal
                dateP.textSize = gh * 1.15f; dateP.color = 0xFFF5EDE4.toInt(); dateP.alpha = clayP.alpha
                dateP.textAlign = Paint.Align.LEFT; c.drawText(ch.toString(), x, y + gh, dateP); dateP.textAlign = Paint.Align.CENTER
            } else {
                val sc = gh / b.height
                clayS[ch]?.let { (sb, off) -> dst.set(x + off[0] * sc, y + off[1] * sc + X(3f), x + (off[0] + sb.width) * sc, y + (off[1] + sb.height) * sc + X(3f)); c.drawBitmap(sb, null, dst, clayShadowP) }
                clayP.colorFilter = if (tint != null && i in tint) tintF else null
                dst.set(x, y, x + gw, y + gh); c.drawBitmap(b, null, dst, clayP)
                clayP.colorFilter = null
            }
            x += gw + gap
        }
    }

    private val dimF = android.graphics.LightingColorFilter(0x8C8C8C, 0)
    private val bStep = art("clay/step.webp"); private val bBatt = art("clay/battery.webp")
    private val bDrop = art("clay/drop.webp"); private val bSnow = art("clay/snow.webp")
    private val battFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val battShine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF }
    /** Ancho que ocupa un trozo de texto de plastilina. */
    private fun clayWidth(t: String, h: Float): Float { var w = 0f; for (ch in t) w += clayW(ch, h) + h * .06f; return w }
    private fun iconAt(c: Canvas, b: Bitmap, x: Float, top: Float, h: Float, ih: Float): Float {
        val w = b.width * ih / b.height; dst.set(x, top + (h - ih) / 2, x + w, top + (h + ih) / 2); c.drawBitmap(b, null, dst, clayP); return w
    }
    /** Línea de abajo: tiempo y grados · pasos · batería, todo en plastilina. */
    private fun drawInfo(c: Canvas, top: Float, h: Float, alpha: Float) {
        val wx = wxNow
        val wIcon: Bitmap? = when {
            wx == null || !wx.known -> null
            wx.sky == Weather.Sky.RAIN || wx.sky == Weather.Sky.STORM -> bDrop
            wx.sky == Weather.Sky.SNOW -> bSnow
            wx.sky == Weather.Sky.CLEAR -> if (nightNow > .5f) bMoon else bSun
            else -> bCloud
        }
        val temp = if (wx != null && wx.known) "${Math.round(wx.temp)}°" else ""
        val steps = stepsToday.toString(); val batt = "$battPct%"
        val ih = h * 1.25f; val gap = h * .7f; val sp = h * .12f
        fun iw(b: Bitmap, hh: Float) = b.width * hh / b.height
        var total = 0f
        if (wIcon != null) total += iw(wIcon, ih) + sp + clayWidth(temp, h) + gap
        total += iw(bStep, ih) + sp + clayWidth(steps, h) + gap
        total += iw(bBatt, h * .95f) + sp + clayWidth(batt, h)
        var x = X(233f) - total / 2
        clayP.alpha = (alpha * 255).toInt(); clayShadowP.alpha = (alpha * 100).toInt()
        fun txt(t: String) { var w = 0f; for (ch in t) w += clayW(ch, h) + h * .06f; drawClayAt(c, t, x, top, h); x += w }
        if (wIcon != null) { x += iconAt(c, wIcon, x, top, h, ih) + sp; txt(temp); x += gap }
        x += iconAt(c, bStep, x, top, h, ih) + sp; txt(steps); x += gap
        // la pila: se rellena según la carga, verde si va bien y rosa si queda poca
        val bh = h * .95f; val bw = iw(bBatt, bh); val by = top + (h - bh) / 2
        dst.set(x, by, x + bw, by + bh); c.drawBitmap(bBatt, null, dst, clayP)
        val fx0 = x + bw * .13f; val fx1 = x + bw * .79f; val fy0 = by + bh * .26f; val fy1 = by + bh * .72f
        val fx = fx0 + (fx1 - fx0) * (battPct / 100f).coerceIn(.06f, 1f)
        battFill.color = if (battPct > 25) 0xFF96D796.toInt() else 0xFFF2907E.toInt(); battFill.alpha = clayP.alpha
        c.drawRoundRect(fx0, fy0, fx, fy1, (fy1 - fy0) / 2, (fy1 - fy0) / 2, battFill)
        battShine.alpha = (alpha * 85).toInt(); c.drawRoundRect(fx0 + bh * .06f, fy0 + bh * .05f, max(fx0 + bh * .08f, fx - bh * .06f), fy0 + bh * .16f, bh * .05f, bh * .05f, battShine)
        x += bw + sp; txt(batt)
    }
    /** Como drawClay pero empezando en x (sin centrar). */
    private fun drawClayAt(c: Canvas, text: String, x0: Float, top: Float, h: Float) {
        var x = x0
        for (ch in text) {
            val b = clayG[ch] ?: continue
            val gh = clayH(ch, h); val gw = clayW(ch, h); val y = if (ch == '°') top else top + (h - gh) / 2
            val sc = gh / b.height
            clayS[ch]?.let { (sb, off) -> dst.set(x + off[0] * sc, y + off[1] * sc + X(2f), x + (off[0] + sb.width) * sc, y + (off[1] + sb.height) * sc + X(2f)); c.drawBitmap(sb, null, dst, clayShadowP) }
            dst.set(x, y, x + gw, y + gh); c.drawBitmap(b, null, dst, clayP)
            x += gw + h * .06f
        }
    }

    private var textCache: Bitmap? = null; private var textKey = ""; private val textP = Paint(Paint.FILTER_BITMAP_FLAG)
    private fun drawTimeLive(c: Canvas, z: ZonedDateTime, tt: String, big: Float, center: Float) {
        val h = X(54f + 28f * big)
        val top = X(40f + 10f * big + 122f * center)
        drawClay(c, tt, top, h, 1f)
        if (big > .05f) {
            val d = String.format(Locale.US, "%s %d %s", days[z.dayOfWeek.value - 1], z.dayOfMonth, months[z.monthValue - 1])
            val xmas = monthNow == 12 || (monthNow == 1 && dayNow <= 6)
            drawClay(c, d, top + h + X(12f), X(32f), big, 4 until 4 + z.dayOfMonth.toString().length, if (xmas) peachLight else peach)
            drawInfo(c, top + h + X(56f), X(24f), big)
        }
    }

    private fun drawTime(c: Canvas, z: ZonedDateTime, ambient: Boolean, center: Float) {
        val tt = String.format(Locale.US, "%02d:%02d", z.hour, z.minute)
        val big = 1f - farT
        if (!ambient && (farT < .001f || farT > .999f) && (center < .001f || center > .999f)) {
            // en reposo: la hora, la fecha y la línea de info se pintan una vez en una imagen y se reutilizan
            val key = "$tt|${z.dayOfYear}|$stepsToday|$battPct|${wxNow?.temp}|${wxNow?.sky}|${nightNow > .5f}|${farT > .5f}|${center > .5f}|$w"
            if (key != textKey || textCache == null) {
                val bm = textCache?.takeIf { it.width == w.toInt() && it.height == h.toInt() } ?: Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
                bm.eraseColor(Color.TRANSPARENT)
                drawTimeLive(Canvas(bm), z, tt, if (farT > .5f) 0f else 1f, if (center > .5f) 1f else 0f)
                textCache = bm; textKey = key
            }
            textP.alpha = if (gameOn) 90 else 255
            c.drawBitmap(textCache!!, 0f, 0f, textP)
            return
        }
        if (!ambient) { drawTimeLive(c, z, tt, big, center); return }
        // siempre encendida: la misma hora de plastilina, apagadita y sin sombras
        run {
            val h = X(82f); val top = X(50f)
            clayP.colorFilter = dimF; val keep = clayShadowP.color; clayShadowP.color = 0
            drawClay(c, tt, top, h, 1f, 0 until tt.length, dimF)
            val d = String.format(Locale.US, "%s %d %s", days[z.dayOfWeek.value - 1], z.dayOfMonth, months[z.monthValue - 1])
            drawClay(c, d, top + h + X(12f), X(32f), 1f, 0 until d.length, dimF)
            clayP.colorFilter = null; clayShadowP.color = keep
            return
        }
        timeP.textSize = X(62f + 42f * big)
        timeP.color = if (ambient) 0xFFC8C8CD.toInt() else Color.WHITE
        // sombra suave para que se lea aunque pase por encima del gorro o de la cabeza
        if (ambient) { timeP.clearShadowLayer(); dateP.clearShadowLayer() }
        else { timeP.setShadowLayer(X(6f), 0f, X(3f), 0x8C281E3C.toInt()); dateP.setShadowLayer(X(4f), 0f, X(2f), 0xA0281E3C.toInt()) }
        c.drawText(tt, X(233f), X(81f + 31f * big + (268f - 112f) * center), timeP)
        if (big > .05f) {
            dateP.textSize = X(22f); dateP.alpha = (big * 255).toInt()
            dateP.color = if (ambient) 0xFF78787F.toInt() else Color.WHITE; dateP.alpha = (big * 255).toInt()
            c.drawText(dateFmt.format(z).replace(".", "").uppercase(Locale("es", "ES")), X(233f), X(181f + (310f - 181f) * center), dateP)
        }
    }

    // ---------- Eko (las mismas formas del PC) ----------
    private fun clay(l: Float, t: Float, bw: Float, bh: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(l + bw * .35f, t + bh * .28f, max(bw, bh) * .85f,
            intArrayOf(0xFFFFFAF5.toInt(), 0xFFEFE2D8.toInt(), 0xFFC7B0A2.toInt()), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
    }
    private val headPath = Path().apply {
        moveTo(-100f, 8f); cubicTo(-100f, -80f, -50f, -104f, 0f, -104f); cubicTo(50f, -104f, 100f, -80f, 100f, 8f)
        cubicTo(100f, 44f, 70f, 58f, 0f, 58f); cubicTo(-70f, 58f, -100f, 44f, -100f, 8f); close()
    }
    private val headPaint = clay(-100f, -104f, 200f, 162f); private val bodyPaint = clay(-52f, 40f, 104f, 106f)
    private val armL = clay(-74f, 58f, 28f, 68f); private val armR = clay(46f, 58f, 28f, 68f)
    private val hl = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(-42f, -68f, 36f, intArrayOf(0x73FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP) }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1D1614.toInt() }
    private val inkLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1D1614.toInt(); style = Paint.Style.STROKE; strokeWidth = 2.8f; strokeCap = Paint.Cap.ROUND }
    private val mouthLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A2520.toInt(); style = Paint.Style.STROKE; strokeWidth = 2.7f; strokeCap = Paint.Cap.ROUND }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt() }
    private val blushL = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(-12f, 17f, 13f, intArrayOf(0xFFF2907E.toInt(), 0x00F2907E), null, Shader.TileMode.CLAMP) }
    private val blushR = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(12f, 17f, 13f, intArrayOf(0xFFF2907E.toInt(), 0x00F2907E), null, Shader.TileMode.CLAMP) }
    private val eyeHappy = Path().apply { moveTo(-7f, 2f); quadTo(0f, -7f, 7f, 2f) }
    private val eyeClosed = Path().apply { moveTo(-7f, 0f); quadTo(0f, 5f, 7f, 0f) }
    private val eyeHalf = Path().apply { moveTo(-6.8f, -.6f); arcTo(-6.8f, -7.4f, 6.8f, 6.2f, 180f, -180f, false); close() }
    private val handPaint = clay(-14f, -34f, 28f, 68f)
    private val imgDim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { colorFilter = android.graphics.LightingColorFilter(0x3A3A3A, 0) }
    /** Gorro (mismas medidas que en la app, siempre bien encajado en la cabeza). */
    private fun drawHat(c: Canvas, hat: Bitmap?, p: Paint) {
        when (hat) {
            null -> {}
            bParty -> { c.save(); c.translate(36f, -86f); c.rotate(18f); dst.set(-50f, -127f, 50f, 0f); c.drawBitmap(hat, null, dst, p); c.restore() }
            bNightcap -> { dst.set(-104f, -216f, 168f, -21f); c.drawBitmap(hat, null, dst, p) }
            bPumpkin -> { dst.set(-107f, -211f, 107f, -30f); c.drawBitmap(hat, null, dst, p) }
            bCrown -> { c.save(); c.translate(4f, -86f); c.rotate(7f); dst.set(-86f, -117f, 86f, 3f); c.drawBitmap(hat, null, dst, p); c.restore() }
            bElf -> { dst.set(-104f, -199f, 148f, -31f); c.drawBitmap(hat, null, dst, p) }
            bFlowers -> { dst.set(-100f, -138f, 100f, -50f); c.drawBitmap(hat, null, dst, p) }
            bStraw -> { dst.set(-135f, -178f, 135f, -44f); c.drawBitmap(hat, null, dst, p) }
            bWitch -> { dst.set(-136f, -256f, 143f, -53f); c.drawBitmap(hat, null, dst, p) }
            bAntler -> for (side in listOf(-1f, 1f)) {   // dos cuernos, uno a cada lado
                c.save(); c.translate(46f * side, -82f); c.rotate(18f * side); if (side < 0) c.scale(-1f, 1f)
                dst.set(-25f, -96f, 26f, 0f); c.drawBitmap(hat, null, dst, p); c.restore()
            }
            else -> { dst.set(-104f, -207f, 164f, -28f); c.drawBitmap(hat, null, dst, p) }
        }
    }
    private val headDim = clay(-100f, -104f, 200f, 162f).apply { colorFilter = android.graphics.LightingColorFilter(0x3A3A3A, 0) }
    private val inkDim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF101010.toInt(); style = Paint.Style.STROKE; strokeWidth = 3f; strokeCap = Paint.Cap.ROUND }
    private val bNote = art("fx-note.webp")
    private val bSanta = art("hat-santa.webp"); private val bPumpkin = art("hat-pumpkin.webp"); private val bParty = art("hat-party.webp")
    private val bNightcap = art("nightcap.webp"); private val bGlasses = art("glasses.webp")
    private val bMug = art("mug.webp"); private val bBook = art("book.webp"); private val bPopcorn = art("popcorn.webp")
    private val hipP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, 700, false); setShadowLayer(4f, 0f, 2f, 0x80281E3C.toInt()) }
    private val birthday get() = monthNow == 1 && dayNow == 24
    /** Gorro del día: dormido → gorro de dormir; si no, el de la fecha (cumple, Navidad, Halloween). */
    // ---------- armario: los complementos especiales que has encontrado ----------
    private val bElf = art("hat-elf.webp"); private val bWitch = art("hat-witch.webp"); private val bAntler = art("hat-antler.webp")
    private val bFlowers = art("t/corona_flores.webp"); private val bStraw = art("t/sombrero_paja.webp"); private val bSunGlasses = art("t/gafas_sol.webp")
    private val bNose = art("nose.webp")
    private val bScarf = art("scarf.webp"); private val bBowtie = art("bowtie.webp"); private val bCape = art("cape-vampire.webp")
    private var wear = ""   // "" = automático según el día; "nada" = sin nada; si no, el id del complemento
    private var ownedSet = emptySet<String>()
    private fun refreshOwned() { ownedSet = runCatching { Treasures.owned(ctx).toSet() }.getOrDefault(emptySet()) }
    private var closetOpen = false; private var closetAt = -99f; private var closetPage = 0
    private val closetBmps = HashMap<String, Bitmap>()
    private fun closetBmp(f: String) = closetBmps.getOrPut(f) { art(f) }
    /** Lo que lleva puesto ahora: lo que elegiste o, en automático, el de la fecha si ya lo tienes. */
    private fun current(): String = when {
        wear == "nada" -> ""
        wear.isNotEmpty() -> wear
        birthday && "cumple" in ownedSet -> "cumple"
        // fiestas: se pone lo de la fiesta que tengas (Papá Noel, duende o reno; calabaza o bruja)
        (monthNow == 12 || (monthNow == 1 && dayNow <= 6)) && listOf("santa", "duende", "reno").any { it in ownedSet } -> listOf("santa", "duende", "reno").first { it in ownedSet }
        ((monthNow == 10 && dayNow >= 25) || (monthNow == 11 && dayNow == 1)) && listOf("calabaza", "bruja").any { it in ownedSet } -> listOf("calabaza", "bruja").first { it in ownedSet }
        crownOn -> "corona"
        else -> ""
    }
    private fun hatFor(dozing: Boolean): Bitmap? = if (dozing) bNightcap else when (current()) {
        "santa" -> bSanta; "calabaza" -> bPumpkin; "duende" -> bElf; "corona" -> bCrown; "bruja" -> bWitch
        "reno" -> bAntler; "cumple" -> bParty; "corona_flores" -> bFlowers; "sombrero_paja" -> bStraw; else -> null
    }
    private val sunGlassesR = android.graphics.RectF(-64f, -3f, 64f, 44f); private val readGlassesR = android.graphics.RectF(-62f, -5f, 62f, 44.6f)
    /** Gafas: las de sol si las elegiste; las de leer si las elegiste o, si las tienes, a veces por gusto. */
    private fun drawGlasses(c: Canvas, t: Float, p: Paint) {
        when {
            current() == "gafas_sol" -> c.drawBitmap(bSunGlasses, null, sunGlassesR, p)
            current() == "gafas" || (t < glassesUntil && "gafas" in ownedSet) -> c.drawBitmap(bGlasses, null, readGlassesR, p)
        }
    }
    /** Lo que va en el cuello (bufanda, pajarita). */
    private fun drawNeck(c: Canvas, p: Paint) {
        if (current() == "reno") { dst.set(-11.5f, 25f, 11.5f, 47.7f); c.drawBitmap(bNose, null, dst, p) }   // la nariz roja del reno
        when (current()) {
            "bufanda" -> { dst.set(-49f, 10f, 51f, 135f); c.drawBitmap(bScarf, null, dst, p) }
            "pajarita" -> { dst.set(-28f, 42f, 28f, 72.8f); c.drawBitmap(bBowtie, null, dst, p) }
        }
    }
    // confeti del cumpleaños: x, y, velocidad, giro, color
    private val confCols = intArrayOf(0xFFF2907E.toInt(), 0xFFFFD25A.toInt(), 0xFF78BEF0.toInt(), 0xFF96D796.toInt(), 0xFFC896E6.toInt())
    private val confetti = List(32) { floatArrayOf(Random.nextFloat() * 466f, Random.nextFloat() * 466f, 40f + Random.nextFloat() * 50f, Random.nextFloat() * 6f, Random.nextInt(5).toFloat()) }
    private val confP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val puff = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF4F6FA.toInt() }
    private val drop = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x70DCEAF6; strokeCap = Paint.Cap.ROUND }
    private val dropHl = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt() }
    private val drops = List(14) { floatArrayOf(Random.nextFloat() * 466f, Random.nextFloat() * 466f, 10f + Random.nextFloat() * 16f, 8f + Random.nextFloat() * 18f) }
    private val mSmile = Path().apply { moveTo(-9.6f, 37.6f); cubicTo(-7.5f, 46.9f, 7.5f, 46.9f, 9.6f, 37.6f) }
    private val mWavy = Path().apply { moveTo(-11.25f, 41.5f); quadTo(-8.4f, 37.3f, -5.6f, 41.5f); quadTo(-2.8f, 45.7f, 0f, 41.5f); quadTo(2.8f, 37.3f, 5.6f, 41.5f); quadTo(8.4f, 45.7f, 11.25f, 41.5f) }
    private val mFrown = Path().apply { moveTo(-9.3f, 45.1f); cubicTo(-7.2f, 36.4f, 7.2f, 36.4f, 9.3f, 45.1f) }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF96969E.toInt(); style = Paint.Style.STROKE; strokeWidth = 2.5f }

    /** Dibuja a Eko con los ojos en (cx, eyesY) de pantalla y la escala dada (px por unidad del SVG). */
    private fun drawEko(c: Canvas, cx: Float, eyesY: Float, k: Float, t: Float, ambient: Boolean, arms: Boolean) {
        val mood = if (asleep()) Needs.Mood.DORMIDO else Needs.Mood.CONTENTO   // siempre contento (o dormido)
        val lateNight = !arms && (hourNow >= 23.5f || hourNow < riseNow - 1f)
        val morning = hourNow >= riseNow - 1f && hourNow < riseNow + 1.5f
        val dozing = mood == Needs.Mood.DORMIDO && !arms
        var eyes = when (mood) { Needs.Mood.CONTENTO -> if (sin(t * .5f) > .3f) 'h' else 'o'; else -> 'o' }
        if (morning && !arms) eyes = 'm'
        if (dozing) eyes = 'c'
        if ((t - hello < 1.2f || t - squishAt < .7f || t < cheerUntil || t - eatAt in .5f..3.4f || t - petAt in 0f..3.4f || t - playAt in 0f..4f) && !dozing) eyes = 'h'
        if (t - sneezeAt in 0f..0.5f) eyes = 'c'
        val dp = doing != 0 && t < noticeAt                                  // está a sus cosas (aún no te ha visto)
        if (dp) eyes = when (doing) { 1 -> 'h'; 6 -> 'c'; else -> 'o' }
        if (eyes == 'o' && t > nextBlink) { if (t > nextBlink + .13f) nextBlink = t + 2.5f + Random.nextFloat() * 3f else eyes = 'c' }
        if (t > nextLook) {
            // a veces mira el sol o la lluvia, a veces a los lados
            if (rainy && Random.nextFloat() < .5f) { lookX = 0f; lookY = -3f }
            else if (Random.nextFloat() < .35f) { lookX = ((sunX - 233f) / 150f).coerceIn(-1f, 1f) * 2.5f; lookY = -2.5f }
            else { lookX = listOf(-2.5f, 0f, 0f, 2.5f).random(); lookY = 0f }
            nextLook = t + 2f + Random.nextFloat() * 4f
        }
        if (dp) {
            when (doing) {
                2, 3 -> { lookX = 0f; lookY = 3f }
                4 -> { lookX = sin(t * 2.2f) * 1.5f; lookY = -3.5f }
                5 -> { lookX = sin(t * .5f) * 3f; lookY = -3.5f }
            }
            nextLook = t + .5f
        } else if (t < tiltUntil && !arms) {
            // sigue la inclinación del reloj con los ojos
            lookX += ((-gx / 9.8f * 5f).coerceIn(-3.2f, 3.2f) - lookX) * .25f
            lookY += ((gy / 9.8f * 4f).coerceIn(-3f, 3f) - lookY) * .25f
            nextLook = t + 1.5f
        }
        var breath = sin(t * (if (dozing) 1.1f else 2f)) * 3f
        for (i in 0..2) { val d = t - hipAt - i * 1.4f; if (d in 0f..0.22f) breath -= sin(d / .22f * PI.toFloat()) * 12f }   // ¡hip!
        if (walkingYou && !arms) breath = -abs(sin(t * 9f)) * 7f                     // bota al ritmo de tus pasos
        if (t - sneezeAt in 0f..0.5f) breath += sin((t - sneezeAt) * 12f) * 8f          // achís
        if (dozing) breath += 22f                                                       // dormido se hunde un poco
        // botecito doble que se va apagando
        val ht = t - hello
        val helloUp = if (ht in 0f..1.3f) -abs(sin(ht * PI.toFloat() * 2.2f)) * 24f * (1f - ht / 1.3f) else 0f
        c.save()
        c.translate(cx, eyesY + X(breath + helloUp) - 20f * k)
        val pp = t - petAt
        if (pp in 0f..3.2f) c.rotate(sin(pp * 6f) * 7f * (1f - pp / 3.2f), 0f, 130f * k)   // se balancea a gusto con los mimos
        // tocarle la frente: se aplasta como si fuera blandito
        val sq = if (t - squishAt in 0f..0.6f) 1f - sin((t - squishAt) / .6f * PI.toFloat()) * .12f else 1f
        c.scale(k * (1f + (1f - sq) * .6f), k * sq, 0f, 20f * k)
        if (ambient) {
            // siempre encendida: solo la cabeza, apagadita, dormitando
            c.drawPath(headPath, headDim)
            c.save(); c.translate(-32f, 20f); c.drawPath(eyeClosed, inkDim); c.restore()
            c.save(); c.translate(32f, 20f); c.drawPath(eyeClosed, inkDim); c.restore()
            drawGlasses(c, t, imgDim); drawNeck(c, imgDim)
            drawHat(c, hatFor(dozing), imgDim)   // el mismo gorro que con la pantalla encendida, apagadito
            c.restore(); return
        }
        if (arms) {
            // brazos: contento si le has dado algo, gesticula mientras habla, manos a la tripa si tiene hambre
            val thanks = t < sayUntil && askNeed == null && !chatting
            val talking = (askNeed != null && t < askUntil) || chatting
            var aL = if (askNeed == Need.HAMBRE) -28f else 14f
            var aR = if (askNeed == Need.HAMBRE) 28f else -14f
            if (t - playAt in 0f..4f) { aL = 70f + sin(t * 9f) * 12f; aR = -70f - sin(t * 9f + 1f) * 12f }   // jugando a la pelota contigo
            else if (dp) when (doing) {
                1 -> { aL = 14f + sin(t * 1.4f) * 3f; aR = -40f }                                  // taza en la mano
                2, 3 -> { aL = -30f; aR = 30f }                                                    // libro o palomitas delante
                4 -> { aL = 70f + sin(t * 9f) * 12f; aR = -70f - sin(t * 9f + 1f) * 12f }           // jugando con la pelota
                5 -> { aL = 6f; aR = -6f }                                                         // mirando las nubes
                else -> { aL = 150f + sin(t * 3f) * 6f; aR = -150f - sin(t * 3f) * 6f }             // estirándose
            }
            else if (t - eatAt in 0f..3f) { aL = -48f + sin(t * 8f) * 3f; aR = 48f - sin(t * 8f) * 3f }   // sujeta la galleta
            else if (pp in 0f..3.2f) { aL = 60f + sin(t * 6f) * 10f; aR = -60f - sin(t * 6f) * 10f }   // abrazadito
            else if (thanks) { aL = 80f + sin(t * 9f) * 18f; aR = -80f - sin(t * 9f) * 18f }
            else if (talking && askNeed != Need.HAMBRE) { aL += sin(t * 5f) * 14f; aR -= sin(t * 5f + 1.3f) * 14f }
            else { aL += sin(t * 1.4f) * 4f; aR -= sin(t * 1.4f) * 4f }
            // comiendo: los brazos van por delante del cuerpo, sujetando la galleta
            val armsFront = t - eatAt in 0f..3f
            if (!armsFront) {
                c.save(); c.rotate(12f + aL, -52f, 62f); c.drawOval(-74f, 58f, -46f, 126f, armL); c.restore()
                c.save(); c.rotate(-12f + aR, 52f, 62f); c.drawOval(46f, 58f, 74f, 126f, armR); c.restore()
            }
            if (current() == "capa") { dst.set(-110f, 8f, 110f, 172f); c.drawBitmap(bCape, null, dst, img) }   // la capa, por detrás
            c.drawRoundRect(-52f, 40f, 52f, 146f, 46f, 46f, bodyPaint)
            if (armsFront) {
                c.save(); c.rotate(12f + aL, -52f, 62f); c.drawOval(-74f, 58f, -46f, 126f, armL); c.restore()
                c.save(); c.rotate(-12f + aR, 52f, 62f); c.drawOval(46f, 58f, 74f, 126f, armR); c.restore()
            }
            if (dp) when (doing) {
                1 -> {
                    // la taza en la mano derecha, con vapor
                    val ar = Math.toRadians((-12f + aR).toDouble())
                    val hx = 52f + (8f * cos(ar) - 62f * sin(ar)).toFloat(); val hy = 62f + (8f * sin(ar) + 62f * cos(ar)).toFloat()
                    dst.set(hx - 30f, hy - 40f, hx + 14f, hy + 11f); c.drawBitmap(bMug, null, dst, img)
                    for (i in 0..1) { val ph = (t * .5f + i * .5f) % 1f; puff.alpha = ((1f - ph) * 140).toInt(); c.drawCircle(hx - 8f + sin(ph * 6f) * 4f, hy - 44f - ph * 30f, 4f + ph * 6f, puff) }
                }
                2 -> { dst.set(-46f, 78f, 46f, 126.6f); c.drawBitmap(bBook, null, dst, img) }
                3 -> { dst.set(-31f, 70f, 31f, 143.8f); c.drawBitmap(bPopcorn, null, dst, img) }
            }
        }
        c.drawPath(headPath, headPaint)
        c.drawOval(-76f, -81f, -8f, -55f, hl)
        for (side in listOf(-1f, 1f)) {
            c.save(); c.translate(32f * side, 20f)
            c.drawOval(12f * side - 14f, 10f, 12f * side + 14f, 24f, if (side < 0) blushL else blushR)
            if (t < blushUntil) c.drawOval(12f * side - 16f, 8f, 12f * side + 16f, 26f, if (side < 0) blushL else blushR)
            val e = if ((side < 0 && t < winkL) || (side > 0 && t < winkR)) 'c' else eyes
            if (t < grumpyUntil) c.drawLine(9f * side, -14f, -8f * side, -9f, inkLine)   // cejas de enfadado
            when (e) {
                'o' -> { c.drawCircle(lookX, lookY, 6.5f, ink); c.drawCircle(lookX + 2f, lookY - 2f, 1.6f, shine) }
                'm' -> { c.drawPath(eyeHalf, ink); c.drawLine(-8f, -.9f, 8f, -.9f, inkLine) }
                'h' -> c.drawPath(eyeHappy, inkLine)
                else -> c.drawPath(eyeClosed, inkLine)
            }
            c.restore()
        }
        // a veces, porque le apetece, se pone las gafas
        if (!dozing) drawGlasses(c, t, img)
        drawNeck(c, img)
        drawHat(c, hatFor(dozing), img)
        val playing = t - playAt in 0f..4f
        if (doing == 4 || playing) {
            // la pelota: bota sobre la cabeza y, cuando te ve, se le cae
            val by = if (dp || playing) -150f - abs(sin(t * 4.5f)) * 70f else -150f + (t - noticeAt) * (t - noticeAt) * 900f
            if (by < 400f) { dst.set(-22f + sin(t * 2.2f) * 10f, by - 22f, 22f + sin(t * 2.2f) * 10f, by + 22f); c.drawBitmap(bBall, null, dst, img) }
        }
        if (!arms) {
            val yp = t - yawnAt
            if (yp in 0f..1.6f) { val o = sin(yp / 1.6f * PI.toFloat()); c.drawOval(-6f, 40f - 8f * o, 6f, 40f + 8f * o, ink) }
        }
        // boca solo cuando se aleja (de cerca solo se ven ojos y mejillas)
        if (arms) {
            val talking = t < sayUntil || (askNeed != null && t < askUntil)
            val p = when {
                t < grumpyUntil -> mFrown
                askNeed == Need.HAMBRE -> mWavy
                mood == Needs.Mood.TRISTE -> mFrown
                else -> mSmile
            }
            val ep = t - eatAt
            if (dp && doing == 6) { val o = .5f + .5f * sin(t * 2f); c.drawOval(-7f, 38f - 6f * o, 7f, 46f + 6f * o, ink) }   // bostezo al estirarse
            else if (dp && doing == 5) c.drawOval(-4f, 38f, 4f, 46f, ink)                                                  // "ooh", mirando las nubes
            else if (dp && doing == 3) { val o = .3f + .7f * abs(sin(t * 8f)); c.drawOval(-6f, 41f - 5f * o, 6f, 41f + 5f * o, ink) }   // palomitas
            else if (ep in .4f..3f) { val o = .3f + .7f * abs(sin(ep * 9f)); c.drawOval(-6f, 41f - 6f * o, 6f, 41f + 6f * o, ink) }   // mastica
            else if (talking && sin(t * 14f) > .2f) c.drawOval(-5f, 36f, 5f, 46f, ink) else c.drawPath(p, mouthLine)
            if (pp in 0f..3.4f) for (side in listOf(-1f, 1f)) { c.save(); c.translate(32f * side, 20f); c.drawOval(12f * side - 16f, 8f, 12f * side + 16f, 26f, if (side < 0) blushL else blushR); c.restore() }
        }
        c.restore()
    }

    // ---------- galleta y mimos ----------
    private val crumbP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFC08A55.toInt() }
    private val biteClip = Path()
    private fun drawTreats(c: Canvas, t: Float, eyesY: Float, k: Float) {
        val mx = X(233f); val my = eyesY + 20f * k            // boca (en unidades de Eko la boca está 20 por debajo de los ojos)
        val ep = t - eatAt
        if (ep in 0f..3f) {
            // vuela del botón a sus manos y le da tres mordiscos
            val fly = (ep / .5f).coerceIn(0f, 1f); val e = 1f - (1f - fly) * (1f - fly)
            val cx = X(78f) + (mx - X(78f)) * e; val cy = X(292f) + (my + 34f * k - X(292f)) * e - sin(fly * PI.toFloat()) * X(40f)
            val sz = X(58f) - X(10f) * e
            val bites = ((ep - .8f) / .7f).toInt().let { if (ep < .8f) 0 else it + 1 }.coerceAtMost(4)
            if (bites < 4) {
                c.save()
                biteClip.reset()
                for (b in 0 until bites) biteClip.addCircle(cx + (b - 1) * sz * .32f, cy - sz * .5f, sz * (.24f + b * .03f), Path.Direction.CW)
                if (bites >= 3) biteClip.addCircle(cx, cy - sz * .15f, sz * .42f, Path.Direction.CW)
                if (bites > 0) c.clipOutPath(biteClip)
                dst.set(cx - sz / 2, cy - sz / 2, cx + sz / 2, cy + sz / 2); c.drawBitmap(bCookie, null, dst, img)
                c.restore()
            }
            // migas que caen en cada mordisco
            for (b in 0 until bites.coerceAtMost(3)) {
                val bt = ep - (.8f + b * .7f); if (bt !in 0f..1f) continue
                crumbP.alpha = ((1f - bt) * 255).toInt()
                for (j in 0..4) {
                    val vx = (j - 2) * X(14f) + (b - 1) * X(6f)
                    c.drawCircle(cx + vx * bt, cy - sz * .4f + X(60f) * bt + X(120f) * bt * bt, X(2.6f + (j % 2)), crumbP)
                }
            }
            crumbP.alpha = 255
        }
        val pp = t - petAt
        if (pp in 0f..3.4f) {
            // corazones que salen flotando alrededor de la cabeza
            val headTop = eyesY - 104f * k
            for (i in 0..7) {
                val hp = (pp - i * .28f) / 1.6f; if (hp !in 0f..1f) continue
                val side = if (i % 2 == 0) -1f else 1f
                val hx = mx + side * (X(70f) + (i % 3) * X(18f)) + sin(hp * 7f + i) * X(10f)
                val hy = headTop + X(60f) - hp * X(130f)
                val hs = X(22f + (i % 3) * 6f) * (if (hp < .2f) hp / .2f else 1f)
                img.alpha = ((1f - hp) * 255).toInt()
                dst.set(hx - hs / 2, hy - hs / 2, hx + hs / 2, hy + hs / 2); c.drawBitmap(bHeart, null, dst, img)
            }
            img.alpha = 255
        }
    }

    // ---------- bocadillo y botones ----------
    private val bubble = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEEFFFAF4.toInt() }
    private val bubbleText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF46322C.toInt(); textAlign = Paint.Align.CENTER }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tail = Path()
    /** Bocadillo con piquito que apunta a Eko (y = parte de arriba, en unidades de 466). */
    private fun drawSpeech(c: Canvas, text: String, y: Float, a: Float = 1f, size: Float = 18f) {
        bubbleText.textSize = X(size)
        val bw = bubbleText.measureText(text) + X(32f); val bh = X(size + 18f)
        bubble.alpha = (a * 242).toInt(); bubbleText.alpha = (a * 255).toInt()
        c.drawRoundRect(X(233f) - bw / 2, X(y), X(233f) + bw / 2, X(y) + bh, bh / 2, bh / 2, bubble)
        tail.reset(); tail.moveTo(X(224f), X(y) + bh - 1f); tail.lineTo(X(242f), X(y) + bh - 1f); tail.lineTo(X(235f), X(y) + bh + X(11f)); tail.close()
        c.drawPath(tail, bubble)
        c.drawText(text, X(233f), X(y) + bh / 2 + X(size * .35f), bubbleText)
    }
    private fun drawBubble(c: Canvas, text: String, a: Float) = drawSpeech(c, text, 176f, a, 19f)
    private val iconShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f, 0f, 1f, intArrayOf(0x55382818, 0x00382818), null, Shader.TileMode.CLAMP)
    }
    // el hueco de SUENO ahora es el armario (dormir ya es automático)
    private val menuPos = listOf(Need.HAMBRE to floatArrayOf(78f, 292f), Need.SUENO to floatArrayOf(388f, 292f),
        Need.JUEGO to floatArrayOf(96f, 384f), Need.CARINO to floatArrayOf(370f, 384f))
    private fun menuIcon(n: Need) = when (n) { Need.HAMBRE -> bCookie; Need.JUEGO -> bBall; Need.SUENO -> bHanger; Need.CARINO -> bHeart }
    private val bHanger = art("clay/hanger.webp")
    private val btnShadow = HashMap<Bitmap, Pair<Bitmap, IntArray>>()
    private val btnShadowP = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = 0xFF3A2C46.toInt() }
    private fun drawButton(c: Canvas, b: Bitmap, x: Float, y: Float, col: Int, a: Float, wants: Boolean = false) {
        val bob = if (wants) -abs(sin(now() * 5f)) * 10f else sin(now() * 3f + x) * 2f
        // mismo "peso" visual para todos: los apaisados (la percha) salen más anchos, no más pequeños
        val base = X((if (wants) 58f else 52f) * (if (b === bHanger) 1.55f else 1f))
        val ar = b.width.toFloat() / b.height; val s = base * kotlin.math.sqrt(ar); val hh = base / kotlin.math.sqrt(ar)
        c.save(); c.translate(0f, X(bob))
        // sombra suave debajo, para que se despegue del cielo
        val (sb, off) = btnShadow.getOrPut(b) { val o = IntArray(2); b.extractAlpha(Paint().apply { maskFilter = android.graphics.BlurMaskFilter(b.width / 18f, android.graphics.BlurMaskFilter.Blur.NORMAL) }, o) to o }
        val k = s / b.width
        btnShadowP.alpha = (a * 140).toInt()
        dst.set(X(x) - s / 2 + off[0] * k, X(y) - hh / 2 + off[1] * k + X(4f), X(x) - s / 2 + (off[0] + sb.width) * k, X(y) - hh / 2 + (off[1] + sb.height) * k + X(4f))
        c.drawBitmap(sb, null, dst, btnShadowP)
        img.alpha = (a * 255).toInt(); dst.set(X(x) - s / 2, X(y) - hh / 2, X(x) + s / 2, X(y) + hh / 2); c.drawBitmap(b, null, dst, img); img.alpha = 255
        c.restore()
    }

    // ---------- dibujo ----------
    override fun render(canvas: Canvas, bounds: Rect, zonedDateTime: ZonedDateTime, sharedAssets: Assets) {
        // Si algo falla al dibujar, que al menos se vea la hora (y el error quede en el registro), nunca una esfera negra
        try { renderEko(canvas, bounds, zonedDateTime) }
        catch (e: Throwable) {
            android.util.Log.e("EkoFace", "Error dibujando la esfera", e)
            canvas.drawColor(Color.BLACK)
            timeP.textSize = bounds.width() * .22f; timeP.color = Color.WHITE
            canvas.drawText(String.format(Locale.US, "%02d:%02d", zonedDateTime.hour, zonedDateTime.minute), bounds.exactCenterX(), bounds.exactCenterY() + timeP.textSize * .35f, timeP)
        }
    }

    private fun renderEko(canvas: Canvas, bounds: Rect, zonedDateTime: ZonedDateTime) {
        w = bounds.width().toFloat(); h = bounds.height().toFloat(); u = w / 466f
        val t = now(); val dt = (t - last).coerceIn(0f, .1f); last = t
        val ambient = renderParameters.drawMode == DrawMode.AMBIENT
        if (t - lastReload > 30f) { s = Needs.load(ctx); lastReload = t }
        if (far && t > askUntil && t > sayUntil) back()
        if (ambient) { doing = 0; tiltStop() } else if (t > tiltUntil) tiltStop()
        if (doing != 0 && !noticed && t >= noticeAt) { noticed = true; hello = t }
        if (doing != 0 && noticed && t > noticeAt + 1.6f) { doing = 0; closeSay = greets.random(); closeSayUntil = t + 2.8f }
        farT += ((if (far && !ambient) 1f else 0f) - farT) * min(1f, dt * 6f)
        riseT += ((if ((t < riseUntil || doing != 0) && !ambient && !far) 1f else 0f) - riseT) * min(1f, dt * 5f)
        live.tick(); walkingYou = live.walkingNow && !asleep()
        if (t - lastCheck > 30f) {
            lastCheck = t
            val b = ctx.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            charging = (b?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            val lv = b?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1; val sc = b?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (lv >= 0 && sc > 0) battPct = lv * 100 / sc
            stepsToday = runCatching { Steps.read(ctx).today }.getOrDefault(stepsToday)
            // sin datos del tiempo (recién instalado o sin conexión un rato): los pide ya, sin esperar al aviso de cada media hora
            if (wxNow?.known != true && t - lastWxTry > 300f) { lastWxTry = t; Thread { runCatching { Weather.refresh(ctx) } }.start() }
            runCatching { val st = Steps.read(ctx); Treasures.check(ctx, st.today, st.goal, st.streak); giftPending = Treasures.pending(ctx).size }
            if (stepsToday != stepsSeen) { if (stepsSeen >= 0 && stepsToday > stepsSeen) stepsChangedMs = System.currentTimeMillis(); stepsSeen = stepsToday }
        }
        // a veces se esconde y la hora se queda sola en el centro; al rato vuelve a asomarse
        if (ambient || far || doing != 0 || walkingYou || charging) hidden = false
        else if (!hidden && giftPhase == 0 && !gameOn && t > nextHide && t - hello > 5f) { hidden = true; showAt = t + 8f + Random.nextFloat() * 16f }
        else if (hidden && t > showAt) { hidden = false; hello = t; nextHide = t + 30f + Random.nextFloat() * 40f }
        if (!ambient && !far && doing == 0 && !hidden && giftPhase == 0 && t > nextHip) { hipAt = t; nextHip = t + 240f + Random.nextFloat() * 300f }
        if (!ambient && !far && doing == 0 && !hidden && giftPhase == 0 && !galleryOpen && !closetOpen && !gameOn && t > nextChat && t - hello > 3f) { if (Random.nextFloat() < .55f) chat(); nextChat = t + 40f + Random.nextFloat() * 50f }
        if (chilly && !hidden && !far && t > nextSneeze) { sneezeAt = t; nextSneeze = t + 90f + Random.nextFloat() * 120f }
        hideT += ((if (hidden) 1f else 0f) - hideT) * min(1f, dt * (if (hidden) 2.2f else 3.2f))
        // regalo: si hay alguno esperando, Eko se agacha y aparece la caja
        if (!ambient && giftPhase == 0 && giftPending > 0 && !far && doing == 0 && !galleryOpen && !gameOn && t > closeSayUntil) { giftPhase = 1; giftAt = t; hidden = false }
        if (ambient && galleryOpen) galleryOpen = false
        if ((ambient || t - closetAt > 20f) && closetOpen) closetOpen = false
        if (galleryOpen && t - galleryAt > 20f) galleryOpen = false
        giftT += ((if (giftPhase != 0) 1f else 0f) - giftT) * min(1f, dt * (if (giftPhase != 0) 4f else 3f))

        monthNow = zonedDateTime.monthValue; dayNow = zonedDateTime.dayOfMonth
        if (ambient) canvas.drawColor(Color.BLACK) else drawSky(canvas, dt, t, zonedDateTime)

        // de cerca (cabeza grande, ojos y mejillas) → lejos (de cintura para arriba, más pequeño)
        // menú: un pelín más pequeño y en su sitio (sin alejarse); acciones: asoma más hasta que se le ven boca y manos
        val k = X(.574f * (2.7f + (2.2f - 2.7f) * farT))
        var eyesY = X(424f + (410f - 424f) * farT + (318f - 424f) * riseT + 250f * max(hideT, giftT))
        if (gameOn && !ambient) {
            // escondite: asoma por abajo, por arriba (bocabajo) o por los lados
            eyesY = X(424f + 250f * (1f - peekAmt(t)))
            canvas.save(); canvas.rotate(gameAngle, X(233f), X(233f))
            drawEko(canvas, X(233f), eyesY, k, t, false, false)
            canvas.restore()
        } else if (max(hideT, giftT) < .98f) drawEko(canvas, X(233f), eyesY, k, t, ambient, farT > .3f || riseT > .15f)

        if (!ambient && farT < .3f && hideT < .3f) {
            // vaho cuando hace frío
            if (chilly) for (i in 0..1) {
                val ph = ((t * .45f) + i * .5f) % 1f
                if (ph < .7f) { puff.alpha = ((1f - ph / .7f) * 130).toInt(); canvas.drawCircle(X(250f + ph * 40f), X(448f - ph * 40f), X(6f + ph * 14f), puff) }
            }
            // dormidito o cargando: una Z que flota
            if (charging || hourNow >= 23.5f || hourNow < riseNow - 1f) {
                val ph = (t * .3f) % 1f
                img.alpha = ((1f - ph) * 255).toInt()
                val zs = X(30f + ph * 16f); val zx = X(330f + ph * 30f); val zy = X(300f - ph * 70f)
                dst.set(zx, zy, zx + zs, zy + zs * bZ.height / bZ.width); canvas.drawBitmap(bZ, null, dst, img); img.alpha = 255
            }
            // paseando contigo: notas de música
            if (walkingYou) for (i in 0..1) {
                val ph = (t * .4f + i * .5f) % 1f
                img.alpha = ((1f - ph) * 230).toInt()
                val nx = X(335f + ph * 30f + i * 12f); val ny = X(270f - ph * 80f); val ns = X(30f)
                dst.set(nx, ny, nx + ns, ny + ns * bNote.height / bNote.width); canvas.drawBitmap(bNote, null, dst, img); img.alpha = 255
            }
        }
        // lluvia: gotas resbalando por el cristal
        // ¡hip!
        if (!ambient) for (i in 0..2) {
            val d = t - hipAt - i * 1.4f; if (d !in 0f..0.9f) continue
            hipP.textSize = X(24f); hipP.alpha = ((1f - d / .9f) * 255).toInt()
            canvas.drawText("¡hip!", X(330f + i * 8f), X(318f - d * 30f - i * 6f), hipP)
        }
        // nieve: copos que caen despacito
        if (!ambient && snowy) for (d in drops) {
            d[1] += d[3] * .5f * dt; if (d[1] > 480f) { d[1] = -20f; d[0] = Random.nextFloat() * 466f }
            val fs = X(8f + d[2] * .5f); val fx = X(d[0] + sin(d[1] * .03f) * 10f); val fy = X(d[1])
            img.alpha = 220; dst.set(fx - fs / 2, fy - fs / 2, fx + fs / 2, fy + fs / 2); canvas.drawBitmap(bSnow, null, dst, img); img.alpha = 255
        }
        if (!ambient && rainy) for (d in drops) {
            d[1] += d[3] * dt; if (d[1] > 480f) { d[1] = -20f; d[0] = Random.nextFloat() * 466f }
            drop.strokeWidth = X(5f); canvas.drawLine(X(d[0]), X(d[1] - d[2]), X(d[0]), X(d[1]), drop)
            canvas.drawCircle(X(d[0] - 1f), X(d[1] - 2f), X(1.4f), dropHl)
        }

        // cumpleaños: confeti cayendo por la pantalla
        if (!ambient && birthday) for (p in confetti) {
            p[1] += p[2] * dt; p[3] += dt * 3f; if (p[1] > 480f) { p[1] = -10f; p[0] = Random.nextFloat() * 466f }
            confP.color = confCols[p[4].toInt()]
            canvas.save(); canvas.translate(X(p[0] + sin(p[3]) * 10f), X(p[1])); canvas.rotate(p[3] * 57f)
            canvas.drawRect(X(-6f), X(-3.5f) * abs(cos(p[3] * 1.7f)), X(6f), X(3.5f) * abs(cos(p[3] * 1.7f)), confP); canvas.restore()
        }
        if (ambient && gameOn) { gameOn = false; gameAngle = 0f }
        gameTick(t)
        if (!ambient) { drawTreats(canvas, t, eyesY, k); drawGift(canvas, t); pace(t) }
        // la hora siempre por delante de Eko y sus gorros
        drawTime(canvas, zonedDateTime, ambient, hideT * (1f - farT))

        if (!ambient && farT > .5f && doing != 0) {
            if (t < sayUntil) drawBubble(canvas, sayLine, ((farT - .5f) * 2f).coerceIn(0f, 1f))
        } else if (!ambient && farT > .5f) {
            val a = ((farT - .5f) * 2f).coerceIn(0f, 1f)
            val line = when { t < sayUntil -> sayLine; askNeed != null -> askLine; else -> "¿Qué hacemos?" }
            drawBubble(canvas, line, a)
            if (t < cheerUntil) {
                for (i in 0..3) {
                    val ph = (t * .7f + i * .25f) % 1f
                    img.alpha = ((1f - ph) * 255).toInt()
                    val hx = X(233f + (if (i % 2 == 0) -1f else 1f) * (95f + i * 10f) + sin(ph * 6f + i) * 8f); val hy = X(330f - ph * 150f); val hs = X(32f)
                    dst.set(hx - hs / 2, hy - hs / 2, hx + hs / 2, hy + hs / 2); canvas.drawBitmap(bHeart, null, dst, img)
                }
                img.alpha = 255
            } else if (!chatting && t - eatAt > 3.4f && t - petAt > 3.4f && t - playAt > 4.2f) {
                // las cuatro opciones alrededor de Eko; la que más necesita da saltitos
                for ((n, pos) in menuPos) drawButton(canvas, menuIcon(n), pos[0], pos[1], 0, a, n == askNeed)
            }
        }
        if (galleryOpen && !ambient) drawGallery(canvas)
        if (closetOpen && !ambient) drawCloset(canvas)
    }

    // ---------- regalos y galería ----------
    private val bParcel = art("parcel.webp"); private val bSpark = art("fx-spark.webp"); private val bCrown = art("hat-crown.webp")
    private val giftGlow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2FFFAF4.toInt() }
    private val pillT = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF46322C.toInt(); textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val pillS = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFC8786A.toInt(); textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private fun drawPill(c: Canvas, text: String, y: Float, size: Float, sub: String? = null) {
        pillT.textSize = X(size); pillS.textSize = X(15f)
        val w = max(pillT.measureText(text), if (sub != null) pillS.measureText(sub) else 0f) + X(36f)
        val hh = X(size + 18f + (if (sub != null) 20f else 0f))
        c.drawRoundRect(X(233f) - w / 2, X(y), X(233f) + w / 2, X(y) + hh, X(22f), X(22f), pillP)
        c.drawText(text, X(233f), X(y) + X(size + 6f), pillT)
        if (sub != null) c.drawText(sub, X(233f), X(y) + X(size + 26f), pillS)
    }
    private fun bmpAt(c: Canvas, b: Bitmap, cx: Float, cy: Float, h: Float, rot: Float = 0f, alpha: Int = 255) {
        val w = h * b.width / b.height
        c.save(); c.translate(X(cx), X(cy)); if (rot != 0f) c.rotate(rot)
        img.alpha = alpha; dst.set(-X(w) / 2, -X(h) / 2, X(w) / 2, X(h) / 2); c.drawBitmap(b, null, dst, img); img.alpha = 255
        c.restore()
    }
    private val sparks = arrayOf(floatArrayOf(118f, 300f, 34f, 0f), floatArrayOf(352f, 282f, 28f, 1.7f), floatArrayOf(362f, 372f, 22f, 3.1f), floatArrayOf(110f, 392f, 24f, 4.4f))
    private fun drawSparks(c: Canvas, t: Float, a: Float) {
        for (sp in sparks) {
            val tw = .7f + .35f * sin(t * 3f + sp[3]); val fy = sin(t * 1.6f + sp[3]) * 9f
            bmpAt(c, bSpark, sp[0], sp[1] + fy, sp[2] * tw, sin(t + sp[3]) * 15f, (a * 255 * (.6f + .4f * tw)).toInt().coerceIn(0, 255))
        }
    }
    private fun drawGift(c: Canvas, t: Float) {
        if (giftPhase == 1) {
            // la caja flotando, entera dentro de la esfera, con estrellitas
            val ap = ((t - giftAt - .35f) / .5f).coerceIn(0f, 1f)
            val pop = if (ap < 1f) (1f - (1f - ap) * (1f - ap)) * (1f + .15f * sin(ap * PI.toFloat())) else 1f
            if (ap > 0f) {
                drawSparks(c, t, ap)
                bmpAt(c, bParcel, 233f, 345f + sin(t * 2f) * 8f, 145f * pop, sin(t * 1.6f) * 5f)
                drawSpeech(c, "¡Eko ha encontrado algo!", 222f)
            }
        } else if (giftPhase == 2) {
            val op = t - openAt
            if (op < .45f) {   // la caja tiembla, crece y se abre
                val sh = sin(op * 60f) * 6f * (1f - op / .45f)
                bmpAt(c, bParcel, 233f + sh, 330f, 150f * (1f + op * .6f), sh, ((1f - op / .45f) * 255).toInt())
            }
            if (op < 1.2f) for (i in 0..7) {   // estallido de estrellitas
                val ang = i * PI.toFloat() / 4f; val d = op * 220f
                bmpAt(c, bSpark, 233f + cos(ang) * d, 320f + sin(ang) * d, 26f, op * 200f, ((1f - op / 1.2f) * 255).toInt())
            }
            val it = giftItem; val b = giftBmp
            if (op > .3f && it != null && b != null) {
                val ap = ((op - .3f) / .5f).coerceIn(0f, 1f)
                val pop = (1f - (1f - ap) * (1f - ap)) * (1f + .18f * sin(ap * PI.toFloat()))
                val tc = tierGlow(it.tier); val gr = if (it.tier == Treasures.Tier.ESPECIAL) 150f else 120f
                giftGlow.shader = RadialGradient(X(233f), X(300f), X(gr), intArrayOf(tc, tc and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
                c.drawCircle(X(233f), X(300f), X(gr), giftGlow)
                drawSparks(c, t, ap)
                bmpAt(c, b, 233f, 300f + sin(t * 2f) * 6f, 120f * pop)
                if (ap > .6f) { pillS.color = tierText(it.tier); drawPill(c, it.name, 372f, 22f, "${it.tier.label} · NUEVO · ${ownedSet.size} de ${Treasures.all.size}") }
            }
        }
        if (!far && giftPhase == 0 && t < closeSayUntil && !galleryOpen && riseT < .3f) drawSpeech(c, closeSay, 250f)
    }
    private fun tierGlow(t: Treasures.Tier) = when (t) { Treasures.Tier.COMUN -> 0x99FFECC8.toInt(); Treasures.Tier.RARO -> 0xA07CC4FF.toInt(); Treasures.Tier.ESPECIAL -> 0xCCFFD04A.toInt() }
    private fun tierText(t: Treasures.Tier) = when (t) { Treasures.Tier.COMUN -> 0xFFB0937A.toInt(); Treasures.Tier.RARO -> 0xFF4F9AD6.toInt(); Treasures.Tier.ESPECIAL -> 0xFFD38E1E.toInt() }
    private fun openGift() {
        val t = now()
        val item = Treasures.open(ctx) ?: run { giftPhase = 0; giftPending = 0; return }
        giftItem = item; giftBmp = tBmp(item); giftPending = Treasures.pending(ctx).size
        refreshOwned()
        giftPhase = 2; openAt = t; Buzz.joy(ctx); Voice.giggle(ctx)
        if (item.tier == Treasures.Tier.ESPECIAL) scope.launch { kotlinx.coroutines.delay(450); Buzz.joy(ctx) }   // especial: vibra más
    }
    private fun giftDone() {
        val t = now(); val it = giftItem
        giftPhase = 0; hello = t + .4f; nextHide = t + 40f
        if (it?.tier == Treasures.Tier.ESPECIAL) { wear = it.id; Needs.prefs(ctx).edit().putString("wear", wear).apply() }
        closeSay = if (it?.tier == Treasures.Tier.ESPECIAL) "¡Me lo pongo! Ya está en mi armario"
            else listOf("¡${it?.name}! ¡Qué suerte!", "¡Lo guardo con mis tesoros!", "¡Mira lo que hemos encontrado!").random()
        closeSayUntil = t + 4.5f
        Voice.say(ctx, closeSay, Voice.Mood.HAPPY)
    }
    private val galBg = Paint(); private val cell = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFAF4.toInt() }
    private val galT = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6E5046.toInt(); textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val galQ = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFCDBEB4.toInt(); textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, 700, false) }
    private val selP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF2A08E.toInt(); style = Paint.Style.STROKE }
    private fun closetCell(i: Int) = floatArrayOf(233f + (i % 3 - 1) * 100f, 158f + (i / 3) * 92f)
    private val wearables = Treasures.all.filter { it.tier == Treasures.Tier.ESPECIAL }
    private val closetPages get() = (wearables.size + 1 + 7) / 8
    /** Casillas de la página: "nada" primero, luego los complementos; la novena casilla pasa de página. */
    private fun closetSlots(): List<Treasures.T?> = (listOf<Treasures.T?>(null) + wearables).drop(closetPage * 8).take(8)
    private fun drawCloset(c: Canvas) {
        galBg.shader = LinearGradient(0f, 0f, 0f, h, 0xFFF6EEE4.toInt(), 0xFFE8DACE.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, galBg)
        val have = wearables.count { it.id in ownedSet }
        galT.textSize = X(22f); c.drawText("Armario  $have/${wearables.size}", X(233f), X(96f), galT)
        for ((i, it) in closetSlots().withIndex()) {
            val cc = closetCell(i); val cx = cc[0]; val cy = cc[1]
            c.drawRoundRect(X(cx - 42f), X(cy - 38f), X(cx + 42f), X(cy + 38f), X(22f), X(22f), cell)
            val on = if (it == null) wear == "nada" else wear == it.id
            if (on) { selP.strokeWidth = X(4f); c.drawRoundRect(X(cx - 42f), X(cy - 38f), X(cx + 42f), X(cy + 38f), X(22f), X(22f), selP) }
            when {
                it == null -> { galQ.textSize = X(18f); c.drawText("nada", X(cx), X(cy + 6f), galQ) }
                it.id !in ownedSet -> { galQ.textSize = X(30f); c.drawText("?", X(cx), X(cy + 11f), galQ) }
                else -> { val b = closetBmp(it.art); bmpAt(c, b, cx, cy, min(54f, 64f * b.height / b.width)) }
            }
        }
        val nv = closetCell(8)
        c.drawRoundRect(X(nv[0] - 42f), X(nv[1] - 38f), X(nv[0] + 42f), X(nv[1] + 38f), X(22f), X(22f), cell)
        galQ.textSize = X(17f); c.drawText(if (closetPage < closetPages - 1) "más ›" else "‹ volver", X(nv[0]), X(nv[1] + 6f), galQ)
        galT.textSize = X(14f); c.drawText(if (wear.isEmpty()) "ahora: según el día" else "toca uno para probártelo", X(233f), X(424f), galT)
    }
    private fun closetTap(x: Float, y: Float) {
        closetAt = now()
        val nv = closetCell(8)
        if (abs(x - nv[0]) < 44f && abs(y - nv[1]) < 40f) { closetPage = (closetPage + 1) % closetPages; Buzz.tick(ctx); return }
        for ((i, it) in closetSlots().withIndex()) {
            val cc = closetCell(i)
            if (abs(x - cc[0]) < 44f && abs(y - cc[1]) < 40f) {
                if (it != null && it.id !in ownedSet) { Buzz.tick(ctx); closeSay = "Ese aún no lo hemos encontrado"; closeSayUntil = now() + 2.5f; closetOpen = false; return }
                val id = it?.id ?: "nada"
                // tocar el que ya lleva lo deja en automático (según el día)
                wear = if (wear == id) "" else id
                Needs.prefs(ctx).edit().putString("wear", wear).apply()
                closetOpen = false; val t = now(); hello = t; cheerUntil = t + 1.2f
                closeSay = if (wear.isEmpty()) "Vale, me visto según el día" else if (wear == "nada") "¡Así, al natural!" else listOf("¡Me queda genial!", "¿A que estoy guapo?", "¡Me encanta!").random()
                closeSayUntil = t + 3f; Voice.giggle(ctx); Buzz.tick(ctx); return
            }
        }
        closetOpen = false   // fuera de la cuadrícula: cerrar
    }
    private fun drawGallery(c: Canvas) {
        galBg.shader = LinearGradient(0f, 0f, 0f, h, 0xFFF6EEE4.toInt(), 0xFFE8DACE.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, galBg)
        val owned = Treasures.owned(ctx).toSet()
        galT.textSize = X(22f); c.drawText("Tesoros  ${owned.size}/${Treasures.all.size}", X(233f), X(96f), galT)
        val pages = (Treasures.all.size + 8) / 9
        val items = Treasures.all.drop(galleryPage * 9).take(9)
        for ((i, it) in items.withIndex()) {
            val cx = 233f + (i % 3 - 1) * 100f; val cy = 158f + (i / 3) * 92f
            c.drawRoundRect(X(cx - 42f), X(cy - 38f), X(cx + 42f), X(cy + 38f), X(22f), X(22f), cell)
            // cada tesoro cabe entero en su casilla (máx. 64 de ancho y 54 de alto), sea alto o apaisado
            if (it.id in owned) {
                selP.color = tierText(it.tier); selP.strokeWidth = X(3f)
                c.drawRoundRect(X(cx - 42f), X(cy - 38f), X(cx + 42f), X(cy + 38f), X(22f), X(22f), selP); selP.color = 0xFFF2A08E.toInt()
                val tb = tBmp(it); bmpAt(c, tb, cx, cy, min(54f, 64f * tb.height / tb.width))
            }
            else { galQ.textSize = X(30f); c.drawText("?", X(cx), X(cy + 11f), galQ) }
        }
        galT.textSize = X(14f)
        c.drawText(if (galleryPage < pages - 1) "toca para ver más" else "toca para cerrar", X(233f), X(424f), galT)
    }

    /** Solo va a 30 fotogramas cuando Eko se mueve de verdad; en reposo, a 15 (igual de suave, gasta la mitad). */
    private fun pace(t: Float) {
        val busy = far || t - hello < 2f || t - squishAt < 1f || t < cheerUntil || t - eatAt < 3.6f || t - petAt < 3.6f ||
            t - sneezeAt < 1f || t - yawnAt in -.2f..1.8f || farT in .01f..0.99f || hideT in .01f..0.99f ||
            walkingYou || rainy || snowy || birthday || doing != 0 || t < tiltUntil || t - hipAt < 4f || t < blushUntil || t < grumpyUntil || giftPhase != 0 || giftT in .01f..0.99f || t - playAt < 4.2f || gameOn || riseT in .01f..0.99f || t < riseUntil
        val want = if (busy) 33L else 66L
        if (interactiveDrawModeUpdateDelayMillis != want) interactiveDrawModeUpdateDelayMillis = want
    }

    override fun renderHighlightLayer(canvas: Canvas, bounds: Rect, zonedDateTime: ZonedDateTime, sharedAssets: Assets) {}

    // Va al final a propósito: así, cuando empieza a escuchar la muñeca, todo lo de arriba ya está creado.
    init {
        runCatching { Pulse.channel(ctx); Pulse.schedule(ctx) }   // sin app: la esfera programa los avisos de Eko
        giftPending = runCatching { Treasures.pending(ctx).size }.getOrDefault(0)
        wear = Needs.prefs(ctx).getString("wear", "") ?: ""
        refreshOwned()
        // pantalla apagada o esfera oculta: se apagan todos los sensores (pasos en vivo e inclinación)
        scope.launch { watchState.isVisible.collect { if (it == true) onVisible() else { live.stop(); tiltStop(); gameOn = false } } }
        // al levantar la muñeca (sale del modo siempre encendida): botecito de saludo, sin sonido ni texto
        scope.launch { watchState.isAmbient.collect { if (it == false) { onWake(); if (watchState.isVisible.value == true) live.start() } else { live.stop(); tiltStop() } } }
    }
}
