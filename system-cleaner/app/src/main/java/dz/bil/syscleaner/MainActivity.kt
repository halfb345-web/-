package dz.bil.syscleaner

import android.Manifest
import android.content.*
import android.content.res.Configuration
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.muntashirakon.adb.android.AndroidUtils
import kotlinx.coroutines.*
import java.util.Date
import java.util.Locale

private val Blue = Color(0xFF18FFFF) // cyan accent
private val Green = Color(0xFF00E676)
private val Red = Color(0xFFFF5252)
private val Amber = Color(0xFFFFB300)
private val colors = darkColorScheme(
    primary = Blue, onPrimary = Color.Black, secondary = Green, background = Color.Black,
    surface = Color(0xFF0E1012), surfaceVariant = Color(0xFF1A1D21), error = Red,
    secondaryContainer = Color(0xFF12403A),
)

private enum class Screen(val title: Int) {
    HOME(R.string.home), CLEAN(R.string.clean), APPS(R.string.apps), HISTORY(R.string.history), SETTINGS(R.string.settings)
}

private enum class Filter(val title: Int, val match: (AppItem) -> Boolean) {
    ALL(R.string.all, { it.installed }),
    SYSTEM(R.string.system, { it.installed && it.system }),
    USER(R.string.user, { it.installed && !it.system }),
    GOOGLE(R.string.google, { it.installed && Rules.isGoogle(it.pkg) }),
    OEM(R.string.oem, { it.installed && Rules.isOem(it.pkg) }),
    BLOAT(R.string.bloat, { it.installed && Rules.isBloat(it.pkg) }),
    DISABLED(R.string.disabled, { it.installed && !it.enabled }),
    REMOVED(R.string.removed, { !it.installed }),
}

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) {
        val lang = base.getSharedPreferences("p", MODE_PRIVATE).getString("lang", null)
        if (lang == null) return super.attachBaseContext(base)
        val config = Configuration(base.resources.configuration)
        val locale = Locale(lang)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        super.attachBaseContext(base.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = colors) { App() } }
    }

    fun setLanguage(lang: String) {
        getSharedPreferences("p", MODE_PRIVATE).edit().putString("lang", lang).apply()
        recreate()
    }
}

@Composable
private fun App() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf(Screen.HOME) }
    var filter by remember { mutableStateOf(Filter.ALL) }
    var apps by remember { mutableStateOf<List<AppItem>?>(null) }
    var access by remember { mutableStateOf(Shell.access) }
    var busy by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Pair<Action, List<AppItem>>?>(null) }
    var results by remember { mutableStateOf<List<Entry>?>(null) }

    fun reload() = scope.launch { apps = withContext(Dispatchers.IO) { Repo.load(ctx) } }
    fun connect() = scope.launch {
        busy = true
        access = withContext(Dispatchers.IO) { Shell.connect(ctx) }
        busy = false
    }

    // Re-check after returning from system settings or the pairing notification.
    val lifecycle = (ctx as ComponentActivity).lifecycle
    DisposableEffect(Unit) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) { access = Shell.access; reload() }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) { connect() }

    val loaded = apps
    if (loaded == null) {
        Surface(Modifier.fillMaxSize()) {
            Box(contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("System Deep Cleaner Pro", style = MaterialTheme.typography.headlineMedium, color = Blue)
                    Spacer(Modifier.height(24.dp))
                    CircularProgressIndicator(color = Green)
                }
            }
        }
        return
    }

    BackHandler(screen != Screen.HOME) { screen = Screen.HOME }

    Scaffold(bottomBar = {
        NavigationBar {
            val icons = listOf(Icons.Filled.Home, Icons.Filled.Delete, Icons.Filled.List, Icons.Filled.DateRange, Icons.Filled.Settings)
            Screen.entries.forEach {
                NavigationBarItem(
                    selected = screen == it, onClick = { screen = it },
                    icon = { Icon(icons[it.ordinal], null) }, label = { Text(stringResource(it.title)) },
                )
            }
        }
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Green)
            AnimatedContent(screen, label = "screen") { current ->
                when (current) {
                    Screen.HOME -> Dashboard(loaded, access, { connect() }, { screen = Screen.SETTINGS }, { screen = Screen.CLEAN; CleanerState.scan(ctx) }) {
                        filter = it; reload(); screen = Screen.APPS
                    }
                    Screen.CLEAN -> CleanerScreen(access)
                    Screen.APPS -> AppList(loaded, filter, { filter = it }) { action, list ->
                        if (!busy) pending = action to list
                    }
                    Screen.HISTORY -> History()
                    Screen.SETTINGS -> SettingsScreen(loaded, access) { connect() }
                }
            }
        }
    }

    pending?.let { (action, list) ->
        val destructive = action == Action.UNINSTALL || action == Action.DISABLE
        val targets = if (destructive) list.filterNot { it.critical } else list
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.warn_title) + " — " + stringResource(label(action))) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (access == Access.NONE) Text(stringResource(R.string.need_access), color = Red)
                    if (destructive) Text(stringResource(R.string.warn_body))
                    if (destructive && targets.any { it.sensitive }) Text(stringResource(R.string.warn_sensitive), color = Amber)
                    if (targets.size < list.size) Text(stringResource(R.string.blocked), color = Red)
                    Spacer(Modifier.height(8.dp))
                    targets.forEach { Text("• ${it.name}\n  ${it.pkg}", style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(enabled = access != Access.NONE && targets.isNotEmpty(), onClick = {
                    pending = null
                    scope.launch {
                        busy = true
                        results = withContext(Dispatchers.IO) { targets.map { Repo.perform(ctx, action, it) } }
                        access = Shell.access
                        apps = withContext(Dispatchers.IO) { Repo.load(ctx) }
                        busy = false
                    }
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    results?.let { list ->
        AlertDialog(
            onDismissRequest = { results = null },
            title = { Text(stringResource(R.string.result)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    list.forEach { Text("${if (it.ok) "✓" else "✗"} ${it.pkg}\n${it.output}", color = if (it.ok) Green else Red) }
                }
            },
            confirmButton = { TextButton(onClick = { results = null }) { Text(stringResource(R.string.ok)) } },
        )
    }
}

private fun label(a: Action) = when (a) {
    Action.UNINSTALL -> R.string.uninstall
    Action.DISABLE -> R.string.disable
    Action.ENABLE -> R.string.enable
    Action.RESTORE -> R.string.restore
}

@Composable
private fun Info(title: Int, value: String, color: Color = Color.Unspecified) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.titleLarge, color = color)
        }
    }
}

@Composable
private fun Dashboard(apps: List<AppItem>, access: Access, connect: () -> Unit, setup: () -> Unit, deepScan: () -> Unit, open: (Filter) -> Unit) {
    val ctx = LocalContext.current
    val stat = remember(apps) { StatFs(Environment.getDataDirectory().path) }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Info(R.string.device, "${Build.MANUFACTURER} ${Build.MODEL}")
        Info(R.string.android, "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { Info(R.string.system_apps, apps.count(Filter.SYSTEM.match).toString(), Blue) }
            Box(Modifier.weight(1f)) { Info(R.string.installed_apps, apps.count(Filter.ALL.match).toString(), Green) }
        }
        Info(
            R.string.storage,
            Formatter.formatFileSize(ctx, stat.totalBytes - stat.availableBytes) + " / " +
                Formatter.formatFileSize(ctx, stat.totalBytes) + "\n" +
                stringResource(R.string.free, Formatter.formatFileSize(ctx, stat.availableBytes)),
        )
        LinearProgressIndicator(
            progress = { 1f - stat.availableBytes.toFloat() / stat.totalBytes }, Modifier.fillMaxWidth(),
        )
        val prefs = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
        val scanAt = prefs.getLong("scanAt", 0)
        if (scanAt > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { Info(R.string.junk, Formatter.formatFileSize(ctx, prefs.getLong("junk", 0)), Green) }
                Box(Modifier.weight(1f)) { Info(R.string.reviewable, Formatter.formatFileSize(ctx, prefs.getLong("review", 0)), Amber) }
            }
            Info(R.string.last_scan, DateFormat.getDateFormat(ctx).format(Date(scanAt)) + " " + DateFormat.getTimeFormat(ctx).format(Date(scanAt)))
        }
        // CleanerScreen asks for the storage permission if it is missing.
        Button(onClick = deepScan, Modifier.fillMaxWidth().height(64.dp)) {
            Text(stringResource(R.string.deep_scan), style = MaterialTheme.typography.titleLarge)
        }
        Info(
            R.string.access,
            stringResource(
                when (access) {
                    Access.ROOT -> R.string.root_ok
                    Access.ADB -> R.string.adb_ok
                    Access.NONE -> R.string.no_access
                }
            ),
            if (access == Access.NONE) Red else Green,
        )
        if (access == Access.NONE) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = connect) { Text(stringResource(R.string.connect)) }
            OutlinedButton(onClick = setup) { Text(stringResource(R.string.setup)) }
        }
        OutlinedButton(onClick = { open(Filter.ALL) }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.scan))
        }
        OutlinedButton(onClick = { open(Filter.BLOAT) }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.scan_bloat))
        }
    }
}

@Composable
private fun AppIcon(pkg: String) {
    val pm = LocalContext.current.packageManager
    val icon by produceState<ImageBitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val drawable = pm.getApplicationInfo(pkg, android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES).loadIcon(pm)
                val bitmap = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
                drawable.setBounds(0, 0, 96, 96)
                drawable.draw(android.graphics.Canvas(bitmap))
                bitmap.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(Modifier.size(44.dp)) { icon?.let { Image(it, null, Modifier.fillMaxSize()) } }
}

@Composable
private fun AppList(apps: List<AppItem>, filter: Filter, setFilter: (Filter) -> Unit, act: (Action, List<AppItem>) -> Unit) {
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var selected by remember(filter) { mutableStateOf(setOf<String>()) }
    var detail by remember { mutableStateOf<AppItem?>(null) }
    val shown = apps.filter {
        filter.match(it) && (it.name.contains(query, true) || it.pkg.contains(query, true))
    }
    val chosen = apps.filter { it.pkg in selected }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            placeholder = { Text(stringResource(R.string.search)) },
            leadingIcon = { Icon(Icons.Filled.Search, null) }, singleLine = true,
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            Filter.entries.forEach {
                FilterChip(
                    selected = filter == it, onClick = { setFilter(it) },
                    label = { Text("${stringResource(it.title)} ${apps.count(it.match)}") },
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
        }
        if (shown.isEmpty()) Text(stringResource(R.string.empty), Modifier.padding(24.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(shown, key = { it.pkg }) { app ->
                Row(
                    Modifier.fillMaxWidth().clickable { detail = app }.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(app.pkg)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(app.name)
                        Text(app.pkg, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        Row {
                            val state = when {
                                !app.installed -> R.string.removed
                                !app.enabled -> R.string.disabled
                                else -> R.string.installed
                            }
                            Text(
                                Formatter.formatFileSize(ctx, app.size) + " · " +
                                    stringResource(if (app.system) R.string.system else R.string.user) + " · " +
                                    stringResource(state),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (app.critical) Text(" · " + stringResource(R.string.protected_app), color = Red, style = MaterialTheme.typography.bodySmall)
                            if (app.sensitive) Text(" · " + stringResource(R.string.sensitive), color = Amber, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Checkbox(
                        checked = app.pkg in selected, enabled = !app.critical,
                        onCheckedChange = { selected = if (it) selected + app.pkg else selected - app.pkg },
                    )
                }
            }
        }
        if (chosen.isNotEmpty()) {
            Text("${chosen.size} ${stringResource(R.string.selected)}", Modifier.padding(start = 12.dp, end = 12.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val actions = if (filter == Filter.REMOVED) listOf(Action.RESTORE) else listOf(Action.UNINSTALL, Action.DISABLE, Action.ENABLE)
                actions.forEach { a -> Button(onClick = { act(a, chosen); selected = emptySet() }) { Text(stringResource(label(a))) } }
                TextButton(onClick = { selected = emptySet() }) { Text(stringResource(R.string.cancel)) }
            }
        }
    }

    detail?.let { app -> Detail(app, { detail = null }) { detail = null; act(it, listOf(app)) } }
}

@Composable
private fun Detail(app: AppItem, close: () -> Unit, act: (Action) -> Unit) {
    val ctx = LocalContext.current
    val copied = stringResource(R.string.copied)
    AlertDialog(
        onDismissRequest = close,
        title = { Text(app.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.info) + ": " + app.pkg)
                Text(stringResource(R.string.version) + ": " + app.version)
                Text(stringResource(R.string.size) + ": " + Formatter.formatFileSize(ctx, app.size))
                Text(stringResource(R.string.type) + ": " + stringResource(if (app.system) R.string.system else R.string.user))
                Text(stringResource(R.string.installed_on) + ": " + DateFormat.getDateFormat(ctx).format(Date(app.installedAt)))
                if (app.critical) Text(stringResource(R.string.protected_app), color = Red)
                if (!app.installed) Button(onClick = { act(Action.RESTORE) }) { Text(stringResource(R.string.restore)) }
                else {
                    if (!app.critical) Button(onClick = { act(Action.UNINSTALL) }) { Text(stringResource(R.string.uninstall)) }
                    if (!app.enabled) Button(onClick = { act(Action.ENABLE) }) { Text(stringResource(R.string.enable)) }
                    else if (!app.critical) OutlinedButton(onClick = { act(Action.DISABLE) }) { Text(stringResource(R.string.disable)) }
                    OutlinedButton(onClick = {
                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.pkg, null)))
                    }) { Text(stringResource(R.string.open_settings)) }
                    // The normal Android uninstaller works for user apps without ADB.
                    if (!app.system && !app.critical) OutlinedButton(onClick = {
                        ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.pkg, null)))
                    }) { Text(stringResource(R.string.uninstall) + " (Android)") }
                }
                TextButton(onClick = {
                    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("package", app.pkg))
                    Toast.makeText(ctx, copied, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.copy)) }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.ok)) } },
    )
}

@Composable
private fun History() {
    val ctx = LocalContext.current
    var entries by remember { mutableStateOf(Repo.history(ctx)) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        if (entries.isEmpty()) Text(stringResource(R.string.empty))
        else TextButton(onClick = { Repo.clearHistory(ctx); entries = emptyList() }) { Text(stringResource(R.string.clear)) }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(entries) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("${if (it.ok) "✓" else "✗"} ${it.action} — ${it.pkg}", color = if (it.ok) Green else Red)
                        Text(it.output, style = MaterialTheme.typography.bodySmall)
                        Text(
                            DateFormat.getDateFormat(ctx).format(Date(it.time)) + " " + DateFormat.getTimeFormat(ctx).format(Date(it.time)),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(apps: List<AppItem>, access: Access, connect: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var port by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var showKeep by remember { mutableStateOf(false) }
    val saved = stringResource(R.string.saved)
    val failed = stringResource(R.string.failed)
    val paired = stringResource(R.string.paired)

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { Repo.backup(ctx, uri, apps) }.isSuccess }
            Toast.makeText(ctx, if (ok) saved else failed, Toast.LENGTH_SHORT).show()
        }
    }
    // Pairing starts whether or not the permission is granted; manual entry still works without it.
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { PairingService.start(ctx) }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.setup), style = MaterialTheme.typography.titleLarge, color = Blue)
        if (Build.VERSION.SDK_INT >= 30) {
            listOf(R.string.step1, R.string.step2, R.string.step3, R.string.step4).forEach { Text(stringResource(it)) }
            Button(onClick = {
                if (Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                else PairingService.start(ctx)
            }) { Text(stringResource(R.string.start_pairing)) }
        } else {
            Text(stringResource(R.string.step1))
            Text(stringResource(R.string.old_android))
        }
        OutlinedButton(onClick = {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
        }) { Text(stringResource(R.string.dev_options)) }
        if (access == Access.NONE) OutlinedButton(onClick = connect) { Text(stringResource(R.string.connect)) }

        if (Build.VERSION.SDK_INT >= 30) {
            Text(stringResource(R.string.manual))
            val number = KeyboardOptions(keyboardType = KeyboardType.Number)
            OutlinedTextField(port, { port = it }, label = { Text(stringResource(R.string.port)) }, keyboardOptions = number)
            OutlinedTextField(code, { code = it }, label = { Text(stringResource(R.string.code)) }, keyboardOptions = number)
            OutlinedButton(enabled = port.toIntOrNull() != null && code.length == 6, onClick = {
                scope.launch {
                    message = withContext(Dispatchers.IO) {
                        runCatching {
                            check(Shell.adb(ctx).pair(AndroidUtils.getHostIpAddress(ctx), port.toInt(), code))
                            paired
                        }.getOrElse { "$failed: ${it.message.orEmpty()}" }
                    }
                    connect()
                }
            }) { Text(stringResource(R.string.pair)) }
            Text(message)
        }

        HorizontalDivider()
        Text(stringResource(R.string.language), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { (ctx as MainActivity).setLanguage("ar") }) { Text("العربية") }
            OutlinedButton(onClick = { (ctx as MainActivity).setLanguage("en") }) { Text("English") }
        }
        OutlinedButton(onClick = { export.launch("apps-backup.json") }) { Text(stringResource(R.string.backup)) }
        TextButton(onClick = { showKeep = !showKeep }) { Text(stringResource(R.string.keep_list)) }
        if (showKeep) apps.filter { it.installed && (it.critical || it.sensitive) }.forEach {
            Text("${it.name} — ${it.pkg}", color = if (it.critical) Red else Amber, style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider()
        Text(stringResource(R.string.about), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.about_text))
    }
}
