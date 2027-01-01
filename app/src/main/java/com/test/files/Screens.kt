@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.test.files

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

val Shades = listOf(0xFFFF5A00, 0xFFFF7A14, 0xFFFF9326, 0xFFFFA940, 0xFFFFBE66, 0xFFFFD08C, 0xFFC2540A, 0xFF9A3F0C).map { Color(it) }
val Cats = listOf("Images", "Videos", "Audio", "Docs", "APKs", "Archives", "Other")
val Teals = listOf(0xFF0F766E, 0xFF0D9488, 0xFF14B8A6, 0xFF2DD4BF, 0xFF5EEAD4, 0xFF99F6E4, 0xFF115E59).map { Color(it) }

fun List<Item>.arrange(q: String, type: String, sort: String, hidden: Boolean = true): List<Item> {
    val l = filter { (hidden || !(it.name.startsWith(".") || it.name == "LOST.DIR" || (it.name == "Android" && it.path.startsWith("/storage/")))) && it.name.contains(q, true) && (type == "All" || (type == "Folders" && it.dir) || (!it.dir && it.cat == type)) }
    val name = compareBy<Item, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
    return when (sort) {
        "Name A–Z" -> l.sortedWith(name)
        "Name Z–A" -> l.sortedWith(name.reversed())
        "Size ascending" -> l.sortedBy { it.size }
        "Size descending" -> l.sortedByDescending { it.size }
        else -> l
    }
}

@Composable fun Sheet(close: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Dialog(close) {
    Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp).fillMaxWidth().card().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}
@Composable fun Option(s: String, on: Boolean, click: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(8.dp)) { T(s, color = if (on) Accent else Fg, bold = on) }

@Composable fun Main(vm: Vm) {
    BackHandler(vm.stack.size > 1 || vm.selected.isNotEmpty() || vm.query != null) { vm.back() }
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    var panel by remember { mutableStateOf("") }
    val screen = vm.stack.last()
    val ctx = LocalContext.current
    val browsing = screen is Screen.Folder || screen is Screen.Category
    Column(Modifier.fillMaxSize()) {
        val bar = when { vm.clip.isNotEmpty() -> if (vm.cut) Color(0x55B45309) else Color(0x552563EB); vm.selected.isNotEmpty() -> Line; else -> Bg }
        Row(Modifier.fillMaxWidth().background(bar).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (Ops.status != null) IconBtn("x") { Ops.cancelled = true }
            else if (vm.clip.isNotEmpty()) IconBtn("x") { vm.clip = emptyList() }
            else if (vm.stack.size > 1 || vm.selected.isNotEmpty()) IconBtn("back") { vm.back() }
            val title = when {
                Ops.status != null -> "${Ops.status} · ${Ops.bytes / 1048576} MB"
                vm.clip.isNotEmpty() -> "${if (vm.cut) "Move" else "Copy"} · ${vm.clip.size} items"
                vm.selected.isNotEmpty() -> "${vm.selected.size} selected"
                screen is Screen.Folder -> vm.vols.find { it.path == screen.path }?.name ?: File(screen.path).name.ifEmpty { "Root /" }
                screen == Screen.Explorer -> "Explorer"
                screen == Screen.Settings -> "Settings"
                screen is Screen.Category -> screen.name
                screen is Screen.Breakdown -> screen.name
                screen is Screen.Open -> File(screen.path).name
                screen == Screen.Apps -> "Installed apps"
                else -> "FManager"
            }
            T(title, 18, bold = true, m = Modifier.weight(1f).padding(horizontal = 6.dp))
            if (vm.clip.isNotEmpty() && screen is Screen.Folder && Ops.status == null && screen.path !in vm.warnings && screen.path.startsWith("/storage/")) IconBtn("paste") { vm.paste(screen.path) }
            if (vm.selected.isNotEmpty()) IconBtn("more") { menu = true }
            else if (screen == Screen.Home) {
                IconBtn("settings") { vm.open(Screen.Settings) }
                IconBtn("search") { vm.open(Screen.Category("Search")); vm.query = "" }
            } else if (browsing) {
                IconBtn("search") { vm.query = if (vm.query == null) "" else null }
                IconBtn("filter") { panel = "filter" }
            }
        }
        val q = vm.query
        if (browsing && q != null) BasicTextField(q, { vm.query = it }, Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).card().padding(14.dp),
            singleLine = true, textStyle = TextStyle(color = Fg, fontSize = 16.sp, fontFamily = SF), cursorBrush = SolidColor(Orange))
        Crossfade(screen, Modifier.weight(1f), tween(180), label = "screen") { screen -> when (screen) {
            Screen.Settings -> SettingsPage(vm)
            Screen.Home -> Home(vm)
            Screen.Explorer -> Explorer(vm)
            Screen.Apps -> Apps(vm)
            is Screen.Breakdown -> Breakdown(vm, screen)
            is Screen.Open -> key(screen.path) { Viewer(vm, screen) }
            is Screen.Folder -> key(screen.path) {
                val warning = vm.warnings[screen.path]
                val raw = vm.folders[screen.path]
                val list by produceState(emptyList<Item>(), raw, q, vm.type, vm.sort, vm.showHidden) {
                    value = withContext(Dispatchers.Default) { raw.orEmpty().arrange(q ?: "", vm.type, vm.sort, vm.showHidden) }
                }
                if (warning != null) Column(Modifier.padding(14.dp).fillMaxWidth().card().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    T("⚠ Restricted folder", 16, Orange, true)
                    BasicText(warning, style = TextStyle(color = Dim, fontSize = 13.sp, fontFamily = SF))
                } else LazyColumn(Modifier.fillMaxSize(), state = vm.scroll.getOrPut(screen.path) { LazyListState() }.also { state ->
                    LaunchedEffect(list, vm.highlight) {
                        val at = list.indexOfFirst { it.path == vm.highlight }
                        if (at >= 0) { state.scrollToItem(at); kotlinx.coroutines.delay(2000); vm.highlight = null }
                    }
                }) {
                    if (raw != null && raw.isEmpty()) item { T("Empty folder", color = Dim, m = Modifier.padding(16.dp)) }
                    items(list, key = { it.path }) { FileRow(vm, it) }
                }
            }
            is Screen.Category -> {
                val list by produceState(emptyList<Item>(), screen.name, q, vm.type, vm.sort, vm.index) {
                    value = withContext(Dispatchers.Default) {
                        val base = when (screen.name) {
                            "Search" -> if ((q?.length ?: 0) < 2) emptyList() else vm.index
                            "Downloads" -> vm.index.filter { it.path.startsWith("${vm.root}/Download/") }
                            else -> vm.byCat[screen.name].orEmpty()
                        }
                        base.arrange(q ?: "", vm.type, vm.sort)
                    }
                }
                val days by produceState(emptyMap<String, List<Item>>(), list) {
                    value = withContext(Dispatchers.Default) { list.groupBy { if (vm.sort == "Default") day(it.time) else vm.sort } }
                }
                if (list.isEmpty()) T(if (screen.name == "Search" && (q?.length ?: 0) < 2) "Type at least 2 letters" else "No files here", color = Dim, m = Modifier.padding(16.dp))
                else if (screen.name == "Images" || screen.name == "Videos") LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    days.forEach { (d, files) ->
                        item(key = d, span = { GridItemSpan(maxLineSpan) }) { T(d, 12, Dim, true, Modifier.padding(14.dp, 12.dp)) }
                        items(files, key = { it.path }) { Tile(vm, it) }
                    }
                } else LazyColumn(Modifier.fillMaxSize()) {
                    days.forEach { (d, files) ->
                        item(key = d) { T(d, 12, Dim, true, Modifier.padding(14.dp, 12.dp)) }
                        items(files, key = { it.path }) { FileRow(vm, it) }
                    }
                }
            }
        } }
        if (screen == Screen.Home || screen == Screen.Explorer || screen is Screen.Folder) BottomBar(vm)
    }
    if (panel == "filter") Sheet({ panel = "" }) {
        T("Type", 12, Dim, true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf("All", "Folders") + Cats).forEach { s -> Chip(s, vm.type == s) { vm.type = s } }
        }
        T("Sort", 12, Dim, true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Default", "Name A–Z", "Name Z–A", "Size ascending", "Size descending").forEach { s -> Chip(s, vm.sort == s) { vm.sort = s } }
        }
        T("Visibility", 12, Dim, true)
        Chip("Show hidden & system files", vm.showHidden) { vm.toggleHidden() }
        Btn("Done") { panel = "" }
    }
    if (menu) Sheet({ menu = false }) {
        val one = vm.selected.size == 1
        val zip = one && vm.selected.first().endsWith(".zip", true)
        Column {
            listOf("Open", "Open location", "Copy", "Cut", "Rename", "Compress", "Extract", "Share", "Delete", "Properties")
                .filter { (one || (it != "Open" && it != "Rename")) && (it != "Open location" || (one && (screen == Screen.Home || screen is Screen.Category))) && (it != "Extract" || zip) }
                .forEach { a ->
                    Row(Modifier.fillMaxWidth().clickable {
                        menu = false
                        val dir = File(vm.selected.first()).parent ?: vm.root
                        when (a) {
                            "Open location" -> vm.locate(dir)
                            "Open" -> {
                                val f = File(vm.selected.first())
                                vm.selected = emptySet()
                                if (f.isDirectory) vm.open(Screen.Folder(f.path)) else vm.openFile(ctx, Item(f.path, false, f.length(), f.lastModified()))
                            }
                            "Copy", "Cut" -> {
                                vm.cut = a == "Cut"; vm.clip = vm.selected.toList(); vm.selected = emptySet()
                                if (vm.stack.last() !is Screen.Folder) vm.locate(dir)
                            }
                            "Share" -> share(ctx, vm.selected)
                            "Compress" -> { vm.compress(); if (screen !is Screen.Folder) vm.locate(dir) }
                            "Extract" -> { vm.extract(); if (screen !is Screen.Folder) vm.locate(dir) }
                            else -> dialog = a
                        }
                    }.padding(8.dp, 13.dp)) { Ic(a); T(a, m = Modifier.padding(start = 14.dp)) }
                }
        }
    }
    if (dialog == "Properties" && vm.selected.isNotEmpty()) Properties(vm.selected.toList()) { dialog = "" }
    else if (dialog.isNotEmpty() && vm.selected.isNotEmpty()) Sheet({ dialog = "" }) {
        val first = vm.selected.first()
        var name by remember { mutableStateOf(File(first).name) }
        T(if (dialog == "Delete") "Delete ${vm.selected.size} item(s) permanently?" else dialog, 16, bold = true)
        if (dialog == "Rename") BasicTextField(name, { name = it }, Modifier.fillMaxWidth().card().padding(12.dp),
            singleLine = true, textStyle = TextStyle(color = Fg, fontSize = 15.sp, fontFamily = SF), cursorBrush = SolidColor(Orange))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("Cancel", false) { dialog = "" }
            Btn(dialog) { if (dialog == "Delete") vm.delete() else vm.rename(first, name.trim()); dialog = ""; if (screen !is Screen.Folder) vm.locate(File(first).parent ?: vm.root) }
        }
    }
    val job = Ops.status
    if (job != null && job != "Renaming" && !Ops.background) Sheet({}) {
        Row(verticalAlignment = Alignment.CenterVertically) { Spinner(); T(job, 16, bold = true, m = Modifier.padding(start = 12.dp)) }
        T("${Formatter.formatFileSize(ctx, Ops.bytes)} processed", 13, Dim)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("Run in background") { Ops.background = true }
            Btn("Cancel", false) { Ops.cancelled = true }
        }
    }
    if (vm.askDiscard) Sheet({ vm.askDiscard = false }) {
        T("Discard unsaved changes?", 16, bold = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("Keep editing", false) { vm.askDiscard = false }
            Btn("Discard") { vm.askDiscard = false; vm.dirty = false; vm.back() }
        }
    }
}

@Composable fun StorageCard(vm: Vm, v: Vol, title: String, color: Color, colors: List<Color>) {
    val ctx = LocalContext.current
    val used = v.total - v.free
    val known = Cats.map { vm.usage[v.path]?.get(it) ?: 0L }
    Column(Modifier.fillMaxWidth().card().clickable { vm.open(Screen.Breakdown(v.path, title)) }.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Ic(if (title == "SD Card") "sd" else "drive", color); T(title, 14, color, true, Modifier.padding(start = 8.dp)) }
        UsageBar(v.total, known + (used - known.sum()), colors)
        listOf("Total" to v.total, "Used" to used, "Free" to v.free).forEach { (k, n) ->
            Row { T(k, 13, Dim, m = Modifier.weight(1f)); T(Formatter.formatShortFileSize(ctx, n), 13, bold = true) }
        }
    }
}

@Composable fun UsageBar(total: Long, parts: List<Long>, colors: List<Color>) = Row(Modifier.fillMaxWidth().height(10.dp).background(Line)) {
    var rest = total.coerceAtLeast(1)
    parts.forEachIndexed { n, p ->
        val w = p.coerceIn(0, rest); rest -= w
        if (w > 0) Box(Modifier.weight(w.toFloat()).fillMaxHeight().background(colors[n % colors.size]))
    }
    if (rest > 0) Spacer(Modifier.weight(rest.toFloat()))
}

@Composable fun Home(vm: Vm) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val full = maxHeight
    val wide = maxWidth > 600.dp
    val ctx = LocalContext.current
    fun fmt(n: Long) = Formatter.formatShortFileSize(ctx, n)
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.heightIn(min = full).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Images", "Videos", "Audio", "Docs", "Downloads", "APKs", "Archives", "Apps").chunked(if (wide) 8 else 4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { c ->
                            Column(Modifier.weight(1f).card().clickable { vm.open(if (c == "Apps") Screen.Apps else Screen.Category(c)) }.padding(vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Ic(c, Orange); T(c, 12, bold = true)
                            }
                        }
                    }
                }
                vm.vols.firstOrNull()?.let { StorageCard(vm, it, "Internal Storage", Accent, Shades) }
                val cards = vm.vols.drop(1)
                cards.forEach { StorageCard(vm, it, "SD Card", Teal, Teals) }
                if (cards.isEmpty()) Column(Modifier.fillMaxWidth().card().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Ic("sd", Teal); T("SD Card", 14, Teal, true, Modifier.padding(start = 8.dp)) }
                    T("No card found", 13, Dim)
                    val sm = ctx.getSystemService(android.os.storage.StorageManager::class.java)
                    BasicText("Android reports: " + sm.storageVolumes.joinToString { "${it.getDescription(ctx)} (${it.state}, ${if (it.isRemovable) "removable" else "built-in"})" },
                        style = TextStyle(color = Dim, fontSize = 11.sp, fontFamily = SF))
                }
                Spacer(Modifier.weight(1f))
                T("Swipe up for recent files", 12, Dim, m = Modifier.align(Alignment.CenterHorizontally))
            }
        }
        vm.recent.forEach { (header, list) ->
            item(key = header) { T(header, 12, Dim, true, Modifier.padding(14.dp, 12.dp)) }
            items(list, key = { it.path }) { FileRow(vm, it, date = false) { vm.reveal(it.path) } }
        }
    }
}

@Composable fun Tile(vm: Vm, i: Item) {
    val ctx = LocalContext.current
    Box(Modifier.aspectRatio(1f).background(Line).combinedClickable(
        onLongClick = { vm.toggle(i.path) },
        onClick = { if (vm.selected.isNotEmpty()) vm.toggle(i.path) else vm.openFile(ctx, i) })) {
        AsyncImage(File(i.path), i.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (i.path in vm.selected) Box(Modifier.fillMaxSize().background(Color(0x99FF6A00)), Alignment.Center) { T("✓", 22, bold = true) }
    }
}

@Composable fun Explorer(vm: Vm) = LazyColumn(Modifier.fillMaxSize()) {
    val places = vm.vols.map { it.name to it.path } + listOf("Root" to "/", "Storage" to "/storage", "System" to "/system")
    items(places, key = { it.second }) { (name, path) ->
        Row(Modifier.fillMaxWidth().clickable { vm.open(Screen.Folder(path)) }.padding(14.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Badge(Item(path, true, 0, 0))
            Column(Modifier.padding(start = 12.dp)) { T(name); T(path, 11, Dim) }
        }
    }
}

@Composable fun BottomBar(vm: Vm) = Row(Modifier.fillMaxWidth().background(Card)) {
    val inside = vm.stack.any { it == Screen.Explorer || it is Screen.Folder }
    listOf(Triple("Home", "home", false), Triple("Explorer", "All files", true)).forEach { (label, icon, explorer) ->
        val color = if (inside == explorer) Accent else Dim
        Column(Modifier.weight(1f).clickable { vm.tab(explorer) }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Ic(icon, color); T(label, 11, color)
        }
    }
}

@Composable fun Chip(s: String, on: Boolean, click: () -> Unit) = Box(
    Modifier.ring().clip(Shape).background(if (on) Orange else Card).border(1.dp, if (on) Orange else Line, Shape)
        .clickable(onClick = click).padding(14.dp, 10.dp)
) { T(s, 13, if (on) Color(0xFF09090B) else Fg, on) }
