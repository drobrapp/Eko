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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    init {
        scope.launch { watchState.isVisible.collect { if (it == true) onVisible() } }
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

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
    private fun X(v: Float) = v * u

    // ---------- estado de Eko en la esfera ----------
    private var s = Needs.load(ctx)
    private var far = false            // false = asomado de cerca; true = se ha alejado y te pide algo
    private var farT = 0f              // 0..1 transición
    private var askNeed: Need? = null; private var askLine = ""; private var askUntil = 0f
    private var sayLine = ""; private var sayUntil = 0f
    private var nextBlink = 2f; private var lookX = 0f; private var nextLook = 3f
    private var hello = -9f; private var lastReload = -99f

    private fun onVisible() {
        s = Needs.load(ctx)
        hello = now()
        val low = s.lowest()
        if (!s.sleeping && s[low] < 35f) ask(low)
        else {
            val p = Needs.prefs(ctx)
            val msg = p.getString("faceMsg", "") ?: ""
            if (msg.isNotEmpty() && System.currentTimeMillis() - p.getLong("faceMsgAt", 0) < 3_600_000L) {
                p.edit().putString("faceMsg", "").apply()
                sayLine = msg; sayUntil = now() + 6f; far = true
            }
        }
    }

    private fun ask(n: Need) {
        askNeed = n; askLine = Lines.call(n); askUntil = now() + 25f; far = true
    }

    private fun back() { far = false; askNeed = null; sayUntil = 0f }

    // ---------- toques ----------
    override fun onTapEvent(tapType: Int, tapEvent: TapEvent, complicationSlot: ComplicationSlot?) {
        if (tapType != TapType.UP) return
        val x = tapEvent.xPos / u; val y = tapEvent.yPos / u
        Quiet.interactUntil = System.currentTimeMillis() + 15_000L
        if (!far) {
            if (y < 200f) { openApp(false); return }          // tocar la hora: abre la app
            if (s.sleeping) { sayLine = "Zzz…"; sayUntil = now() + 3f; return }
            far = true; askNeed = null; askUntil = now() + 20f        // tocar a Eko: se aleja y te atiende
            Buzz.tick(ctx); return
        }
        // lejos: botones a los lados y Eko en el centro
        when {
            hypot(x - 70f, y - 300f) < 44f -> act(askNeed ?: Need.HAMBRE)
            hypot(x - 396f, y - 300f) < 44f -> act(Need.CARINO)
            y > 200f && abs(x - 233f) < 120f -> openApp(true)     // tocar a Eko lejos: hablarle (abre la app escuchando)
            y < 120f -> openApp(false)
            else -> back()
        }
    }

    private fun act(n: Need) {
        Pulse.clear(ctx)
        when (n) {
            Need.HAMBRE -> { s = Needs.give(ctx, Need.HAMBRE, 30f); Memory.record(ctx, "fed"); Voice.nom(ctx) }
            Need.CARINO -> { s = Needs.give(ctx, Need.CARINO, 15f); Memory.record(ctx, "pet"); Voice.giggle(ctx) }
            Need.SUENO -> { s = Needs.give(ctx, Need.SUENO, 0f); Voice.yawn(ctx) }
            Need.JUEGO -> { openApp(false); return }
        }
        Buzz.thanks(ctx)
        sayLine = Lines.thanks(n); sayUntil = now() + 3.5f
        askNeed = null; askUntil = now() + 3.5f
        EkoTile.refresh(ctx)
    }

    private fun openApp(listen: Boolean) {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("listen", listen))
    }

    // ---------- cielo (como en el valle: el sol recorre el cielo y las nubes pasan) ----------
    private val SUNRISE = floatArrayOf(8.4f, 8f, 7.4f, 7.7f, 7f, 6.8f, 7f, 7.5f, 7.9f, 8.3f, 7.8f, 8.2f)
    private val SUNSET = floatArrayOf(18f, 18.7f, 19.3f, 20.9f, 21.4f, 21.8f, 21.8f, 21.3f, 20.5f, 19.7f, 18.1f, 17.9f)
    private val sky = Paint()
    private var skyKey = -1f
    private val clouds = arrayOf(floatArrayOf(-20f, 60f, 230f, 7f), floatArrayOf(260f, 125f, 170f, 10f), floatArrayOf(120f, 20f, 190f, 5f))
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
        val night = when {
            hr < rise - .5f || hr > set + 1f -> 1f
            hr < rise + .5f -> 1f - (hr - (rise - .5f))
            hr > set -> hr - set
            else -> 0f
        }.coerceIn(0f, 1f)
        val dusk = (1f - abs(night - .5f) * 2f).coerceIn(0f, 1f)
        val wx = Weather.read(ctx)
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
            val sx = 30f + p * 300f; val sy = 190f - sin(PI.toFloat() * p) * 150f
            glow(c, sx + 65f, sy + 65f, 120f, 0xFFECAA, (1 - night) * (1 - gloom) * .45f)
            img.alpha = ((1 - night) * (1 - gloom * 1.3f).coerceIn(0f, 1f) * 255).toInt()
            put(c, bSun, sx, sy, 130f)
        }
        if (night > 0f) {
            val nl = 24f - (set - rise)
            val p = (((hr - set + 24f) % 24f) / nl).coerceIn(0f, 1f)
            val mx = 40f + p * 300f; val my = 190f - sin(PI.toFloat() * p) * 140f
            glow(c, mx + 45f, my + 50f, 90f, 0xFFF0C8, night * .3f)
            img.alpha = (night * 255).toInt(); put(c, bMoon, mx, my, 90f)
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
        color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setShadowLayer(6f, 0f, 2f, 0x33000000)
    }
    private val dateP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); letterSpacing = .06f
        setShadowLayer(4f, 0f, 1f, 0x33000000)
    }
    private val dateFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale("es", "ES"))

    private fun drawTime(c: Canvas, z: ZonedDateTime, ambient: Boolean) {
        val tt = String.format(Locale.US, "%02d:%02d", z.hour, z.minute)
        val big = 1f - farT
        timeP.textSize = X(64f + 48f * big)
        timeP.color = if (ambient) 0xFFC8C8CD.toInt() else Color.WHITE
        c.drawText(tt, X(233f), X(92f + 60f * big), timeP)
        if (big > .05f) {
            dateP.textSize = X(22f); dateP.alpha = (big * 255).toInt()
            dateP.color = if (ambient) 0xFF78787F.toInt() else Color.WHITE; dateP.alpha = (big * 255).toInt()
            c.drawText(dateFmt.format(z).replace(".", "").uppercase(Locale("es", "ES")), X(233f), X(190f), dateP)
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
    private val mSmile = Path().apply { moveTo(-9.6f, 37.6f); cubicTo(-7.5f, 46.9f, 7.5f, 46.9f, 9.6f, 37.6f) }
    private val mWavy = Path().apply { moveTo(-11.25f, 41.5f); quadTo(-8.4f, 37.3f, -5.6f, 41.5f); quadTo(-2.8f, 45.7f, 0f, 41.5f); quadTo(2.8f, 37.3f, 5.6f, 41.5f); quadTo(8.4f, 45.7f, 11.25f, 41.5f) }
    private val mFrown = Path().apply { moveTo(-9.3f, 45.1f); cubicTo(-7.2f, 36.4f, 7.2f, 36.4f, 9.3f, 45.1f) }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF96969E.toInt(); style = Paint.Style.STROKE; strokeWidth = 2.5f }

    /** Dibuja a Eko con los ojos en (cx, eyesY) de pantalla y la escala dada (px por unidad del SVG). */
    private fun drawEko(c: Canvas, cx: Float, eyesY: Float, k: Float, t: Float, ambient: Boolean, arms: Boolean) {
        val mood = s.mood()
        var eyes = when (mood) { Needs.Mood.CONTENTO -> if (sin(t * .5f) > .3f) 'h' else 'o'; Needs.Mood.DORMIDO -> 'c'; else -> 'o' }
        if (t - hello < 1.2f && eyes != 'c') eyes = 'h'
        if (eyes == 'o' && t > nextBlink) { if (t > nextBlink + .13f) nextBlink = t + 2.5f + Random.nextFloat() * 3f else eyes = 'c' }
        if (t > nextLook) { lookX = listOf(-2.5f, 0f, 0f, 2.5f).random(); nextLook = t + 2f + Random.nextFloat() * 4f }
        val breath = sin(t * 2f) * 3f
        val helloUp = if (t - hello < 1f) -sin((t - hello) * PI.toFloat()) * 14f else 0f
        c.save()
        c.translate(cx, eyesY + X(breath + helloUp) - 20f * k)
        c.scale(k, k)
        if (ambient) {
            c.drawPath(headPath, outline)
            c.save(); c.translate(-32f, 20f); c.drawPath(eyeClosed, outline); c.restore()
            c.save(); c.translate(32f, 20f); c.drawPath(eyeClosed, outline); c.restore()
            c.restore(); return
        }
        if (arms) {
            c.save(); c.rotate(12f + (if (askNeed == Need.HAMBRE) -28f else 20f), -52f, 62f); c.drawOval(-74f, 58f, -46f, 126f, armL); c.restore()
            c.save(); c.rotate(-12f + (if (askNeed == Need.HAMBRE) 28f else -20f), 52f, 62f); c.drawOval(46f, 58f, 74f, 126f, armR); c.restore()
            c.drawRoundRect(-52f, 40f, 52f, 146f, 46f, 46f, bodyPaint)
        }
        c.drawPath(headPath, headPaint)
        c.drawOval(-76f, -81f, -8f, -55f, hl)
        for (side in listOf(-1f, 1f)) {
            c.save(); c.translate(32f * side, 20f)
            c.drawOval(12f * side - 14f, 10f, 12f * side + 14f, 24f, if (side < 0) blushL else blushR)
            when (eyes) {
                'o' -> { c.drawCircle(lookX, 0f, 6.5f, ink); c.drawCircle(lookX + 2f, -2f, 1.6f, shine) }
                'h' -> c.drawPath(eyeHappy, inkLine)
                else -> c.drawPath(eyeClosed, inkLine)
            }
            c.restore()
        }
        // boca solo cuando se aleja (de cerca solo se ven ojos y mejillas)
        if (arms) {
            val talking = t < sayUntil || (askNeed != null && t < askUntil)
            val p = when {
                askNeed == Need.HAMBRE -> mWavy
                mood == Needs.Mood.TRISTE -> mFrown
                else -> mSmile
            }
            if (talking && sin(t * 14f) > .2f) c.drawOval(-5f, 36f, 5f, 46f, ink) else c.drawPath(p, mouthLine)
        }
        c.restore()
    }

    // ---------- bocadillo y botones ----------
    private val bubble = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEEFFFAF4.toInt() }
    private val bubbleText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF46322C.toInt(); textAlign = Paint.Align.CENTER }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private fun drawBubble(c: Canvas, text: String, a: Float) {
        bubbleText.textSize = X(20f)
        val bw = bubbleText.measureText(text) + X(32f)
        bubble.alpha = (a * 238).toInt(); bubbleText.alpha = (a * 255).toInt()
        c.drawRoundRect(X(233f) - bw / 2, X(122f), X(233f) + bw / 2, X(160f), X(19f), X(19f), bubble)
        c.drawText(text, X(233f), X(148f), bubbleText)
    }
    private fun drawButton(c: Canvas, b: Bitmap, x: Float, y: Float, col: Int, a: Float) {
        bubble.alpha = (a * 238).toInt(); c.drawCircle(X(x), X(y), X(30f), bubble)
        ring.color = col; ring.alpha = (a * 255).toInt(); ring.strokeWidth = X(4f); c.drawCircle(X(x), X(y), X(30f), ring)
        val s = X(36f); val hh = s * b.height / b.width
        img.alpha = (a * 255).toInt(); dst.set(X(x) - s / 2, X(y) - hh / 2, X(x) + s / 2, X(y) + hh / 2); c.drawBitmap(b, null, dst, img); img.alpha = 255
    }

    // ---------- dibujo ----------
    override fun render(canvas: Canvas, bounds: Rect, zonedDateTime: ZonedDateTime, sharedAssets: Assets) {
        w = bounds.width().toFloat(); h = bounds.height().toFloat(); u = w / 466f
        val t = now(); val dt = (t - last).coerceIn(0f, .1f); last = t
        val ambient = renderParameters.drawMode == DrawMode.AMBIENT
        if (t - lastReload > 30f) { s = Needs.load(ctx); lastReload = t }
        if (far && t > askUntil && t > sayUntil) back()
        farT += ((if (far && !ambient) 1f else 0f) - farT) * min(1f, dt * 6f)

        if (ambient) canvas.drawColor(Color.BLACK) else drawSky(canvas, dt, t, zonedDateTime)
        drawTime(canvas, zonedDateTime, ambient)

        // de cerca (cabeza grande, ojos y mejillas) → lejos (plano medio, más pequeño)
        val k = X(2.7f * .574f + (2.2f - 2.7f) * .574f * farT)
        val eyesY = X(424f + (330f - 424f) * farT)
        drawEko(canvas, X(233f), eyesY, k, t, ambient, farT > .3f)

        if (!ambient && farT > .5f) {
            val a = ((farT - .5f) * 2f).coerceIn(0f, 1f)
            val line = when { t < sayUntil -> sayLine; askNeed != null -> askLine; else -> "¿Qué hacemos?" }
            drawBubble(canvas, line, a)
            val left = when (askNeed) { Need.JUEGO -> bBall; Need.SUENO -> bZ; else -> bCookie }
            drawButton(canvas, left, 70f, 300f, 0xFFF0A35E.toInt(), a)
            drawButton(canvas, bHeart, 396f, 300f, 0xFFF2907E.toInt(), a)
        }
    }

    override fun renderHighlightLayer(canvas: Canvas, bounds: Rect, zonedDateTime: ZonedDateTime, sharedAssets: Assets) {}
}
