package dz.bil.syscleaner

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

/** The Rust engine (rust/src/lib.rs). JSON in, JSON out. All calls except pause/cancel block or read atomics. */
object Native {
    init { System.loadLibrary("cleaner") }
    external fun scan(root: String): String
    external fun clean(root: String, targets: String): String
    external fun progress(): String
    external fun pause(on: Boolean)
    external fun cancel()
}

data class Found(
    val path: String, val size: Long, val modified: Long, val kind: String, val safe: Boolean, val copyOf: String?,
)

data class ScanResult(
    val items: List<Found>, val types: List<Pair<String, Long>>, val folders: List<Pair<String, Long>>,
    val files: Long, val bytes: Long, val errors: Long, val cancelled: Boolean,
)

private val kinds = listOf(
    "temp" to R.string.k_temp, "empty" to R.string.k_empty, "cache" to R.string.k_cache, "apk" to R.string.k_apk,
    "log" to R.string.k_log, "archive" to R.string.k_archive, "large" to R.string.k_large,
    "duplicate" to R.string.k_duplicate,
)

private fun reason(kind: String, safe: Boolean) = when (kind) {
    "temp" -> if (safe) R.string.r_temp else R.string.r_temp_new
    "empty" -> R.string.r_empty
    "cache" -> R.string.r_cache
    "apk" -> if (safe) R.string.r_apk_old else R.string.r_apk
    "log" -> R.string.r_log
    "archive" -> R.string.r_archive
    "large" -> R.string.r_large
    else -> R.string.r_duplicate
}

/** Lives outside the UI so a scan survives switching tabs. */
object CleanerState {
    var result by mutableStateOf<ScanResult?>(null)
    var selected by mutableStateOf(setOf<String>())
    var scanning by mutableStateOf(false)
    var cleaning by mutableStateOf(false)
    var paused by mutableStateOf(false)
    var progress by mutableStateOf("")
    var report by mutableStateOf<String?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @Suppress("DEPRECATION")
    private val root get() = Environment.getExternalStorageDirectory().absolutePath

    fun scan(context: Context) {
        if (scanning || cleaning || !hasStorage(context)) return
        val ctx = context.applicationContext
        scanning = true
        paused = false
        result = null
        selected = emptySet()
        progress = ""
        scope.launch {
            val poll = launch {
                while (isActive) {
                    delay(300)
                    val p = JSONObject(Native.progress())
                    progress = "${p.getLong("files")} · ${Formatter.formatFileSize(ctx, p.getLong("bytes"))}\n${p.getString("dir")}"
                }
            }
            result = withContext(Dispatchers.IO) { runCatching { parse(ctx, Native.scan(root)) }.getOrNull() }
            poll.cancel()
            scanning = false
            val r = result
            if (r == null) report = ctx.getString(R.string.failed)
            else ctx.getSharedPreferences("p", Context.MODE_PRIVATE).edit()
                .putLong("scanAt", System.currentTimeMillis())
                .putLong("junk", r.items.filter { it.safe }.sumOf { it.size })
                .putLong("review", r.items.filterNot { it.safe }.sumOf { it.size })
                .apply()
        }
    }

    fun togglePause() {
        paused = !paused
        Native.pause(paused)
    }

    fun cancel() = Native.cancel()

    fun clean(context: Context, targets: List<Found>) {
        if (scanning || cleaning || targets.isEmpty()) return
        val ctx = context.applicationContext
        cleaning = true
        scope.launch {
            val start = System.currentTimeMillis()
            val json = withContext(Dispatchers.IO) {
                val array = JSONArray()
                targets.forEach { array.put(JSONObject().put("path", it.path).put("size", it.size).put("modified", it.modified)) }
                Native.clean(root, array.toString())
            }
            val outcome = runCatching { JSONObject(json) }.getOrNull()
            if (outcome == null) report = ctx.getString(R.string.failed)
            else {
                val failed = outcome.getJSONArray("failed").let { a -> List(a.length()) { a.getString(it) } }
                val removed = outcome.getLong("removed")
                val text = ctx.getString(
                    R.string.clean_report, removed.toInt(), Formatter.formatFileSize(ctx, outcome.getLong("freed")),
                    (System.currentTimeMillis() - start) / 1000.0, failed.size,
                ) + failed.joinToString("") { "\n• $it" }
                report = text
                Repo.log(ctx, Entry(start, "CLEAN", "$removed/${targets.size}", failed.isEmpty(), text))
                val failedPaths = failed.map { it.substringBeforeLast(": ") }.toSet()
                val gone = targets.map { it.path }.filterNot { it in failedPaths }.toSet()
                MediaScannerConnection.scanFile(ctx, gone.toTypedArray(), null, null)
                result = result?.let { r -> r.copy(items = r.items.filterNot { it.path in gone }) }
            }
            selected = emptySet()
            cleaning = false
        }
    }

    /** Clearing other apps' caches needs ADB or root; the freed space is measured, not guessed. */
    fun trimCaches(context: Context) {
        if (cleaning) return
        val ctx = context.applicationContext
        cleaning = true
        scope.launch {
            val start = System.currentTimeMillis()
            val (ok, text) = withContext(Dispatchers.IO) {
                val path = Environment.getDataDirectory().path
                val before = StatFs(path).availableBytes
                val res = Shell.run(ctx, "pm trim-caches 999999999999")
                val freed = (StatFs(path).availableBytes - before).coerceAtLeast(0)
                if (Rules.succeeded(res.code, res.out))
                    true to ctx.getString(R.string.caches_done, Formatter.formatFileSize(ctx, freed))
                else false to "${ctx.getString(R.string.failed)}: ${res.out}"
            }
            report = text
            Repo.log(ctx, Entry(start, "TRIM_CACHES", Shell.access.name, ok, text))
            cleaning = false
        }
    }

    private fun parse(ctx: Context, json: String): ScanResult {
        val o = JSONObject(json)
        val array = o.getJSONArray("items")
        val items = List(array.length()) {
            array.getJSONObject(it).run {
                Found(getString("path"), getLong("size"), getLong("modified"), getString("kind"), getBoolean("safe"),
                    if (has("copy_of")) getString("copy_of") else null)
            }
        }.map { if (it.kind == "apk" && alreadyInstalled(ctx, it.path)) it.copy(safe = true) else it }
        val types = o.getJSONObject("types").let { t -> t.keys().asSequence().map { it to t.getLong(it) }.toList() }
        val folders = o.getJSONArray("folders").let { a ->
            List(a.length()) { a.getJSONObject(it).run { getString("name") to getLong("size") } }
        }
        return ScanResult(items, types.sortedByDescending { it.second }, folders,
            o.getLong("files"), o.getLong("bytes"), o.getLong("errors"), o.getBoolean("cancelled"))
    }

    /** An installer is obsolete only when the same or a newer version is installed. */
    @Suppress("DEPRECATION")
    private fun alreadyInstalled(ctx: Context, path: String) = path.endsWith(".apk", true) && runCatching {
        val pm = ctx.packageManager
        val apk = pm.getPackageArchiveInfo(path, 0)!!
        val installed = pm.getPackageInfo(apk.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) installed.longVersionCode >= apk.longVersionCode
        else installed.versionCode >= apk.versionCode
    }.getOrDefault(false)
}

private fun hasStorage(ctx: Context) =
    if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
    else ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

@Composable
fun CleanerScreen(access: Access) {
    val ctx = LocalContext.current
    val state = CleanerState
    var allowed by remember { mutableStateOf(hasStorage(ctx)) }
    var kind by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<List<Found>?>(null) }
    var confirmCaches by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = hasStorage(ctx) }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { allowed = hasStorage(ctx) }
    fun size(n: Long) = Formatter.formatFileSize(ctx, n)

    val result = state.result
    val chosen = result?.items?.filter { it.path in state.selected }.orEmpty()

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        if (state.scanning || state.cleaning) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!allowed) item {
                Text(stringResource(R.string.storage_need))
                Button(onClick = {
                    if (Build.VERSION.SDK_INT >= 30) settings.launch(
                        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                    ) else ask.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }) { Text(stringResource(R.string.grant)) }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.scanning) {
                        Button(onClick = { state.togglePause() }) {
                            Text(stringResource(if (state.paused) R.string.resume else R.string.pause))
                        }
                        OutlinedButton(onClick = { state.cancel() }) { Text(stringResource(R.string.cancel)) }
                    } else Button(enabled = allowed && !state.cleaning, onClick = { kind = null; state.scan(ctx) }) {
                        Text(stringResource(R.string.deep_scan))
                    }
                }
                if (state.scanning) Text(state.progress, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(enabled = access != Access.NONE && !state.cleaning, onClick = { confirmCaches = true }) {
                    Text(stringResource(R.string.clear_caches))
                }
                if (access == Access.NONE) Text(stringResource(R.string.caches_need), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.protected_note), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
            if (result == null) return@LazyColumn
            item {
                if (result.cancelled) Text(stringResource(R.string.partial), color = MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.summary, result.files.toInt(), size(result.bytes), result.errors.toInt()))
                Button(onClick = { state.selected = result.items.filter { it.safe }.map { it.path }.toSet() }) {
                    Text("${stringResource(R.string.select_safe)} (${size(result.items.filter { it.safe }.sumOf { it.size })})")
                }
            }
            kinds.forEach { (id, title) ->
                val group = result.items.filter { it.kind == id }
                if (group.isEmpty()) return@forEach
                item(key = id) {
                    Card(Modifier.fillMaxWidth().clickable { kind = if (kind == id) null else id }) {
                        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(title), Modifier.weight(1f))
                            Text("${group.size} · ${size(group.sumOf { it.size })}", color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
                if (kind == id) items(group, key = { it.path }) { f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(f.path in state.selected, { on ->
                            state.selected = if (on) state.selected + f.path else state.selected - f.path
                        })
                        Column(Modifier.weight(1f)) {
                            Text(f.path.substringAfterLast('/'))
                            Text("${size(f.size)} · ${f.path}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                            Text(
                                stringResource(if (f.safe) R.string.safe else R.string.review) + " — " +
                                    stringResource(reason(f.kind, f.safe)) + (f.copyOf?.let { "\n= $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (f.safe) MaterialTheme.colorScheme.secondary else Color(0xFFFFB300),
                            )
                        }
                    }
                }
            }
            item {
                Text(stringResource(R.string.distribution), style = MaterialTheme.typography.titleMedium)
                val total = result.bytes.coerceAtLeast(1)
                result.types.forEach { (type, bytes) ->
                    Text("${typeName(type)} · ${size(bytes)}")
                    LinearProgressIndicator(progress = { bytes.toFloat() / total }, Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.big_folders), style = MaterialTheme.typography.titleMedium)
                result.folders.forEach { (name, bytes) -> Text("$name — ${size(bytes)}") }
                Spacer(Modifier.height(12.dp))
            }
        }
        if (chosen.isNotEmpty()) Button(
            enabled = !state.cleaning, onClick = {
                // Never delete both a duplicate and the copy it points to.
                val keep = chosen.mapNotNull { it.copyOf }.toSet()
                confirm = chosen.filterNot { it.path in keep }
            }, modifier = Modifier.fillMaxWidth(),
        ) { Text("${stringResource(R.string.clean_selected)} — ${chosen.size} · ${size(chosen.sumOf { it.size })}") }
    }

    confirm?.let { list ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("${stringResource(R.string.delete_warn)} (${size(list.sumOf { it.size })})") },
            text = { LazyColumn { items(list) { Text("• ${it.path}", style = MaterialTheme.typography.bodySmall) } } },
            confirmButton = {
                TextButton(onClick = { confirm = null; state.clean(ctx, list) }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmCaches) AlertDialog(
        onDismissRequest = { confirmCaches = false },
        title = { Text(stringResource(R.string.clear_caches)) },
        text = { Text(stringResource(R.string.caches_warn)) },
        confirmButton = {
            TextButton(onClick = { confirmCaches = false; state.trimCaches(ctx) }) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = { TextButton(onClick = { confirmCaches = false }) { Text(stringResource(R.string.cancel)) } },
    )
    state.report?.let {
        AlertDialog(
            onDismissRequest = { state.report = null },
            title = { Text(stringResource(R.string.result)) },
            text = { LazyColumn { item { Text(it) } } },
            confirmButton = { TextButton(onClick = { state.report = null }) { Text(stringResource(R.string.ok)) } },
        )
    }
}

@Composable
private fun typeName(type: String) = stringResource(
    when (type) {
        "images" -> R.string.t_images
        "videos" -> R.string.t_videos
        "audio" -> R.string.t_audio
        "documents" -> R.string.t_documents
        "archives" -> R.string.t_archives
        "apk" -> R.string.k_apk
        else -> R.string.t_other
    }
)
