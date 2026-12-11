package app.drobr.eko.watch

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle

/** Pantallita invisible: pide los permisos (pasos y avisos) la primera vez y se cierra sola. */
class PermActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Pulse.channel(this); Pulse.schedule(this)
        val missing = wanted().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) { finish(); return }
        requestPermissions(missing.toTypedArray(), 1)
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        finish()
    }
    companion object {
        fun wanted(): List<String> {
            val w = mutableListOf(Manifest.permission.ACTIVITY_RECOGNITION)
            if (Build.VERSION.SDK_INT >= 33) w += Manifest.permission.POST_NOTIFICATIONS
            return w
        }
    }
}
