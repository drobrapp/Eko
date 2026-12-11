package app.drobr.eko.watch

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * El «latido» de Eko: cada media hora mira cómo está y, si necesita algo, te escribe.
 * También recibe las respuestas rápidas de sus mensajes.
 */
class Pulse : BroadcastReceiver() {

    companion object {
        private const val TICK = "app.drobr.eko.watch.TICK"
        private const val ANSWER = "app.drobr.eko.watch.ANSWER"
        private const val CHANNEL = "eko"
        private const val NOTE_ID = 7
        private const val MIN_GAP = 60 * 60_000L   // como mucho un mensaje por hora

        fun schedule(ctx: Context) {
            val am = ctx.getSystemService(AlarmManager::class.java)
            val pi = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, Pulse::class.java).setAction(TICK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_HALF_HOUR,
                AlarmManager.INTERVAL_HALF_HOUR, pi)
        }

        fun channel(ctx: Context) {
            val ch = NotificationChannel(CHANNEL, "Eko te habla", NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)          // el sonido y la vibración los pone Eko
                enableVibration(false)
            }
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }

        fun clear(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(NOTE_ID)

        private fun answer(ctx: Context, what: String, req: Int) = PendingIntent.getBroadcast(ctx, req,
            Intent(ctx, Pulse::class.java).setAction(ANSWER).putExtra("what", what),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> schedule(ctx)
            TICK -> {
                val pending = goAsync()
                Thread { try { tick(ctx) } finally { pending.finish() } }.start()
            }
            ANSWER -> onAnswer(ctx, intent.getStringExtra("what") ?: return)
        }
    }

    private fun tick(ctx: Context) {
        try { tickInner(ctx) } finally { EkoTile.refresh(ctx); EkoComplication.refresh(ctx) }
    }

    private fun tickInner(ctx: Context) {
        Weather.refresh(ctx)
        val st = Steps.sample(ctx)
        if (st != null && st.hitNow) {
            val text = "¡Meta cumplida! ${Steps.fmt(st.today)} pasos" + if (st.streak > 1) " · ${st.streak} días seguidos" else ""
            notifyText(ctx, text)
            Buzz.call(ctx, Need.JUEGO)
            Voice.say(ctx, text, Voice.Mood.HAPPY, 600f, 1.1f)
            return
        }
        val s = Needs.load(ctx)
        if (s.sleeping || Quiet.night()) return
        val p = Needs.prefs(ctx)
        val now = System.currentTimeMillis()
        if (now - p.getLong("lastCall", 0) < MIN_GAP || now < p.getLong("snooze", 0)) return
        val n = s.lowest()
        if (s[n] > 35f) { moment(ctx, s, st); return }
        p.edit().putLong("lastCall", now).putString("calling", n.key).apply()
        val text = Lines.call(n)
        notify(ctx, n, text)
        Buzz.call(ctx, n)
        Voice.say(ctx, text, if (n == Need.JUEGO) Voice.Mood.ASK else Voice.Mood.SAD, 480f, 0.9f)
    }

    /** Mensajes por gusto, no por necesidad: 2-4 al día, con personalidad. */
    private fun moment(ctx: Context, s: Needs.State, st: Steps.Update?) {
        val p = Needs.prefs(ctx)
        val now = System.currentTimeMillis()
        val cal = java.util.Calendar.getInstance()
        val h = cal.get(java.util.Calendar.HOUR_OF_DAY) + cal.get(java.util.Calendar.MINUTE) / 60f
        if (h < 8.5f || h > 22.5f) return
        val today = "${cal.get(java.util.Calendar.YEAR)}-${cal.get(java.util.Calendar.DAY_OF_YEAR)}"
        if (p.getString("momDay", "") != today) p.edit().putString("momDay", today).putInt("momCount", 0).putString("momKinds", "").apply()
        val count = p.getInt("momCount", 0)
        val kinds = p.getString("momKinds", "") ?: ""
        val wx = Weather.read(ctx)
        // el tiempo cambia: lo cuenta en cuanto pasa (aunque haya hablado hace poco)
        val skyNow = wx.sky.name; val skyBefore = p.getString("lastSky", skyNow) ?: skyNow
        p.edit().putString("lastSky", skyNow).apply()
        var line: String? = null; var kind = ""
        if (wx.known && skyNow != skyBefore) {
            line = when (wx.sky) {
                Weather.Sky.RAIN, Weather.Sky.STORM -> "¡Está empezando a llover!"
                Weather.Sky.SNOW -> "¡Mira, está nevando!"
                Weather.Sky.CLEAR -> if (skyBefore == "RAIN" || skyBefore == "STORM") "Ya ha dejado de llover" else null
                else -> null
            }
            kind = "sky"
        }
        if (line == null) {
            if (count >= 4 || now - p.getLong("lastCall", 0) < 150 * 60_000L) return
            val goal = st?.goal ?: 5000; val steps = st?.today ?: 0
            when {
                h < 11f && "morning" !in kinds -> {
                    kind = "morning"
                    line = if (wx.known && wx.temp < 12f) "¡Buenos días! Hace fresquito, me he puesto la bufanda" else "¡Buenos días! ¿Qué tal has dormido?"
                }
                h in 17f..20f && steps < goal / 2 && "walk" !in kinds -> { kind = "walk"; line = "¿Salimos a caminar un rato?" }
                h >= 21.5f && "night" !in kinds -> { kind = "night"; line = "Me voy a dormir prontito… ¡buenas noches!" }
                h in 12.5f..19.5f && "chat" !in kinds && kotlin.random.Random.nextFloat() < .35f -> {
                    kind = "chat"
                    line = listOf("Estoy mirando las nubes", "¿Qué estás haciendo?", "Me aburro un poquito sin ti", "He encontrado una piedra muy redonda").random()
                }
            }
        }
        val text = line ?: return
        p.edit().putLong("lastCall", now).putInt("momCount", count + 1).putString("momKinds", "$kinds,$kind")
            .putString("faceMsg", text).putLong("faceMsgAt", now).apply()      // la esfera también te lo dice
        notifyText(ctx, text)
        Buzz.call(ctx, Need.CARINO)
        Voice.say(ctx, text, Voice.Mood.HAPPY, 540f)
    }

    private fun notify(ctx: Context, n: Need, text: String) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        channel(ctx)
        val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, PermActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val main = when (n) {
            Need.HAMBRE -> "Dar de comer"
            Need.JUEGO -> "Jugar"
            Need.CARINO -> "Mimitos"
            Need.SUENO -> "Acostarlo"
        }
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_eko)
            .setContentTitle("Eko")
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .addAction(0, main, if (n == Need.JUEGO) open else answer(ctx, n.key, 2))
            .addAction(0, "Ahora no", answer(ctx, "later", 3))
        NotificationManagerCompat.from(ctx).notify(NOTE_ID, b.build())
    }

    private fun notifyText(ctx: Context, text: String) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        channel(ctx)
        val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, PermActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        NotificationManagerCompat.from(ctx).notify(NOTE_ID, NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_eko).setContentTitle("Eko").setContentText(text)
            .setContentIntent(open).setAutoCancel(true).build())
    }

    private fun onAnswer(ctx: Context, what: String) {
        clear(ctx)
        if (what == "later") {
            Needs.prefs(ctx).edit().putLong("snooze", System.currentTimeMillis() + 2 * 3_600_000L).apply()
            Voice.say(ctx, Lines.later(), Voice.Mood.SAD, 470f)
            return
        }
        val n = Need.values().firstOrNull { it.key == what } ?: return
        Needs.give(ctx, n, if (n == Need.SUENO) 0f else 35f)
        Buzz.thanks(ctx)
        when (n) {
            Need.HAMBRE -> Voice.nom(ctx)
            Need.CARINO -> Voice.giggle(ctx)
            Need.SUENO -> Voice.yawn(ctx)
            Need.JUEGO -> {}
        }
    }
}
