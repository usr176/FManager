package com.test.files

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.content.*
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Process
import android.provider.Settings
import android.system.Os
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import org.json.JSONTokener
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.text.DateFormat
import java.util.Date

@Composable fun Viewer(vm: Vm, s: Screen.Open) = when (vm.kind(s.path)) {
    "image" -> ImageViewer(s.path)
    "video" -> VideoViewer(s.path)
    else -> Editor(vm, s.path)
}

@Composable fun ImageViewer(path: String) {
    var scale by remember { mutableStateOf(1f) }
    var off by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().clipToBounds().background(Color.Black)
        .pointerInput(path) { detectTapGestures(onDoubleTap = { scale = if (scale > 1f) 1f else 2.5f; off = Offset.Zero }) }
        .pointerInput(path) {
            detectTransformGestures { _, pan, zoom, _ ->
                scale = (scale * zoom).coerceIn(1f, 8f)
                val x = size.width * (scale - 1) / 2; val y = size.height * (scale - 1) / 2
                off = Offset((off.x + pan.x).coerceIn(-x, x), (off.y + pan.y).coerceIn(-y, y))
            }
        }) {
        AsyncImage(File(path), null, Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = off.x, translationY = off.y))
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable fun VideoViewer(path: String) {
    val activity = LocalContext.current as ComponentActivity
    val player = remember { ExoPlayer.Builder(activity).build().apply { setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path)))); prepare(); playWhenReady = true } }
    DisposableEffect(Unit) {
        val watch = object : DefaultLifecycleObserver { override fun onStop(owner: LifecycleOwner) = player.pause() }
        activity.lifecycle.addObserver(watch)
        onDispose {
            activity.lifecycle.removeObserver(watch); player.release()
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    AndroidView({ c ->
        PlayerView(c).apply {
            this.player = player; keepScreenOn = true
            var wide = false
            setFullscreenButtonClickListener {
                wide = !wide
                activity.requestedOrientation = if (wide) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }, Modifier.fillMaxSize().background(Color.Black))
}

fun pretty(s: String): String {
    val out = StringBuilder(); var depth = 0; var str = false; var esc = false
    fun line() { out.append('\n'); repeat(depth) { out.append("  ") } }
    for (c in s) {
        if (str) { out.append(c); if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') str = false; continue }
        when (c) {
            '"' -> { str = true; out.append(c) }
            '{', '[' -> { out.append(c); depth++; line() }
            '}', ']' -> { depth = (depth - 1).coerceAtLeast(0); line(); out.append(c) }
            ',' -> { out.append(c); line() }
            ':' -> out.append(": ")
            else -> if (!c.isWhitespace()) out.append(c)
        }
    }
    return out.toString()
}

@Composable fun Editor(vm: Vm, path: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val chunks = remember { mutableStateListOf<String>() }
    var state by remember { mutableStateOf("Loading…") }
    var edits by remember { mutableStateOf(0) }
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()
    fun split(s: String) = s.split('\n').chunked(60).map { it.joinToString("\n") }
    LaunchedEffect(path) {
        withContext(Dispatchers.IO) {
            runCatching {
                require(File(path).length() <= 20 * 1024 * 1024) { "File is over 20 MB" }
                val b = File(path).readBytes()
                require(0.toByte() !in b) { "This looks like a binary file" }
                split(Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString())
            }
        }.onSuccess { chunks.addAll(it); state = "" }.onFailure { state = it.message ?: "Not UTF-8 text" }
    }
    if (state.isNotEmpty()) { T(state, color = Dim, m = Modifier.padding(16.dp)); return }
    val mono = vm.ext(path) !in listOf("txt", "md")
    val style = TextStyle(color = Fg, fontSize = 13.sp, fontFamily = if (mono) FontFamily.Monospace else SF)
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("Save") {
                val snapshot = chunks.toList(); val at = edits
                scope.launch {
                    val r = withContext(Dispatchers.IO) { runCatching {
                        require(!vm.restricted(path)) { "Protected folder" }
                        val tmp = File.createTempFile(".fm", ".tmp", File(path).parentFile)
                        try { tmp.writeText(snapshot.joinToString("\n")); check(tmp.renameTo(File(path))) { "Save failed" } } finally { tmp.delete() }
                    } }
                    if (r.isSuccess) { vm.dirty = edits != at; toast("Saved") } else toast(r.exceptionOrNull()?.message ?: "Save failed")
                }
            }
            if (vm.ext(path) == "json") Btn("Pretty Print", false) {
                val all = chunks.joinToString("\n")
                runCatching { JSONTokener(all).let { t -> t.nextValue(); require(t.nextClean() == 0.toChar()) } }
                    .onSuccess { val p = split(pretty(all)); chunks.clear(); chunks.addAll(p); edits++; vm.dirty = true }
                    .onFailure { toast("Invalid JSON") }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp)) {
            items(chunks.size) { n ->
                BasicTextField(chunks[n], { if (it != chunks[n]) { edits++; vm.dirty = true }; chunks[n] = it },
                    Modifier.fillMaxWidth(), textStyle = style, cursorBrush = SolidColor(Orange))
            }
        }
    }
}

data class AppInfo(val pkg: String, val name: String, val size: Long, val icon: ImageBitmap)

fun usageAllowed(c: Context) = c.getSystemService(AppOpsManager::class.java)
    .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED

fun loadApps(c: Context, all: Boolean = false): List<AppInfo> {
    val pm = c.packageManager
    val stats = c.getSystemService(StorageStatsManager::class.java)
    val full = usageAllowed(c)
    return pm.getInstalledApplications(0)
        .filter { all || it.flags and ApplicationInfo.FLAG_SYSTEM == 0 || pm.getLaunchIntentForPackage(it.packageName) != null }
        .map { a ->
            val apk = (listOf(a.sourceDir) + a.splitSourceDirs.orEmpty()).sumOf { File(it).length() }
            val size = if (full) runCatching {
                stats.queryStatsForPackage(a.storageUuid, a.packageName, Process.myUserHandle()).let { it.appBytes + it.dataBytes }
            }.getOrDefault(apk) else apk
            AppInfo(a.packageName, a.loadLabel(pm).toString(), size, a.loadIcon(pm).toBitmap(96, 96).asImageBitmap())
        }.sortedByDescending { it.size }
}

@Composable fun Apps(vm: Vm) {
    val ctx = LocalContext.current
    val list by produceState<List<AppInfo>?>(null, vm.tick) { value = withContext(Dispatchers.IO) { loadApps(ctx) } }
    LazyColumn(Modifier.fillMaxSize()) {
        if (!usageAllowed(ctx)) item {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T("Showing APK size only", 13, Dim)
                Btn("Allow usage access") { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            }
        }
        if (list == null) item { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Spinner(); T("Loading apps…", color = Dim, m = Modifier.padding(start = 10.dp)) } }
        items(list.orEmpty(), key = { it.pkg }) { a ->
            Row(Modifier.fillMaxWidth().clickable {
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.pkg}")))
            }.padding(14.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(a.icon, null, Modifier.size(38.dp))
                T(a.name, m = Modifier.weight(1f).padding(horizontal = 12.dp))
                T(Formatter.formatShortFileSize(ctx, a.size), 12, Dim)
            }
        }
    }
}

@Composable fun Breakdown(vm: Vm, s: Screen.Breakdown) {
    val ctx = LocalContext.current
    val v = vm.vols.find { it.path == s.path }
    if (v == null) { T("Storage was removed", color = Dim, m = Modifier.padding(16.dp)); return }
    val internal = v.path == vm.root
    val apps by produceState<Long?>(null, vm.tick) {
        if (internal && usageAllowed(ctx)) value = withContext(Dispatchers.IO) { loadApps(ctx, true).sumOf { it.size } }
    }
    val colors = listOf(0xFF3B82F6, 0xFFEC4899, 0xFFA855F7, 0xFF22C55E, 0xFF14B8A6, 0xFFEAB308, 0xFFF97316, 0xFF64748B, 0xFFEF4444).map { Color(it) }
    val sums = vm.usage[v.path].orEmpty()
    val files = Cats.dropLast(1).map { it to (sums[it] ?: 0L) }
    // Same method as stock Android: whole volume minus the data partition
    val system = if (internal) (v.total - android.os.Environment.getDataDirectory().totalSpace).coerceAtLeast(0) else 0L
    val known = files + ("Apps" to (apps ?: 0L)) + ("System" to system)
    val rows = known + ("Other" to (v.total - v.free - known.sumOf { it.second }).coerceAtLeast(0))
    Column(Modifier.verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        UsageBar(v.total, rows.map { it.second }, colors)
        if (internal && apps == null && usageAllowed(ctx)) Row { Spinner(); T("Measuring apps…", 13, Dim, m = Modifier.padding(start = 10.dp)) }
        rows.forEachIndexed { n, (name, size) ->
            if (internal || (name != "Apps" && name != "System")) Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(colors[n]))
                T(name, m = Modifier.weight(1f).padding(start = 10.dp)); T(Formatter.formatShortFileSize(ctx, size), 12, Dim)
            }
        }
        if (internal && !usageAllowed(ctx)) Btn("Allow usage access for app sizes", false) { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
    }
}

@Composable fun SettingsPage(vm: Vm) {
    val ctx = LocalContext.current
    val version = remember { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" }
    val themes = listOf("System default", "Light", "Dark")
    var open by remember { mutableStateOf(false) }
    fun visit(url: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        T("Appearance", 12, Dim, true)
        Column(Modifier.fillMaxWidth().card()) {
            Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                T("Theme", m = Modifier.weight(1f)); T(themes[vm.theme], 13, Dim, m = Modifier.padding(end = 8.dp)); Ic("down", Dim)
            }
            if (open) themes.forEachIndexed { n, s -> Option(s, vm.theme == n) { vm.saveTheme(n); open = false } }
        }
        T("Version: $version", 13, Dim, m = Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp))
        Column(Modifier.fillMaxWidth().card().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            T("About app", 22, bold = true)
            BasicText("FManager is a fast, compact file manager to browse, organise and open the files on your phone and SD card.",
                style = TextStyle(color = Fg, fontSize = 14.sp, fontFamily = SF))
            T("Development & design:", bold = true)
            Row(Modifier.clickable { visit("https://github.com/usr176") }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                T("@usr176", 15, Accent, true, Modifier.padding(end = 6.dp)); Ic("link", Accent)
            }
            Row(Modifier.fillMaxWidth().ring().background(Orange, RoundedCornerShape(50)).clickable { visit("https://github.com/usr176/FManager") }.padding(22.dp, 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                T("Report a bug", 15, Color(0xFF09090B), true, Modifier.weight(1f)); Ic("bug", Color(0xFF09090B))
            }
        }
    }
}

private fun perms(m: Int) = (8 downTo 0).joinToString("") { b -> (if (m and (1 shl b) != 0) "rwx"[(8 - b) % 3] else '-').toString() + if (b == 6 || b == 3) " " else "" } +
    " (" + Integer.toOctalString(m and 511) + ")"

private fun totals(c: Context, paths: List<String>, alive: () -> Boolean): List<Pair<String, String>> {
    var files = 0; var dirs = 0; var bytes = 0L; var disk = 0L
    paths.forEach { p -> File(p).walkTopDown().forEach { f ->
        check(alive())
        if (f.isDirectory) dirs++ else { files++; bytes += f.length() }
        runCatching { disk += Os.stat(f.path).st_blocks * 512 }
    } }
    val out = mutableListOf("Size" to Formatter.formatFileSize(c, bytes), "Size on disk" to Formatter.formatFileSize(c, disk))
    if (paths.size > 1 || File(paths[0]).isDirectory) out.add("Contains" to "$files files, ${if (paths.size > 1) dirs else dirs - 1} folders")
    return out
}

private fun details(paths: List<String>): List<Pair<String, String>> {
    if (paths.size > 1) return emptyList()
    val out = mutableListOf<Pair<String, String>>()
    val f = File(paths[0])
    val a = Files.readAttributes(f.toPath(), BasicFileAttributes::class.java)
    val date = DateFormat.getDateTimeInstance()
    out.add("Type" to if (f.isDirectory) "Folder" else MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "Unknown")
    out.add("Full path" to f.path)
    out.add("Last Modified" to date.format(Date(a.lastModifiedTime().toMillis())))
    if (f.isFile) {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth > 0) out.add("Resolution" to "${o.outWidth}x${o.outHeight}")
    }
    return out
}

@Composable fun Properties(paths: List<String>, close: () -> Unit) = Sheet(close) {
    val ctx = LocalContext.current
    val info by produceState(emptyList<Pair<String, String>>()) {
        value = withContext(Dispatchers.IO) { runCatching { details(paths) }.getOrElse { listOf("Error" to (it.message ?: "Can't read")) } }
    }
    val sizes by produceState<List<Pair<String, String>>?>(null) {
        value = withContext(Dispatchers.IO) { runCatching { totals(ctx, paths) { isActive } }.getOrElse { listOf("Size" to "Unavailable") } }
    }
    val rows = sizes.orEmpty() + info
    val name = if (paths.size == 1) File(paths[0]).name else "${paths.size} items"
    T("File information", 20, bold = true)
    BasicText(name, style = TextStyle(color = Fg, fontSize = 16.sp, fontFamily = SF))
    if (sizes == null) Row(verticalAlignment = Alignment.CenterVertically) { Spinner(); T("Calculating size…", 13, Dim, m = Modifier.padding(start = 10.dp)) }
    rows.forEach { (k, v) ->
        Row {
            BasicText("$k:", Modifier.width(100.dp), TextStyle(color = Dim, fontSize = 13.sp, fontFamily = SF))
            BasicText(v, Modifier.weight(1f), TextStyle(color = Fg, fontSize = 13.sp, fontFamily = SF))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Btn("OK", onClick = close)
    }
}

@Composable fun Spinner() {
    val angle by rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "angle")
    Canvas(Modifier.size(18.dp)) { drawArc(Orange, angle, 270f, false, style = Stroke(2.dp.toPx())) }
}

class Apk(val icon: ImageBitmap?, val installed: Boolean)
private val apkCache = android.util.LruCache<String, Apk>(100)

@Composable fun apkInfo(i: Item): Apk? {
    val ctx = LocalContext.current
    val key = "${i.path}:${i.time}"
    val info by produceState(apkCache.get(key), key) {
        value = apkCache.get(key) ?: withContext(Dispatchers.IO) {
            runCatching {
                val pm = ctx.packageManager
                val p = pm.getPackageArchiveInfo(i.path, 0)!!
                val a = p.applicationInfo!!.apply { sourceDir = i.path; publicSourceDir = i.path }
                Apk(a.loadIcon(pm).toBitmap(96, 96).asImageBitmap(), runCatching { pm.getPackageInfo(p.packageName, 0) }.isSuccess)
            }.getOrDefault(Apk(null, false)).also { apkCache.put(key, it) }
        }
    }
    return info
}
