package app.drobr.eko.watch

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle

class MainActivity : Activity() {
    private lateinit var eko: EkoView
    private lateinit var live: Steps.Live

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        eko = EkoView(this)
        setContentView(eko)
        // Mientras juegas con Eko la pantalla no se apaga; si lo dejas un minuto sin tocar, el reloj ya puede apagarla
        awake()
        Pulse.channel(this)
        Pulse.schedule(this)
        val want = mutableListOf(Manifest.permission.ACTIVITY_RECOGNITION)
        if (Build.VERSION.SDK_INT >= 33) want += Manifest.permission.POST_NOTIFICATIONS
        val missing = want.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
        live = Steps.Live(this) { u -> eko.post { eko.onSteps(u) } }
        eko.live = live
    }

    override fun onResume() {
        super.onResume()
        Quiet.foreground = true
        live.start()
        awake()
        eko.greet()
        eko.requestFocus()
    }

    private val sleepy = Runnable { window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    private fun awake() {
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        eko.removeCallbacks(sleepy); eko.postDelayed(sleepy, 60_000L)
    }
    override fun onUserInteraction() { super.onUserInteraction(); awake() }

    override fun onPause() {
        super.onPause()
        eko.removeCallbacks(sleepy); window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Quiet.foreground = false
        eko.stopListening()
        EkoTile.refresh(this); EkoComplication.refresh(this)
        live.stop()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        live.stop(); live.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 42 && resultCode == RESULT_OK) {
            val heard = data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
            eko.post { eko.onHeard(heard) }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
}
