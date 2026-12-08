package app.drobr.eko.watch

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.LightingColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * El mundo de Eko en la pantalla redonda: el valle del PC en miniatura, con cielo y luz según la hora real,
 * nieve en invierno y Eko paseando por el camino. Todo se coloca en una pantalla de referencia de 466 px.
 *
 * Gestos: tocar o frotar a Eko = mimos · girar la corona o deslizar hacia arriba desde abajo = menú.
 */
class EkoView(ctx: Context) : View(ctx) {

    private var s: Needs.State = Needs.load(ctx)

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    // ---------- escala ----------
    private var w = 0f; private var h = 0f; private var u = 1f
    private fun X(v: Float) = v * u

    // ---------- arte ----------
    private fun art(n: String): Bitmap = context.assets.open("art/$n").use { BitmapFactory.decodeStream(it) }
    private val bFar = art("hills-far.webp"); private val bMid = art("hills-mid.webp"); private val bGround = art("ground.webp")
    private val bCloud = art("cloud.webp"); private val bSun = art("sun.webp"); private val bMoon = art("moon.webp")
    private val bHouse = art("house.webp"); private val bLamp = art("lamp.webp"); private val bBush = art("bush.webp")
    private val bScarf = art("scarf.webp")
    private val bMug = art("mug.webp"); private val bBook = art("book.webp"); private val bPopcorn = art("popcorn.webp")
    private val bUmbrella = art("umbrella.webp"); private val bNightcap = art("nightcap.webp")
    private val bCookie = art("cookie.webp"); private val bBall = art("ball.webp"); private val bHeart = art("fx-heart.webp"); private val bZ = art("z.webp")
    private val bSanta = art("hat-santa.webp"); private val bPumpkin = art("hat-pumpkin.webp"); private val bParty = art("hat-party.webp")

    private val img = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val imgLit = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val src = Rect(); private val dst = RectF()

    /** Dibuja una imagen con su esquina en (x, y) y ancho wr, en unidades de referencia. */
    private fun put(c: Canvas, b: Bitmap, x: Float, y: Float, wr: Float, p: Paint = img) {
        dst.set(X(x), X(y), X(x + wr), X(y + wr * b.height / b.width))
        c.drawBitmap(b, null, dst, p)
    }

    /** Un trozo de una tira panorámica del valle (3200 px de ancho). */
    private fun strip(c: Canvas, b: Bitmap, scale: Float, x0: Float, y: Float) {
        src.set((x0 / scale).toInt(), 0, ((x0 + 466f) / scale).toInt().coerceAtMost(b.width), b.height)
        dst.set(0f, X(y), w, X(y + b.height * scale))
        c.drawBitmap(b, src, dst, img)
    }

    override fun onSizeChanged(nw: Int, nh: Int, ow: Int, oh: Int) {
        w = nw.toFloat(); h = nh.toFloat(); u = w / 466f
        k = X(178f) / 310f
        text.textSize = X(20f)
        small.textSize = X(14f)
        lampLight.shader = RadialGradient(X(108f), X(170f), X(260f),
            intArrayOf(0x99FFBA64.toInt(), 0x40FFBA64, 0x00FFBA64), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
        requestFocus()
    }

    // ---------- tiempo del mundo ----------
    private val SUNRISE = floatArrayOf(8.4f, 8f, 7.4f, 7.7f, 7f, 6.8f, 7f, 7.5f, 7.9f, 8.3f, 7.8f, 8.2f)
    private val SUNSET = floatArrayOf(18f, 18.7f, 19.3f, 20.9f, 21.4f, 21.8f, 21.8f, 21.3f, 20.5f, 19.7f, 18.1f, 17.9f)
    private var night = 0f; private var dusk = 0f; private var dayP = .5f; private var nightP = .5f; private var winter = false
    private var wx = Weather.Now(Weather.Sky.CLEAR, 15f, false)
    private var cold = false; private var chilly = false; private var frosty = false; private var gloom = 0f
    private var month = 0; private var day = 1; private var dow = 1; private var hour = 12f
    private val rainy get() = wx.sky == Weather.Sky.RAIN || wx.sky == Weather.Sky.STORM
    private var lastN = -1f

    private fun updateTime() {
        val cal = Calendar.getInstance()
        val m = cal.get(Calendar.MONTH)
        val hr = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60f
        val rise = SUNRISE[m]; val set = SUNSET[m]
        night = when {
            hr < rise - .5f || hr > set + 1f -> 1f
            hr < rise + .5f -> 1f - (hr - (rise - .5f))          // amanecer
            hr > set -> hr - set                                    // anochecer
            else -> 0f
        }.coerceIn(0f, 1f)
        dusk = (1f - abs(night - .5f) * 2f).coerceIn(0f, 1f) * if (hr > 12) 1f else .6f
        dayP = ((hr - rise) / (set - rise)).coerceIn(0f, 1f)
        val nl = 24f - (set - rise)
        nightP = (((hr - set + 24f) % 24f) / nl).coerceIn(0f, 1f)
        winter = m == 11 || m <= 1
        month = m; day = cal.get(Calendar.DAY_OF_MONTH); dow = cal.get(Calendar.DAY_OF_WEEK); hour = hr
        wx = Weather.read(context)
        cold = if (wx.known) wx.temp < 12f else winter
        chilly = if (wx.known) wx.temp < 9f else winter
        frosty = if (wx.known) wx.temp < 5f || wx.sky == Weather.Sky.SNOW else winter
        gloom = when (wx.sky) { Weather.Sky.OVERCAST, Weather.Sky.FOG -> .35f; Weather.Sky.RAIN, Weather.Sky.SNOW -> .5f; Weather.Sky.STORM -> .65f; else -> 0f }
        lastN = night; tintAll()
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(sh: Int) = (((a shr sh) and 255) + (((b shr sh) and 255) - ((a shr sh) and 255)) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** Luz del ambiente: de día normal (con escarcha en invierno), de noche penumbra azulada. */
    private fun tintAll() {
        val mul = mix(mix(0xFFFFFF, 0xB0B4BE, gloom), 0x7480A8, night)
        val frost = if (frosty) (22 * (1 - night)).toInt() else 0
        val add = (frost shl 16) or (frost shl 8) or (frost + 4)
        val f = LightingColorFilter(mul, add)
        img.colorFilter = f
        val fe = LightingColorFilter(mix(0xFFFFFF, 0x8E96BE, night), 0)
        for (p in listOf(headPaint, bodyPaint, armPaint, armPaintR, legPaintL, legPaintR)) p.colorFilter = fe
        scarfPaint.colorFilter = fe
    }

    // ---------- cielo ----------
    private val sky = Paint()
    private var skyAt = -1f
    private val stars = List(60) { floatArrayOf(Random.nextFloat() * 466f, Random.nextFloat() * 230f, .6f + Random.nextFloat() * 1.4f, Random.nextFloat() * 6f) }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clouds = arrayOf(floatArrayOf(45f, 40f, 140f, 6f), floatArrayOf(330f, 105f, 90f, 9f), floatArrayOf(190f, 70f, 120f, 5f), floatArrayOf(-80f, 120f, 100f, 7f))

    private fun drawSky(c: Canvas, t: Float, dt: Float) {
        if (abs(skyAt - night - dusk - gloom * 3f) > .005f) {
            skyAt = night + dusk + gloom * 3f
            var top = mix(mix(0x96C4E8, 0xA4AEBC, gloom), 0x282E5C, night); var bot = mix(mix(0xFADEC8, 0xCACCD2, gloom), 0x7A628C, night)
            bot = mix(bot, 0xF5AA82, dusk * .7f); top = mix(top, 0x6C78B4, dusk * .4f)
            sky.shader = LinearGradient(0f, 0f, 0f, X(330f), top, bot, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w, X(330f), sky)
        if (night > 0f) for (st in stars) {
            starPaint.color = 0xFFFFFAE6.toInt()
            starPaint.alpha = (night * (150 + 100 * sin(t * 1.3f + st[3]))).toInt().coerceIn(0, 255)
            c.drawCircle(X(st[0]), X(st[1]), X(st[2]), starPaint)
        }
        // sol y luna recorren el cielo según la hora
        if (night < 1f) {
            val sx = 40f + dayP * 340f; val sy = 150f - sin(PI.toFloat() * dayP) * 105f
            glow(c, sx + 40f, sy + 40f, 70f, 0xFFECAA, (1 - night) * .35f)
            plainA.alpha = ((1 - night) * (1 - gloom * 1.3f).coerceIn(0f, 1f) * 255).toInt(); put(c, bSun, sx, sy, 80f, plainA)
        }
        if (night > 0f) {
            val mx = 40f + nightP * 340f; val my = 150f - sin(PI.toFloat() * nightP) * 95f
            glow(c, mx + 29f, my + 33f, 60f, 0xFFF0C8, night * .3f)
            plainA.alpha = (night * 255).toInt(); put(c, bMoon, mx, my, 58f, plainA)
        }
        val nClouds = when (wx.sky) { Weather.Sky.CLEAR -> 1; Weather.Sky.CLOUDS -> 2; else -> 4 }
        for ((ci, cl) in clouds.withIndex()) {
            if (ci >= nClouds) break
            cl[0] += cl[3] * dt
            if (cl[0] > 480f) cl[0] = -cl[2]
            put(c, bCloud, cl[0], cl[1], cl[2])
        }
    }
    private val plain = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val plainA = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val glowP = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.SCREEN }
    private fun glow(c: Canvas, x: Float, y: Float, r: Float, rgb: Int, a: Float) {
        if (a <= 0.01f) return
        val col = ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or rgb
        glowP.shader = RadialGradient(X(x), X(y), X(r), intArrayOf(col, col and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        c.drawCircle(X(x), X(y), X(r), glowP)
    }

    // ---------- paisaje ----------
    private val lampLight = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.SCREEN }

    private fun drawLand(c: Canvas) {
        strip(c, bFar, .9f, 820f, 145f)
        strip(c, bMid, .95f, 1500f, 179f)
        put(c, bHouse, 268f, 138f, 230f)
        strip(c, bGround, 1f, 1300f, 302f)
        put(c, bBush, -30f, 330f, 110f)
        // farola: el poste se oscurece con la noche, la luz de arriba no
        put(c, bLamp, 83f, 126f, 50f)
        if (night > .3f) {
            src.set(0, 0, bLamp.width, (bLamp.height * .2f).toInt())
            dst.set(X(83f), X(126f), X(133f), X(126f + 50f * bLamp.height / bLamp.width * .2f))
            plainA.alpha = (((night - .3f) / .7f) * 255).toInt(); c.drawBitmap(bLamp, src, dst, plainA)
        }
    }

    /** Luces de la noche: halo de la farola sobre el entorno, ventana y farolillos de la casa. */
    private fun drawLights(c: Canvas) {
        val n = ((night - .3f) / .7f).coerceIn(0f, 1f)
        if (n <= 0f) return
        lampLight.alpha = (n * 255).toInt()
        c.drawCircle(X(108f), X(170f), X(260f), lampLight)
        glow(c, 108f, 162f, 60f, 0xFFD682, n * .55f)
    }

    /** Luces de la casa: van detrás de Eko (si pasa por delante, las tapa). */
    private fun drawHouseLights(c: Canvas) {
        val n = ((night - .3f) / .7f).coerceIn(0f, 1f)
        if (n <= 0f) return
        glow(c, 413f, 279f, 30f, 0xFFC86E, n * .7f)
        glow(c, 413f, 279f, 11f, 0xFFC86E, n * .9f)
        glow(c, 287f, 247f, 13f, 0xFFC86E, n * .85f)
        glow(c, 340f, 178f, 13f, 0xFFC86E, n * .85f)
        glow(c, 330f, 300f, 22f, 0xFFC86E, n * .35f)
    }

    // humo de la chimenea
    private val smoke = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun drawSmoke(c: Canvas, t: Float) {
        if (!cold && night < .5f) return
        for (i in 0..5) {
            val ph = (t * .12f + i / 6f) % 1f
            smoke.shader = null
            smoke.color = mix(0xE6E8F0, 0x9AA0BC, night)
            smoke.alpha = ((1 - ph) * 70).toInt()
            c.drawCircle(X(410f + sin(ph * 5f + i) * 6f + ph * 14f), X(160f - ph * 90f), X(6f + ph * 14f), smoke)
        }
    }

    // nieve
    private val flakes = List(80) { floatArrayOf(Random.nextFloat() * 466f, Random.nextFloat() * 466f, 1.2f + Random.nextFloat() * 1.8f, Random.nextFloat() * 6f) }
    private val flakeP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val drops = List(70) { floatArrayOf(Random.nextFloat() * 466f, Random.nextFloat() * 466f, 8f + Random.nextFloat() * 8f) }
    private val dropP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99C8D4E6.toInt(); strokeCap = Paint.Cap.ROUND }
    private fun drawRain(c: Canvas, dt: Float) {
        if (!rainy) return
        dropP.strokeWidth = X(1.4f)
        for (d in drops) {
            d[1] += 520f * dt; d[0] -= 90f * dt
            if (d[1] > 470f) { d[1] = -10f; d[0] = Random.nextFloat() * 520f }
            c.drawLine(X(d[0]), X(d[1]), X(d[0] + 3f), X(d[1] - d[2]), dropP)
        }
    }

    private fun drawSnow(c: Canvas, t: Float, dt: Float) {
        if (wx.sky != Weather.Sky.SNOW) return
        for (f in flakes) {
            f[1] += (14f + f[2] * 9f) * dt
            f[0] += sin(t * .8f + f[3]) * 8f * dt
            if (f[1] > 470f) { f[1] = -5f; f[0] = Random.nextFloat() * 466f }
            // los copos que pasan cerca de la farola brillan cálidos
            val near = ((1f - hypot(f[0] - 108f, f[1] - 200f) / 110f).coerceIn(0f, 1f)) * ((night - .3f) / .7f).coerceIn(0f, 1f)
            flakeP.color = mix(0xFFFFFF, 0xFFE4B4, near)
            flakeP.alpha = 200
            c.drawCircle(X(f[0]), X(f[1]), X(f[2] + near), flakeP)
        }
    }

    // ---------- Eko (las mismas formas del SVG del PC) ----------
    private var k = 1f
    private fun clay(l: Float, t: Float, bw: Float, bh: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(l + bw * .35f, t + bh * .28f, max(bw, bh) * .85f,
            intArrayOf(0xFFFFFAF5.toInt(), 0xFFEFE2D8.toInt(), 0xFFC7B0A2.toInt()), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
    }
    private fun soft(x: Float, y: Float, rad: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(x, y, rad, intArrayOf(color, color and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
    }
    private val headPath = Path().apply {
        moveTo(-100f, 8f); cubicTo(-100f, -80f, -50f, -104f, 0f, -104f); cubicTo(50f, -104f, 100f, -80f, 100f, 8f)
        cubicTo(100f, 44f, 70f, 58f, 0f, 58f); cubicTo(-70f, 58f, -100f, 44f, -100f, 8f); close()
    }
    private val bodyRect = RectF(-52f, 40f, 52f, 146f)
    private val bodyClip = Path().apply { addRoundRect(bodyRect, 46f, 46f, Path.Direction.CW) }
    private val headPaint = clay(-100f, -104f, 200f, 162f)
    private val bodyPaint = clay(-52f, 40f, 104f, 106f)
    private val armPaint = clay(-74f, 58f, 28f, 68f)
    private val armPaintR = clay(46f, 58f, 28f, 68f)
    private val legPaintL = clay(-36f, 118f, 30f, 58f)
    private val legPaintR = clay(6f, 118f, 30f, 58f)
    private val headHl = soft(-42f, -68f, 36f, 0x73FFFFFF)
    private val bodyHl = soft(-22f, 88f, 26f, 0x59FFFFFF)
    private val neck = soft(0f, 50f, 60f, 0x596B4F43)
    private val shadow = soft(0f, 176f, 70f, 0x552A1A12)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1D1614.toInt() }
    private val inkLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1D1614.toInt(); style = Paint.Style.STROKE; strokeWidth = 2.8f; strokeCap = Paint.Cap.ROUND }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt() }
    private val blush = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cookie = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD9A066.toInt() }
    private val scarfPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val breath = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF4F6FA.toInt() }

    // objetos: uno en la mano y uno en la cabeza, como mucho
    private var hand: Bitmap? = null; private var headProp: Bitmap? = null

    private fun chooseProps() {
        val festive = when {
            month == 0 && day == 24 -> bParty                                   // cumpleaños de Aitor
            (month == 11 && day >= 20) || (month == 0 && day <= 6) -> bSanta    // Navidad
            (month == 9 && day >= 25) || (month == 10 && day == 1) -> bPumpkin  // Halloween
            else -> null
        }
        headProp = if (s.sleeping || s.mood() == Needs.Mood.SUENO) bNightcap else festive
        val busy = s.sleeping || action in setOf("eat", "play", "pet", "joy", "yawn", "stretch", "dance")
        hand = when {
            busy -> if (rainy && !s.sleeping) bUmbrella else null
            rainy -> bUmbrella
            hour >= 7f && hour < 10.5f -> bMug
            night > .6f && (hour >= 19f || hour < 1f) ->
                if (dow == Calendar.FRIDAY || dow == Calendar.SATURDAY) bPopcorn else bBook
            else -> null
        }
    }
    private fun img(c: Canvas, b: Bitmap, l: Float, t: Float, r: Float, btm: Float) { dst.set(l, t, r, btm); c.drawBitmap(b, null, dst, scarfPaint) }

    // paseo
    private var ekoX = 215f; private var target = 215f; private var walkWait = 3f; private var walking = false; private var legPh = 0f

    private fun walk(dt: Float) {
        val busy = s.sleeping || (action.isNotEmpty() && action != "play") || hand == bBook || hand == bPopcorn
        if (hand == bBook || hand == bPopcorn) { target = 175f; if (abs(target - ekoX) > 2f) { ekoX += (target - ekoX).coerceIn(-24f * dt, 24f * dt); legPh += dt * 8f; walking = true; return } }
        if (action == "play") target = ballX.coerceIn(150f, 340f)
        else if (!busy) {
            walkWait -= dt
            if (walkWait <= 0f && !walking) {
                walkWait = 4f + Random.nextFloat() * 6f
                val r = Random.nextFloat()
                when {
                    r < .25f -> play("sit", 7f + Random.nextFloat() * 6f)                                   // se sienta a descansar
                    r < .37f -> play("stretch", 2.4f)                                                       // se estira
                    r < .52f && s.mood() == Needs.Mood.CONTENTO -> play("dance", 3f)                        // baila si está contento
                    else -> target = 150f + Random.nextFloat() * 190f
                }
            }
        }
        val d = target - ekoX
        walking = !busy && abs(d) > 2f
        if (walking) {
            val sp = if (action == "play") 70f else 24f
            ekoX += d.coerceIn(-sp * dt, sp * dt)
            legPh += dt * (if (action == "play") 14f else 8f)
        }
    }

    private fun drawEko(c: Canvas, t: Float) {
        val mood = s.mood()
        var bob = 0f; var squash = 1f + sin(t * 2.2f) * .015f; var tilt = sin(t * .7f) * 2.5f
        var armL = 4f; var armR = -4f; var headDy = 0f
        var eyes = 'o'; var blushA = .25f; var lookX = 0f; var lookY = 0f
        when (mood) {
            Needs.Mood.CONTENTO -> { eyes = if (sin(t * .5f) > .3f) 'h' else 'o'; blushA = .55f; armL = 10f; armR = -10f }
            Needs.Mood.TRISTE -> { headDy = 7f; armL = -3f; armR = 3f; eyes = 'm'; squash = 1f + sin(t * 1.2f) * .01f; tilt = 4f }
            Needs.Mood.HAMBRE -> { armL = -28f; armR = 28f; lookY = -2f; tilt = sin(t * 1.5f) * 4f }
            Needs.Mood.ABURRIDO -> { tilt = 10f + sin(t * .6f) * 3f; eyes = 'm'; armL = 0f; armR = 0f }
            Needs.Mood.SUENO -> { eyes = 'm'; tilt = sin(t * .5f) * 6f; headDy = 3f }
            Needs.Mood.DORMIDO -> { eyes = 'c'; tilt = 8f; squash = 1f + sin(t * 1f) * .025f; headDy = 4f }
            else -> {}
        }
        var legL = 0f; var legR = 0f; var sitDy = 0f
        if (walking) {
            legL = sin(legPh) * 5f; legR = -sin(legPh) * 5f
            bob = -abs(sin(legPh)) * 3f
            val dir = if (target > ekoX) 1f else -1f
            tilt = dir * 5f; lookX = dir * 2f
            armL = 4f + sin(legPh) * 12f; armR = -4f + sin(legPh) * 12f
        }
        if (eyes == 'o' && t > nextBlink) { if (t > nextBlink + .13f) nextBlink = t + 2.5f + Random.nextFloat() * 3f else eyes = 'c' }
        when (action) {
            "eat" -> { eyes = 'h'; bob = sin(t * 14f) * 2f; armL = -35f; armR = 35f; blushA = .5f }
            "pet" -> { eyes = 'h'; blushA = 1f; tilt = sin(t * 8f) * 5f; squash = 1f + sin(t * 10f) * .03f }
            "joy" -> { eyes = 'h'; blushA = .8f; bob = -abs(sin((actionEnd - t) * 7f)) * 22f; armL = 70f; armR = -70f }
            "play" -> { lookY = ((ballY - 300f) / 100f).coerceIn(-1f, 1f) * 2.5f; if (!walking) { armL = 15f; armR = -15f } }
            "yawn" -> { eyes = 'c'; armL = 40f; armR = -40f; squash = 1.04f }
            "sit" -> { sitDy = 28f * ((t - actionStart) / .4f).coerceIn(0f, 1f) * ((actionEnd - t) / .4f).coerceIn(0f, 1f); armL = -15f; armR = 15f }
            "stretch" -> {
                val e = sin(PI.toFloat() * ((t - actionStart) / (actionEnd - actionStart)).coerceIn(0f, 1f))
                armL = 150f * e; armR = -150f * e; squash = 1f + .06f * e; tilt = 0f; if (e > .5f) eyes = 'c'
            }
            "dance" -> { bob = -abs(sin(t * 6f)) * 6f; tilt = sin(t * 6f) * 8f; armL = 60f + sin(t * 6f) * 30f; armR = -60f + sin(t * 6f) * 30f; eyes = 'h'; blushA = .6f }
            "wave" -> { armR = -140f + sin(t * 12f) * 20f; eyes = 'h'; blushA = .5f }
        }

        var shiver = 0f
        if (chilly && !s.sleeping) {
            blushA = max(blushA, .6f)
            val ph = t % 7f
            if (ph < .6f && action.isEmpty()) { shiver = sin(t * 60f) * 1.6f; armL = -10f; armR = 10f }
        }
        when (hand) {
            bMug -> { armR = -40f }
            bBook, bPopcorn -> { armL = -30f; armR = 30f; lookY = 3f; lookX = 0f }
            bUmbrella -> { armR = -30f }
        }

        c.save()
        // pies sobre el camino (y = 364 de referencia)
        c.translate(X(ekoX), X(364f) - 176f * k)
        c.scale(k, k)
        c.drawOval(-72f, 166f, 72f, 186f, shadow)
        c.translate(shiver, bob)
        if (hand == bUmbrella) { c.save(); c.translate(86f, 8f); c.rotate(-10f); img(c, bUmbrella, -104f, -176f, 96f, 6f); c.restore() }
        val legTop = 118f + sitDy * .8f
        c.drawRoundRect(-36f, legTop + min(0f, legL), -6f, 176f + min(0f, legL), 15f, 15f, legPaintL)
        c.drawRoundRect(6f, legTop + min(0f, legR), 36f, 176f + min(0f, legR), 15f, 15f, legPaintR)
        c.save(); c.translate(0f, sitDy); c.scale(1f, squash, 0f, 176f)
        c.save(); c.rotate(12f + armL, -52f, 62f); c.drawOval(-74f, 58f, -46f, 126f, armPaint); c.restore()
        c.save(); c.rotate(-12f + armR, 52f, 62f); c.drawOval(46f, 58f, 74f, 126f, armPaintR); c.restore()
        if (hand == bMug) {
            // la taza va en la mano derecha, siempre derecha
            val a = Math.toRadians((-12f + armR).toDouble())
            val hx = 52f + (8f * cos(a) - 62f * sin(a)).toFloat(); val hy = 62f + (8f * sin(a) + 62f * cos(a)).toFloat()
            img(c, bMug, hx - 30f, hy - 40f, hx + 14f, hy + 11f)
        }
        c.drawRoundRect(bodyRect, 46f, 46f, bodyPaint)
        c.save(); c.clipPath(bodyClip); c.drawOval(-36f, 62f, -8f, 114f, bodyHl); c.drawOval(-62f, 35f, 62f, 65f, neck); c.restore()
        if (cold) img(c, bScarf, -49f, 10f + headDy * .5f, 51f, 135f + headDy * .5f)
        c.save(); c.translate(0f, headDy); c.rotate(tilt, 0f, 50f)
        c.drawPath(headPath, headPaint)
        c.drawOval(-76f, -81f, -8f, -55f, headHl)
        drawEye(c, -32f, 20f, eyes, lookX, lookY, blushA, -1f)
        drawEye(c, 32f, 20f, eyes, lookX, lookY, blushA, 1f)
        if (action == "eat") { val cs = 17f * ((actionEnd - t) / 1.6f).coerceIn(0f, 1f); img(c, bCookie, -cs, 64f - cs, cs, 64f + cs) }
        // vaho al respirar cuando hace frío
        if (chilly && !s.sleeping) {
            for (i in 0..1) {
                val ph = ((t * .45f) + i * .5f) % 1f
                if (ph < .7f) {
                    breath.alpha = ((1f - ph / .7f) * 150 * (1f - night * .4f)).toInt()
                    c.drawCircle(14f + ph * 34f, 44f - ph * 26f, 5f + ph * 13f, breath)
                }
            }
        }
        when (headProp) {
            bNightcap -> img(c, bNightcap, -104f, -216f, 168f, -21f)
            bSanta -> img(c, bSanta, -104f, -207f, 164f, -28f)
            bPumpkin -> img(c, bPumpkin, -107f, -211f, 107f, -30f)
            bParty -> { c.save(); c.translate(36f, -86f); c.rotate(18f); img(c, bParty, -50f, -127f, 50f, 0f); c.restore() }
        }
        c.restore()
        when (hand) {
            bBook -> img(c, bBook, -46f, 78f, 46f, 126.6f)
            bPopcorn -> img(c, bPopcorn, -31f, 70f, 31f, 143.8f)
        }
        c.restore()
        if (s.sleeping) {
            small.color = 0xFFFFFFFF.toInt()
            for (i in 0..2) {
                val ph = (t * .35f + i / 3f) % 1f
                small.alpha = ((1 - ph) * 220).toInt()
                small.textSize = 16f + ph * 16f
                c.drawText("z", 70f + ph * 30f, -90f - ph * 60f, small)
            }
            small.textSize = X(14f); small.alpha = 255
        }
        c.restore()
    }

    private fun drawEye(c: Canvas, x: Float, y: Float, e: Char, lx: Float, ly: Float, blushA: Float, side: Float) {
        c.save(); c.translate(x, y)
        if (blushA > 0f) {
            blush.shader = RadialGradient(12f * side, 17f, 13f, intArrayOf(0xFFF2907E.toInt(), 0x00F2907E), null, Shader.TileMode.CLAMP)
            blush.alpha = (blushA * 200).toInt()
            c.drawOval(12f * side - 14f, 10f, 12f * side + 14f, 24f, blush)
        }
        when (e) {
            'o' -> { c.drawCircle(lx, ly, 6.5f, ink); c.drawCircle(lx + 2f, ly - 2f, 1.6f, shine) }
            'h' -> c.drawPath(Path().apply { moveTo(-7f, 2f); quadTo(0f, -7f, 7f, 2f) }, inkLine)
            'c' -> c.drawPath(Path().apply { moveTo(-7f, 0f); quadTo(0f, 5f, 7f, 0f) }, inkLine)
            'm' -> {
                c.drawPath(Path().apply { moveTo(-6.8f, -.6f); arcTo(-6.8f, -7.4f, 6.8f, 6.2f, 180f, -180f, false); close() }, ink)
                c.drawLine(-8f, -.9f, 8f, -.9f, inkLine)
            }
        }
        c.restore()
    }

    // ---------- bocadillo ----------
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF46322C.toInt(); textAlign = Paint.Align.CENTER }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val bubble = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFAF4.toInt() }
    private var say = ""; private var sayEnd = 0f

    private fun drawSay(c: Canvas, t: Float) {
        val a = min(1f, (sayEnd - t) * 2f)
        val words = say.split(" "); val lines = ArrayList<String>(); var cur = ""
        for (wd in words) {
            val nx = if (cur.isEmpty()) wd else "$cur $wd"
            if (text.measureText(nx) > X(250f) && cur.isNotEmpty()) { lines += cur; cur = wd } else cur = nx
        }
        if (cur.isNotEmpty()) lines += cur
        val ls = lines.take(2)
        val bw = ls.maxOf { text.measureText(it) } + X(30f)
        val lh = text.textSize * 1.25f
        val bh = lh * ls.size + X(14f)
        val cx = X(ekoX.coerceIn(160f, 306f)); val bottom = X(192f)
        bubble.alpha = (a * 230).toInt(); text.alpha = (a * 255).toInt()
        c.drawRoundRect(cx - bw / 2, bottom - bh, cx + bw / 2, bottom, X(18f), X(18f), bubble)
        var y = bottom - bh + X(7f) + text.textSize
        for (ln in ls) { c.drawText(ln, cx, y, text); y += lh }
    }

    // aviso pequeño cuando una necesidad es urgente
    private val needEmoji = arrayOf("🍪", "⚽", "💗", "🌙")
    private fun drawUrgent(c: Canvas, t: Float) {
        if (s.sleeping || menuOpen || t < sayEnd) return
        val n = s.lowest(); if (s[n] > 25f) return
        val pulse = 1f + sin(t * 4f) * .08f
        val x = X(ekoX + 68f); val y = X(206f)
        bubble.alpha = 220; c.drawCircle(x, y, X(17f) * pulse, bubble)
        small.alpha = 255; small.textSize = X(17f); c.drawText(needEmoji[n.ordinal], x, y + X(6f), small); small.textSize = X(14f)
    }

    // ---------- menú (corona o deslizar hacia arriba) ----------
    private var menuOpen = false; private var menuUntil = 0f; private var sel = 0; private var lastRot = 0f
    private val labels = arrayOf("Comer", "Jugar", "Mimos", "Dormir")
    private val ringCol = intArrayOf(0xFFF0A35E.toInt(), 0xFF7FC4D8.toInt(), 0xFFF2907E.toInt(), 0xFFA99BE0.toInt())
    private val menuAng = floatArrayOf(200f, 250f, 290f, 340f)
    private val dim = Paint().apply { color = 0x6E14101E }
    private val btnFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEBFFFAF4.toInt() }
    private val btnRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val zPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 900, false) }
    private val meter = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

    private fun optPos(i: Int): Pair<Float, Float> {
        val a = Math.toRadians(menuAng[i].toDouble())
        return Pair(X(233f + 175f * cos(a).toFloat()), X(233f + 175f * sin(a).toFloat()))
    }

    private fun openMenu() { menuOpen = true; menuUntil = now() + 5f; petting = false }

    private fun drawMenu(c: Canvas, t: Float) {
        if (!menuOpen) return
        if (t > menuUntil) { menuOpen = false; return }
        c.drawRect(0f, 0f, w, h, dim)
        for (i in 0..3) {
            val (x, y) = optPos(i)
            val on = i == sel
            val r = X(if (on) 40f else 34f)
            val off = s.sleeping && i != 3
            btnFill.alpha = if (off) 110 else 225
            c.drawCircle(x, y, r, btnFill)
            btnRing.color = ringCol[i]; btnRing.strokeWidth = X(if (on) 5f else 2.5f); btnRing.alpha = if (on) 255 else 140
            c.drawCircle(x, y, r, btnRing)
            run {
                val ic = when (i) { 0 -> bCookie; 1 -> bBall; 2 -> bHeart; else -> if (s.sleeping) bSun else bZ }
                val isz = r * (if (i == 2) 1.1f else 1.25f); val ih = isz * ic.height / ic.width
                plainA.alpha = if (off) 90 else 255
                dst.set(x - isz / 2, y - ih / 2, x + isz / 2, y + ih / 2); c.drawBitmap(ic, null, dst, plainA)
            }
            // cuánto lo necesita: el arco se llena con la necesidad cubierta
            meter.color = ringCol[i]; meter.strokeWidth = X(3f); meter.alpha = 160
            c.drawArc(x - r - X(7f), y - r - X(7f), x + r + X(7f), y + r + X(7f), -90f, 360f * s.v[i] / 100f, false, meter)
        }
        // nombre de la opción elegida, en el centro
        val lbl = if (sel == 3 && s.sleeping) "Despertar" else labels[sel]
        text.alpha = 255
        val lw = text.measureText(lbl) + X(28f)
        bubble.alpha = 230
        c.drawRoundRect(X(233f) - lw / 2, X(128f), X(233f) + lw / 2, X(162f), X(17f), X(17f), bubble)
        c.drawText(lbl, X(233f), X(152f), text)
    }

    // ---------- pelota ----------
    private var ballX = 0f; private var ballY = 0f; private var bvx = 0f; private var bvy = 0f; private var catches = 0
    private val ballPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF0A35E.toInt() }
    private val ballHl = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FFFFFF.toInt() }

    private fun stepBall(c: Canvas, dt: Float) {
        bvy += 900f * dt; ballX += bvx * dt; ballY += bvy * dt
        if (ballY > 352f) { ballY = 352f; bvy = -abs(bvy) * .62f; bvx *= .9f; if (abs(bvy) < 40f) bvy = 0f }
        if (ballX < 60f || ballX > 410f) { bvx = -bvx; ballX = ballX.coerceIn(60f, 410f) }
        c.save(); c.rotate(ballX * 3f, X(ballX), X(ballY))
        dst.set(X(ballX - 14f), X(ballY - 14f), X(ballX + 14f), X(ballY + 14f)); c.drawBitmap(bBall, null, dst, img)
        c.restore()
    }

    // ---------- estado y bucle ----------
    private val t0 = System.nanoTime()
    private fun now() = (System.nanoTime() - t0) / 1e9f
    private var last = 0f
    private var action = ""; private var actionEnd = 0f; private var actionStart = 0f
    private var nextBlink = 2f
    private var lastReload = 0f
    private var petAcc = 0f; private var lastGiggle = -9f; private var petting = false; private var lastX = 0f; private var lastY = 0f
    private var downX = 0f; private var downY = 0f

    fun speak(line: String, mood: Voice.Mood = Voice.Mood.NEUTRAL, voice: Boolean = true) {
        say = line; sayEnd = now() + 4.5f
        if (voice) Voice.say(context, line, mood, if (mood == Voice.Mood.SAD) 480f else 540f)
    }
    private fun note(line: String) { say = line; sayEnd = now() + 4f }
    private fun play(a: String, dur: Float) { action = a; actionStart = now(); actionEnd = now() + dur }

    fun greet() {
        s = Needs.load(context)
        val nowMs = System.currentTimeMillis()
        val away = nowMs - s.lastSeen
        s.lastSeen = nowMs; Needs.save(context, s)
        Pulse.clear(context)
        Weather.refresh(context)
        updateTime()
        if (!s.sleeping) play("wave", 1.6f)
        if (away < 10 * 60_000L) return          // lo has mirado hace poco: solo te saluda con la mano
        when {
            s.sleeping -> note("Zzz…")
            away > 3 * 3_600_000L -> { play("joy", 1.4f); Buzz.joy(context); speak(Lines.back(), Voice.Mood.HAPPY) }
            s.mood() != Needs.Mood.NORMAL && s.mood() != Needs.Mood.CONTENTO -> speak(Lines.call(s.lowest()), Voice.Mood.SAD)
            wx.sky == Weather.Sky.SNOW && Random.nextFloat() < .5f -> speak("Mira, ¡nieva!", Voice.Mood.HAPPY)
            rainy && Random.nextFloat() < .4f -> speak("Menos mal que tengo paraguas", Voice.Mood.NEUTRAL)
            month == 0 && day == 24 -> { play("joy", 1.4f); speak("¡Feliz cumpleaños!", Voice.Mood.HAPPY) }
            hour >= 7f && hour < 10.5f && Random.nextFloat() < .4f -> speak("Buenos días… ¿café?", Voice.Mood.NEUTRAL)
            else -> speak(Lines.idle(), Voice.Mood.HAPPY)
        }
    }

    override fun onDraw(c: Canvas) {
        val t = now(); val dt = (t - last).coerceIn(0f, .1f); last = t
        if (t - lastReload > 30f) { s = Needs.load(context); lastReload = t; updateTime() }
        if (lastN < 0f) updateTime()
        if (action.isNotEmpty() && t > actionEnd) { if (action == "play") endPlay(); action = "" }
        chooseProps()
        walk(dt)
        drawSky(c, t, dt)
        drawLand(c)
        drawSmoke(c, t)
        drawHouseLights(c)
        drawEko(c, t)
        if (action == "play") stepBall(c, dt)
        drawSnow(c, t, dt)
        drawRain(c, dt)
        drawLights(c)
        drawUrgent(c, t)
        if (t < sayEnd && !menuOpen) drawSay(c, t)
        drawMenu(c, t)
        postInvalidateOnAnimation()
    }

    // ---------- juego ----------
    private fun startPlay() {
        catches = 0; ballX = ekoX + 60f; ballY = 200f; bvx = -60f; bvy = 0f
        play("play", 12f); speak("¡Atrápala!", Voice.Mood.HAPPY)
    }
    private fun kickBall() {
        catches++
        s = Needs.give(context, Need.JUEGO, 8f)
        Buzz.thanks(context); Voice.giggle(context)
        bvy = -560f; bvx = (Random.nextFloat() - .5f) * 320f
        actionEnd = max(actionEnd, now() + 4f)
    }
    private fun endPlay() {
        s = Needs.load(context)
        if (catches > 0) { Buzz.joy(context); speak(if (catches >= 4) "¡Eres buenísimo!" else Lines.thanks(Need.JUEGO), Voice.Mood.HAPPY) }
        else speak("Jo, otra vez será", Voice.Mood.SAD)
    }

    // ---------- gestos ----------
    private fun onEko(x: Float, y: Float) = hypot(x - X(ekoX), y - X(285f)) < X(92f)

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_SCROLL && e.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            val d = -e.getAxisValue(MotionEvent.AXIS_SCROLL)
            val t = now()
            if (!menuOpen) { openMenu(); lastRot = t; return true }
            if (t - lastRot > .14f && d != 0f) { sel = (sel + (if (d > 0) 1 else -1) + 4) % 4; lastRot = t; Buzz.tick(context) }
            menuUntil = t + 5f
            return true
        }
        return super.onGenericMotionEvent(e)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x; val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x; downY = y
                if (menuOpen) {
                    for (i in 0..3) { val (ox, oy) = optPos(i); if (hypot(x - ox, y - oy) < X(44f)) { menuOpen = false; press(i); return true } }
                    menuOpen = false; return true
                }
                if (action == "play" && hypot(x - X(ballX), y - X(ballY)) < X(34f)) { kickBall(); return true }
                if (onEko(x, y)) {
                    if (s.sleeping) { wake(); return true }
                    petting = true; petAcc = 0f; lastX = x; lastY = y
                }
            }
            MotionEvent.ACTION_MOVE -> {
                // deslizar hacia arriba desde abajo: menú
                if (!menuOpen && downY > h * .72f && downY - y > h * .18f) { openMenu(); return true }
                if (petting) {
                    petAcc += hypot(x - lastX, y - lastY); lastX = x; lastY = y
                    play("pet", .8f)
                    if (petAcc > X(180f)) {
                        petAcc = 0f
                        s = Needs.give(context, Need.CARINO, 5f)
                        if (now() - lastGiggle > 1.3f) { lastGiggle = now(); Voice.giggle(context); Buzz.thanks(context) }
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (petting && petAcc < 8f && action != "pet") { play("pet", .8f); Voice.giggle(context) }
                petting = false
            }
        }
        return true
    }

    private fun wake() {
        s = Needs.load(context); s.sleeping = false; Needs.save(context, s)
        play("yawn", 1.2f); speak(Lines.wake())
    }

    private fun press(i: Int) {
        Pulse.clear(context)
        if (s.sleeping && i != 3) { note("Zzz…"); return }
        when (i) {
            0 -> { s = Needs.give(context, Need.HAMBRE, 30f); play("eat", 1.6f); Voice.nom(context); Buzz.thanks(context); note(Lines.thanks(Need.HAMBRE)) }
            1 -> if (s[Need.SUENO] < 12f) speak("Estoy muy cansado…", Voice.Mood.SAD) else startPlay()
            2 -> { s = Needs.give(context, Need.CARINO, 15f); play("pet", 1.2f); Voice.giggle(context); Buzz.thanks(context); note(Lines.thanks(Need.CARINO)) }
            3 -> if (s.sleeping) wake() else {
                s = Needs.give(context, Need.SUENO, 0f); play("yawn", 1.4f); Voice.yawn(context); note(Lines.thanks(Need.SUENO))
            }
        }
    }
}
