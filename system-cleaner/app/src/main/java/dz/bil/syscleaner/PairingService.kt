package dz.bil.syscleaner

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import io.github.muntashirakon.adb.android.AdbMdns
import io.github.muntashirakon.adb.android.AndroidUtils
import kotlin.concurrent.thread

/** The pairing dialog closes if the user leaves it, so the code is typed in a notification reply. */
class PairingService : Service() {
    private var mdns: AdbMdns? = null
    @Volatile private var port = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.let { RemoteInput.getResultsFromIntent(it) }?.getCharSequence(KEY)?.toString()?.trim()
        val first = notification(getString(if (port > 0) R.string.pair_enter else R.string.pair_wait), port > 0)
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
        else startForeground(ID, first)

        if (code != null && port > 0) pair(code)
        else if (mdns == null) mdns = AdbMdns(this, AdbMdns.SERVICE_TYPE_TLS_PAIRING) { _, found ->
            port = found
            show(notification(getString(if (found > 0) R.string.pair_enter else R.string.pair_wait), found > 0))
        }.also { it.start() }
        return START_NOT_STICKY
    }

    private fun pair(code: String) {
        show(notification(getString(R.string.working), false))
        val p = port
        thread {
            val message = runCatching {
                check(Shell.adb(this).pair(AndroidUtils.getHostIpAddress(this), p, code))
                check(Shell.connect(this) != Access.NONE)
                getString(R.string.paired)
            }.getOrElse { "${getString(R.string.failed)}: ${it.message.orEmpty()}" }
            stopForeground(STOP_FOREGROUND_REMOVE)
            show(notification(message, false), ID + 1)
            stopSelf()
        }
    }

    private fun show(n: Notification, id: Int = ID) =
        getSystemService(NotificationManager::class.java).notify(id, n)

    private fun notification(text: String, askCode: Boolean): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("pair", "ADB", NotificationManager.IMPORTANCE_HIGH))
        val builder = Notification.Builder(this, "pair")
            .setSmallIcon(R.drawable.ic_fg).setContentTitle("System Deep Cleaner Pro").setContentText(text)
            .setOnlyAlertOnce(!askCode)
        if (askCode) {
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val reply = PendingIntent.getService(
                this, 0, Intent(this, PairingService::class.java), PendingIntent.FLAG_UPDATE_CURRENT or mutable
            )
            val input = RemoteInput.Builder(KEY).setLabel(getString(R.string.code)).build()
            builder.addAction(
                Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_fg), getString(R.string.enter_code), reply)
                    .addRemoteInput(input).build()
            )
        }
        return builder.build()
    }

    override fun onTimeout(startId: Int) = stopSelf()

    override fun onDestroy() {
        mdns?.stop()
        super.onDestroy()
    }

    companion object {
        private const val KEY = "code"
        private const val ID = 7
        fun start(ctx: Context) = ctx.startForegroundService(Intent(ctx, PairingService::class.java))
    }
}
