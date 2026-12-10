package app.drobr.eko.watch

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Cuándo Eko puede hacer ruido o vibrar: nunca de noche ni con el reloj en silencio o en «No molestar». */
object Quiet {
    fun night(): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return h >= 23 || h < 8
    }
    fun dnd(ctx: Context): Boolean {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        return nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    }
    /** Con la app abierta y Eko delante, suena siempre: eres tú quien está jugando con él. */
    @Volatile var foreground = false
    /** Mientras juegas con Eko desde la esfera, también suena. */
    @Volatile var interactUntil = 0L
    fun canSound(ctx: Context): Boolean {
        if (foreground || System.currentTimeMillis() < interactUntil) return true
        val am = ctx.getSystemService(AudioManager::class.java)
        return am.ringerMode == AudioManager.RINGER_MODE_NORMAL && !dnd(ctx) && !night()
    }
    fun canBuzz(ctx: Context) = !dnd(ctx) && !night()
}

/** La voz de Eko: «animalés» redondito, sintetizado al momento (sílabas suaves con formantes). */
object Voice {
    enum class Mood { NEUTRAL, HAPPY, SAD, ASK }

    private const val SR = 22050
    private val VOWELS = mapOf(
        'a' to floatArrayOf(850f, 1600f, 3000f), 'e' to floatArrayOf(550f, 2300f, 3200f),
        'i' to floatArrayOf(350f, 2800f, 3600f), 'o' to floatArrayOf(550f, 1000f, 2900f),
        'u' to floatArrayOf(400f, 900f, 2700f),
    )
    private const val SCALE = 1.15f
    private val GAINS = floatArrayOf(1f, 0.3f, 0.06f)
    private val BWS = floatArrayOf(90f, 120f, 180f)

    private fun resonate(x: FloatArray, f: Float, bw: Float, out: FloatArray, gain: Float) {
        val r = exp(-PI * bw / SR).toFloat()
        val th = (2 * PI * f / SR).toFloat()
        val a1 = 2 * r * cos(th); val a2 = -r * r; val b = 1 - r
        var y1 = 0f; var y2 = 0f
        for (i in x.indices) {
            val y = b * x[i] + a1 * y1 + a2 * y2
            y2 = y1; y1 = y
            out[i] += gain * y
        }
    }

    private fun syllable(v: Char, pitch: Float, dur: Float, cons: Char? = null, glide: Float = 0f, rnd: Random): FloatArray {
        val n = (SR * dur).toInt()
        val src = FloatArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toFloat() / SR
            val f0 = pitch * (1 + glide * t / dur) * (1 + 0.025f * sin(2 * PI.toFloat() * 6 * t))
            phase += 2 * PI * f0 / SR
            var s = 0.0
            for (k in 1..7) s += sin(k * phase) / k.toDouble().pow(2.6)
            src[i] = s.toFloat() + 0.03f * (rnd.nextFloat() * 2 - 1)
        }
        val out = FloatArray(n)
        val fm = VOWELS.getValue(v)
        for (j in 0..2) resonate(src, fm[j] * SCALE, BWS[j], out, GAINS[j])
        if (cons != null) {
            val cn = minOf(n, (SR * 0.018f).toInt())
            val noise = FloatArray(cn) { (rnd.nextFloat() * 2 - 1) * (1 - it.toFloat() / cn) }
            val cf = mapOf('s' to 6000f, 'k' to 2500f, 'p' to 900f, 'm' to 400f, 't' to 4000f)[cons] ?: 2000f
            val tmp = FloatArray(cn)
            resonate(noise, cf, 800f, tmp, if (cons == 'm') 0.04f else 0.12f)
            for (i in 0 until cn) out[i] += tmp[i]
        }
        // filtro cálido + envolvente suave (aire de juguete de arcilla)
        var lp = 0f
        val a = (n * 0.3f).toInt().coerceAtLeast(1); val r = (n * 0.45f).toInt().coerceAtLeast(1)
        for (i in 0 until n) {
            lp = 0.25f * out[i] + 0.75f * lp
            val env = when {
                i < a -> sin(PI.toFloat() / 2 * i / a).let { it * it }
                i > n - r -> cos(PI.toFloat() / 2 * (i - (n - r)) / r).let { it * it }
                else -> 1f
            }
            out[i] = lp * env
        }
        return out
    }

    private fun phrase(text: String, base: Float, mood: Mood, speed: Float): FloatArray {
        val rnd = Random(text.hashCode())
        val letters = text.lowercase().filter { it.isLetter() || it == ' ' }
            .map { when (it) { 'á' -> 'a'; 'é' -> 'e'; 'í' -> 'i'; 'ó' -> 'o'; 'ú', 'ü' -> 'u'; 'ñ' -> 'n'; else -> it } }
            .take(28)
        val parts = ArrayList<FloatArray>()
        val nn = letters.size.coerceAtLeast(1)
        letters.forEachIndexed { i, c ->
            if (c == ' ') { parts += FloatArray((SR * 0.05f / speed).toInt()); return@forEachIndexed }
            val v = if (c in "aeiou") c else "ouoau"[c.code % 5]
            val cons = if (c in "skpmt") c else null
            val pos = i.toFloat() / nn
            val p = base * when (mood) {
                Mood.HAPPY -> (1 + 0.25f * pos) * (0.95f + rnd.nextFloat() * 0.17f)
                Mood.SAD -> (1 - 0.3f * pos) * (0.96f + rnd.nextFloat() * 0.07f)
                Mood.ASK -> (1 + 0.4f * pos * pos * pos) * (0.97f + rnd.nextFloat() * 0.09f)
                Mood.NEUTRAL -> 0.92f + rnd.nextFloat() * 0.18f
            }
            parts += syllable(v, p, (0.055f + rnd.nextFloat() * 0.02f) / speed, cons, rnd = rnd)
        }
        return concat(parts)
    }

    private fun concat(parts: List<FloatArray>): FloatArray {
        val out = FloatArray(parts.sumOf { it.size })
        var o = 0
        for (p in parts) { p.copyInto(out, o); o += p.size }
        return out
    }

    private fun play(ctx: Context, samples: FloatArray, vol: Float = 1f) {
        if (samples.isEmpty() || !Quiet.canSound(ctx)) return
        val peak = samples.maxOf { abs(it) }.coerceAtLeast(1e-6f)
        val pcm = ShortArray(samples.size) { (samples[it] / peak * 0.8f * vol * 32767).toInt().toShort() }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(SR)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        track.write(pcm, 0, pcm.size)
        track.setVolume(1f)
        track.play()
        Thread.sleep(pcm.size * 1000L / SR + 150)
        track.release()
    }

    private fun bg(block: () -> Unit) = Thread { runCatching(block) }.start()

    fun say(ctx: Context, text: String, mood: Mood = Mood.NEUTRAL, base: Float = 520f, speed: Float = 1f) =
        bg { play(ctx, phrase(text, base, mood, speed)) }

    /** Tarareo cuando está contento: unas notas suaves con la boca cerrada. */
    fun hum(ctx: Context) = bg {
        val r = Random(11)
        val notes = floatArrayOf(520f, 600f, 680f, 600f, 560f, 520f)
        play(ctx, concat(notes.map { syllable('u', it, 0.16f, null, rnd = r) }), .7f)
    }

    /** Suspiro de aburrimiento. */
    fun sigh(ctx: Context) = bg {
        val r = Random(13)
        play(ctx, concat(listOf(syllable('a', 430f, 0.75f, 's', glide = -0.35f, rnd = r))), .6f)
    }

    /** Pasito suave: se genera una vez y se reutiliza (suena muy bajito). */
    private var stepTrack: AudioTrack? = null
    fun step(ctx: Context) {
        if (!Quiet.canSound(ctx)) return
        runCatching {
            val tr = stepTrack ?: run {
                val r = Random(17)
                val x = syllable('u', 150f + r.nextFloat() * 10f, 0.06f, 'p', rnd = r)
                val peak = x.maxOf { abs(it) }.coerceAtLeast(1e-6f)
                val pcm = ShortArray(x.size) { (x[it] / peak * 0.22f * 32767).toInt().toShort() }
                AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(SR).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
                    .also { it.write(pcm, 0, pcm.size); stepTrack = it }
            }
            tr.stop(); tr.reloadStaticData(); tr.play()
        }
    }

    fun giggle(ctx: Context) = bg {
        val r = Random(3)
        play(ctx, concat(List(4) { syllable('i', 700f + 60 * it, 0.07f, if (it == 0) 'k' else null, rnd = r) } +
            listOf(syllable('i', 900f, 0.12f, glide = -0.3f, rnd = r))))
    }

    fun nom(ctx: Context) = bg {
        val r = Random(5)
        play(ctx, concat(listOf(syllable('a', 520f, 0.09f, 'm', rnd = r), FloatArray(880),
            syllable('a', 540f, 0.09f, 'm', rnd = r), FloatArray(880), syllable('i', 720f, 0.16f, 'm', 0.2f, r))))
    }

    fun yawn(ctx: Context) = bg {
        val r = Random(9)
        play(ctx, concat(listOf(syllable('a', 480f, 0.5f, glide = 0.25f, rnd = r), syllable('u', 400f, 0.6f, glide = -0.45f, rnd = r))))
    }
}

/** Las vibraciones de Eko: un acento para cada cosa, nunca el mensaje entero. */
object Buzz {
    private fun vib(ctx: Context): Vibrator =
        if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java).defaultVibrator
        else ctx.getSystemService(Vibrator::class.java)

    private fun go(ctx: Context, t: LongArray, a: IntArray, force: Boolean = false) {
        if (!force && !Quiet.canBuzz(ctx)) return
        runCatching { vib(ctx).vibrate(VibrationEffect.createWaveform(t, a, -1)) }
    }

    fun call(ctx: Context, n: Need) = when (n) {
        Need.HAMBRE -> go(ctx, longArrayOf(0, 60, 120, 60, 400, 60, 120, 60), intArrayOf(0, 140, 0, 140, 0, 140, 0, 140))
        Need.JUEGO -> go(ctx, longArrayOf(0, 40, 70, 40, 70, 40), intArrayOf(0, 160, 0, 160, 0, 160))
        Need.CARINO -> go(ctx, longArrayOf(0, 550), intArrayOf(0, 70))
        Need.SUENO -> go(ctx, longArrayOf(0, 300, 100, 200, 100, 120), intArrayOf(0, 110, 0, 70, 0, 40))
    }

    /** Respuestas a lo que haces tú (con la app abierta: suenan aunque sea tarde). */
    fun tick(ctx: Context) = go(ctx, longArrayOf(0, 12), intArrayOf(0, 90), force = true)
    fun thanks(ctx: Context) = go(ctx, longArrayOf(0, 40), intArrayOf(0, 120), force = true)
    fun joy(ctx: Context) = go(ctx, longArrayOf(0, 30, 50, 30, 50, 30, 50, 30), intArrayOf(0, 150, 0, 150, 0, 150, 0, 150), force = true)
}
