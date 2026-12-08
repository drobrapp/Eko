package app.drobr.eko.watch

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle

class MainActivity : Activity() {
    private lateinit var eko: EkoView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        eko = EkoView(this)
        setContentView(eko)
        // Mientras la app está abierta, la pantalla no se apaga ni pasa a modo reposo
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Pulse.channel(this)
        Pulse.schedule(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        Quiet.foreground = true
        eko.greet()
        eko.requestFocus()
    }

    override fun onPause() {
        super.onPause()
        Quiet.foreground = false
    }
}
