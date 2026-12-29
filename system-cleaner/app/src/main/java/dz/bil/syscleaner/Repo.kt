package dz.bil.syscleaner

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class AppItem(
    val pkg: String, val name: String, val system: Boolean, val enabled: Boolean, val installed: Boolean,
    val size: Long, val version: String, val installedAt: Long, val critical: Boolean, val sensitive: Boolean,
)

data class Entry(val time: Long, val action: String, val pkg: String, val ok: Boolean, val output: String)

object Repo {
    val user get() = android.os.Process.myUid() / 100000

    /** Default dialer, SMS, launcher and keyboard differ per phone, so they are read at runtime. */
    private fun defaults(ctx: Context): Set<String> = listOfNotNull(
        runCatching { ctx.getSystemService(TelecomManager::class.java).defaultDialerPackage }.getOrNull(),
        runCatching { Telephony.Sms.getDefaultSmsPackage(ctx) }.getOrNull(),
        runCatching {
            ctx.packageManager.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY
            )?.activityInfo?.packageName
        }.getOrNull(),
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/'),
    ).toSet()

    @Suppress("DEPRECATION")
    fun load(ctx: Context): List<AppItem> {
        val pm = ctx.packageManager
        val defaults = defaults(ctx)
        return pm.getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES).mapNotNull { info ->
            val app = info.applicationInfo ?: return@mapNotNull null
            val pkg = info.packageName
            val system = app.flags and ApplicationInfo.FLAG_SYSTEM != 0
            val files = listOfNotNull(app.sourceDir) + app.splitSourceDirs.orEmpty()
            val critical = pkg in Rules.critical || pkg in defaults
            AppItem(
                pkg = pkg,
                name = app.loadLabel(pm).toString(),
                system = system,
                enabled = app.enabled,
                installed = app.flags and ApplicationInfo.FLAG_INSTALLED != 0,
                size = files.sumOf { File(it).length() },
                version = info.versionName.orEmpty(),
                installedAt = info.firstInstallTime,
                critical = critical,
                sensitive = !critical && Rules.isSensitive(pkg, system),
            )
        }.sortedBy { it.name.lowercase() }
    }

    fun perform(ctx: Context, action: Action, app: AppItem): Entry {
        val destructive = action == Action.UNINSTALL || action == Action.DISABLE
        val command = Rules.command(action, app.pkg, user)
        val result = when {
            destructive && app.critical -> ShellResult(-1, ctx.getString(R.string.protected_app))
            command == null -> ShellResult(-1, "invalid package name")
            else -> Shell.run(ctx, command)
        }
        return Entry(System.currentTimeMillis(), action.name, app.pkg, Rules.succeeded(result.code, result.out), result.out)
            .also { log(ctx, it) }
    }

    private fun historyFile(ctx: Context) = File(ctx.filesDir, "history.jsonl")

    private fun log(ctx: Context, e: Entry) = historyFile(ctx).appendText(
        JSONObject().put("t", e.time).put("a", e.action).put("p", e.pkg).put("ok", e.ok).put("o", e.output).toString() + "\n"
    )

    fun history(ctx: Context): List<Entry> = historyFile(ctx).takeIf { it.exists() }?.readLines().orEmpty()
        .mapNotNull { line ->
            runCatching {
                JSONObject(line).run { Entry(getLong("t"), getString("a"), getString("p"), getBoolean("ok"), getString("o")) }
            }.getOrNull()
        }.reversed()

    fun clearHistory(ctx: Context) { historyFile(ctx).delete() }

    fun backup(ctx: Context, uri: Uri, apps: List<AppItem>) {
        val json = JSONArray()
        apps.forEach {
            json.put(
                JSONObject().put("package", it.pkg).put("name", it.name).put("system", it.system)
                    .put("enabled", it.enabled).put("installed", it.installed).put("version", it.version)
            )
        }
        ctx.contentResolver.openOutputStream(uri)!!.use { it.write(json.toString(2).toByteArray()) }
    }
}
