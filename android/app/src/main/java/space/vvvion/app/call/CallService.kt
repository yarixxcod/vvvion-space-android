package space.vvvion.app

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/** Keeps the microphone and the camera of a talk alive while the person looks at something else. */
class CallService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val note = CallCenter.CallNotes.talking(this)
        fun may(what: String) = checkSelfPermission(what) == PackageManager.PERMISSION_GRANTED
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                var types = 0
                if (may(Manifest.permission.RECORD_AUDIO)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                if (may(Manifest.permission.CAMERA) && CallCenter.look?.camera == true) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                startForeground(ID, note, types)
            } else startForeground(ID, note)
        } catch (_: RuntimeException) { stopSelf() }
        if (!CallCenter.busy) { stop(this) }
        return START_NOT_STICKY
    }
    /** The app was swept away from the list: the talk ends honestly. */
    override fun onTaskRemoved(rootIntent: Intent?) { CallCenter.hangUp(this); stopSelf() }

    companion object {
        private const val ID = 4110
        /** The screen of the call is visible at this moment, so an ordinary start is allowed. */
        fun start(app: Context) { val intent = Intent(app, CallService::class.java); try { app.startService(intent) } catch (_: RuntimeException) { } }
        fun stop(app: Context) { app.stopService(Intent(app, CallService::class.java)) }
    }
}
