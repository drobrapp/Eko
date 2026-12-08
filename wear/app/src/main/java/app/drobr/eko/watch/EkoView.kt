package app.drobr.eko.watch

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Eko en la pantalla redonda. Es el mismo Eko del PC (las mismas formas del SVG: cabeza, cuerpo, brazos,
 * piernas, ojos y rubor) dibujado por código y animado pieza a pieza.
 */
class EkoView(ctx: Context) : View(ctx) {

    private var s: Needs.State = Needs.load(ctx)

    // ---------- geometría de pantalla ----------
    private var w = 0f; private var h = 0f; private var r = 0f; private var cx = 0f
    private var k = 1f; private var ox = 0f; private var oy = 0f

    override fun onSizeChanged(nw: Int, nh: Int, ow: Int, oh: Int) {
        w = nw.toFloat(); h = nh.toFloat(); r = min(w, h) / 2; cx = w / 2
        k = h * 0.44f / 310f
        ox = cx; oy = h * 0.47f - 36f * k
        text.textSize = r * 0.085f
        emoji.textSize = r * 0.11f
    }

    // ---------- pinturas (en coordenadas del SVG) ----------
    private fun clay(l: Float, t: Float, bw: Float, bh: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(l + bw * .35f, t + bh * .28f, max(bw, bh) * .85f,
            intArrayOf(0xFFFFFAF5.toInt(), 0xFFEFE2D8.toInt(), 0xFFC7B0A2.toInt()), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
    }
    private fun soft(x: Float, y: Float, rad: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(x, y, rad, intArrayOf(color, color and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
    }

    private val headPath = Path().apply {
        moveTo(-100f, 8f)
        cubicTo(-100f, -80f, -50f, -104f, 0f, -104f)
        cubicTo(50f, -104f, 100f, -80f, 100f, 8f)
        cubicTo(100f, 44f, 70f, 58f, 0f, 58f)
        cubicTo(-70f, 58f, -100f, 44f, -100f, 8f)
        close()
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
    private val floor = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1AFFFFFF }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1D1614.toInt() }
    private val inkLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1D1614.toInt(); style = Paint.Style.STROKE; strokeWidth = 2.8f; strokeCap = Paint.Cap.ROUND
    }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt() }
    private val blush = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cookie = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD9A066.toInt() }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF3ECE6.toInt(); textAlign = Paint.Align.CENTER }
    private val emoji = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val btn = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ballPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF0A35E.toInt() }

    private val needColor = intArrayOf(0xFFF0A35E.toInt(), 0xFF7FC4D8.toInt(), 0xFFF2907E.toInt(), 0xFFA99BE0.toInt())
    private val icons = arrayOf("🍪", "⚽", "💗", "🌙")

    // ---------- estado de animación ----------
    private val t0 = System.nanoTime()
    private fun now() = (System.nanoTime() - t0) / 1e9f
    private var action = ""; private var actionEnd = 0f
    private var nextBlink = 2f
    private var say = ""; private var sayEnd = 0f
    private var lastReload = 0f
    private var petAcc = 0f; private var lastGiggle = -9f; private var petting = false; private var lastX = 0f; private var lastY = 0f
    // pelota
    private var bx = 0f; private var by = 0f; private var vx = 0f; private var vy = 0f; private var catches = 0

    fun speak(line: String, mood: Voice.Mood = Voice.Mood.NEUTRAL, voice: Boolean = true) {
        say = line; sayEnd = now() + 4.5f
        if (voice) Voice.say(context, line, mood, if (mood == Voice.Mood.SAD) 480f else 540f)
    }

    fun greet() {
        s = Needs.load(context)
        val nowMs = System.currentTimeMillis()
        val away = nowMs - s.lastSeen
        s.lastSeen = nowMs; Needs.save(context, s)
        Pulse.clear(context)
        when {
            s.sleeping -> say("Zzz…", false)
            away > 3 * 3_600_000L -> { play("joy", 1.4f); Buzz.joy(context); speak(Lines.back(), Voice.Mood.HAPPY) }
            s.mood() != Needs.Mood.NORMAL && s.mood() != Needs.Mood.CONTENTO -> speak(Lines.call(s.lowest()), Voice.Mood.SAD)
            else -> speak(Lines.idle(), Voice.Mood.HAPPY)
        }
    }

    private fun say(line: String, voice: Boolean) { if (voice) speak(line) else { say = line; sayEnd = now() + 4f } }
    private fun play(a: String, dur: Float) { action = a; actionEnd = now() + dur }

    // ---------- dibujo ----------
    override fun onDraw(c: Canvas) {
        val t = now()
        if (t - lastReload > 60f) { s = Needs.load(context); lastReload = t }
        if (action.isNotEmpty() && t > actionEnd) {
            if (action == "play") endPlay()
            action = ""
        }
        c.drawColor(Color.BLACK)
        drawRing(c)
        drawEko(c, t)
        if (action == "play") stepBall(c)
        drawButtons(c)
        if (t < sayEnd) drawSay(c, t)
        postInvalidateOnAnimation()
    }

    private fun drawRing(c: Canvas) {
        ring.strokeWidth = r * 0.04f
        val rr = r * 0.93f
        val box = RectF(cx - rr, h / 2 - rr, cx + rr, h / 2 + rr)
        for (i in 0..3) {
            val start = 203f + i * 35f
            ring.color = 0xFF2A2522.toInt(); c.drawArc(box, start, 29f, false, ring)
            ring.color = needColor[i]; c.drawArc(box, start, 29f * (s.v[i] / 100f).coerceIn(0.02f, 1f), false, ring)
        }
    }

    private fun drawButtons(c: Canvas) {
        val angles = floatArrayOf(140f, 107f, 73f, 40f)
        for (i in 0..3) {
            val (x, y) = btnPos(angles[i])
            val off = s.sleeping && i != 3
            btn.color = if (off) 0xFF1A1715.toInt() else 0xFF2E2825.toInt()
            c.drawCircle(x, y, r * 0.12f, btn)
            emoji.alpha = if (off) 70 else 255
            val ic = if (i == 3 && s.sleeping) "☀️" else icons[i]
            c.drawText(ic, x, y + emoji.textSize * 0.36f, emoji)
        }
    }
    private fun btnPos(deg: Float): Pair<Float, Float> {
        val a = Math.toRadians(deg.toDouble())
        return Pair(cx + (r * 0.78f * cos(a)).toFloat(), h / 2 + (r * 0.78f * sin(a)).toFloat())
    }

    private fun drawSay(c: Canvas, t: Float) {
        text.alpha = (min(1f, (sayEnd - t) * 2f) * 255).toInt()
        val words = say.split(" ")
        val lines = ArrayList<String>(); var cur = ""
        for (wd in words) {
            val nx = if (cur.isEmpty()) wd else "$cur $wd"
            if (text.measureText(nx) > w * 0.6f && cur.isNotEmpty()) { lines += cur; cur = wd } else cur = nx
        }
        if (cur.isNotEmpty()) lines += cur
        var y = h * 0.165f
        for (ln in lines.take(2)) { c.drawText(ln, cx, y, text); y += text.textSize * 1.2f }
    }

    private fun drawEko(c: Canvas, t: Float) {
        val mood = s.mood()
        var bob = 0f; var squash = 1f + sin(t * 2.2f) * 0.015f; var tilt = sin(t * 0.7f) * 2.5f
        var armL = 4f; var armR = -4f; var headDy = 0f
        var eyes = 'o'; var blushA = 0.25f; var lookX = 0f; var lookY = 0f
        when (mood) {
            Needs.Mood.CONTENTO -> { bob = -abs(sin(t * 3f)) * 6f; eyes = if (sin(t * .5f) > .3f) 'h' else 'o'; blushA = .55f; armL = 10f; armR = -10f }
            Needs.Mood.TRISTE -> { headDy = 7f; armL = -3f; armR = 3f; eyes = 'm'; squash = 1f + sin(t * 1.2f) * .01f; tilt = 4f }
            Needs.Mood.HAMBRE -> { armL = -28f; armR = 28f; lookY = -2f; tilt = sin(t * 1.5f) * 4f }
            Needs.Mood.ABURRIDO -> { tilt = 10f + sin(t * .6f) * 3f; eyes = 'm'; armL = 0f; armR = 0f }
            Needs.Mood.SUENO -> { eyes = 'm'; tilt = sin(t * .5f) * 6f; headDy = 3f }
            Needs.Mood.DORMIDO -> { eyes = 'c'; tilt = 8f; squash = 1f + sin(t * 1f) * .025f; headDy = 4f }
            else -> {}
        }
        // parpadeo
        if (eyes == 'o' && t > nextBlink) { if (t > nextBlink + .13f) nextBlink = t + 2.5f + Random.nextFloat() * 3f else eyes = 'c' }
        // acciones encima del ánimo
        when (action) {
            "eat" -> { eyes = 'h'; bob = sin(t * 14f) * 2f; armL = -35f; armR = 35f; blushA = .5f }
            "pet" -> { eyes = 'h'; blushA = 1f; tilt = sin(t * 8f) * 5f; squash = 1f + sin(t * 10f) * .03f }
            "joy" -> { eyes = 'h'; blushA = .8f; val p = (actionEnd - t); bob = -abs(sin(p * 7f)) * 22f; armL = 70f; armR = -70f }
            "play" -> { lookX = ((bx - ox) / (r * .7f)).coerceIn(-1f, 1f) * 2.5f; lookY = ((by - oy) / (r * .7f)).coerceIn(-1f, 1f) * 2.5f; armL = 15f; armR = -15f }
            "yawn" -> { eyes = 'c'; armL = 40f; armR = -40f; squash = 1.04f }
        }

        c.save()
        c.translate(ox, oy); c.scale(k, k)
        c.drawOval(-72f, 168f, 72f, 184f, floor)
        c.translate(0f, bob)
        // piernas
        c.drawRoundRect(-36f, 118f, -6f, 176f, 15f, 15f, legPaintL)
        c.drawRoundRect(6f, 118f, 36f, 176f, 15f, 15f, legPaintR)
        // parte de arriba con respiración (escala desde los pies)
        c.save(); c.scale(1f, squash, 0f, 176f)
        // brazos
        c.save(); c.rotate(12f + armL, -52f, 62f); c.drawOval(-74f, 58f, -46f, 126f, armPaint); c.restore()
        c.save(); c.rotate(-12f + armR, 52f, 62f); c.drawOval(46f, 58f, 74f, 126f, armPaintR); c.restore()
        // cuerpo
        c.drawRoundRect(bodyRect, 46f, 46f, bodyPaint)
        c.save(); c.clipPath(bodyClip); c.drawOval(-36f, 62f, -8f, 114f, bodyHl); c.drawOval(-62f, 35f, 62f, 65f, neck); c.restore()
        // cabeza
        c.save(); c.translate(0f, headDy); c.rotate(tilt, 0f, 50f)
        c.drawPath(headPath, headPaint)
        c.drawOval(-76f, -81f, -8f, -55f, headHl)
        drawEye(c, -32f, 20f, eyes, lookX, lookY, blushA, -1f)
        drawEye(c, 32f, 20f, eyes, lookX, lookY, blushA, 1f)
        if (action == "eat") {
            val p = ((actionEnd - t) / 1.6f).coerceIn(0f, 1f)
            c.drawCircle(0f, 64f, 13f * p, cookie)
        }
        c.restore()
        c.restore()
        if (s.sleeping) {
            text.alpha = 200
            for (i in 0..2) {
                val ph = (t * .35f + i / 3f) % 1f
                text.textSize = (14f + ph * 14f)
                c.drawText("z", 70f + ph * 30f, -90f - ph * 60f, text)
            }
            text.textSize = r * 0.085f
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
            'm' -> { // medio cerrado (sueño, aburrido, triste)
                c.drawPath(Path().apply { moveTo(-6.8f, -0.6f); arcTo(-6.8f, -7.4f, 6.8f, 6.2f, 180f, -180f, false); close() }, ink)
                c.drawLine(-8f, -0.9f, 8f, -0.9f, inkLine)
            }
        }
        c.restore()
    }

    // ---------- juego de la pelota ----------
    private fun startPlay() {
        catches = 0
        bx = cx; by = h * 0.3f
        val a = Random.nextFloat() * 6.28f
        vx = cos(a) * r * 0.018f; vy = sin(a) * r * 0.018f
        play("play", 10f)
        speak("¡Atrápala!", Voice.Mood.HAPPY)
    }
    private fun stepBall(c: Canvas) {
        bx += vx; by += vy
        val dx = bx - cx; val dy = by - h / 2; val d = hypot(dx, dy); val lim = r * 0.62f
        if (d > lim) {
            val nx = dx / d; val ny = dy / d
            val dot = vx * nx + vy * ny
            vx -= 2 * dot * nx; vy -= 2 * dot * ny
            bx = cx + nx * lim; by = h / 2 + ny * lim
        }
        c.drawCircle(bx, by, r * 0.07f, ballPaint)
    }
    private fun catchBall() {
        catches++
        Needs.give(context, Need.JUEGO, 8f).also { s = it }
        Buzz.thanks(context); Voice.giggle(context)
        val a = Random.nextFloat() * 6.28f; val sp = r * (0.018f + catches * 0.003f)
        vx = cos(a) * sp; vy = sin(a) * sp
    }
    private fun endPlay() {
        s = Needs.load(context)
        if (catches > 0) { Buzz.joy(context); speak(if (catches >= 4) "¡Eres buenísimo!" else Lines.thanks(Need.JUEGO), Voice.Mood.HAPPY) }
        else speak("Jo, otra vez será", Voice.Mood.SAD)
    }

    // ---------- toques ----------
    private fun onEko(x: Float, y: Float) = hypot(x - ox, y - (oy + 20f * k)) < 110f * k

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x; val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (action == "play" && hypot(x - bx, y - by) < r * 0.16f) { catchBall(); return true }
                val angles = floatArrayOf(140f, 107f, 73f, 40f)
                for (i in 0..3) {
                    val (bxp, byp) = btnPos(angles[i])
                    if (hypot(x - bxp, y - byp) < r * 0.14f) { press(i); return true }
                }
                if (onEko(x, y)) {
                    if (s.sleeping) { wake(); return true }
                    petting = true; petAcc = 0f; lastX = x; lastY = y
                }
            }
            MotionEvent.ACTION_MOVE -> if (petting) {
                petAcc += hypot(x - lastX, y - lastY); lastX = x; lastY = y
                play("pet", 0.8f)
                if (petAcc > r * 0.8f) {
                    petAcc = 0f
                    s = Needs.give(context, Need.CARINO, 5f)
                    if (now() - lastGiggle > 1.3f) { lastGiggle = now(); Voice.giggle(context); Buzz.thanks(context) }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (petting && petAcc < 8f && action != "pet") { play("pet", 0.8f); Voice.giggle(context) }
                petting = false
            }
        }
        return true
    }

    private fun wake() {
        s = Needs.load(context); s.sleeping = false; Needs.save(context, s)
        play("yawn", 1.2f); speak(Lines.wake(), Voice.Mood.NEUTRAL)
    }

    private fun press(i: Int) {
        Pulse.clear(context)
        if (s.sleeping && i != 3) { say("Zzz…", false); return }
        when (i) {
            0 -> { s = Needs.give(context, Need.HAMBRE, 30f); play("eat", 1.6f); Voice.nom(context); Buzz.thanks(context); say(Lines.thanks(Need.HAMBRE), false) }
            1 -> if (s[Need.SUENO] < 12f) speak("Estoy muy cansado…", Voice.Mood.SAD) else startPlay()
            2 -> { s = Needs.give(context, Need.CARINO, 15f); play("pet", 1.2f); Voice.giggle(context); Buzz.thanks(context); say(Lines.thanks(Need.CARINO), false) }
            3 -> if (s.sleeping) wake() else {
                s = Needs.give(context, Need.SUENO, 0f); play("yawn", 1.4f); Voice.yawn(context); say(Lines.thanks(Need.SUENO), false)
            }
        }
    }
}
