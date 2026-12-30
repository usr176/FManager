package com.test.files

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable fun Main(vm: Vm) {
    BackHandler(vm.stack.size > 1 || vm.selected.isNotEmpty()) { vm.back() }
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    val screen = vm.stack.last()
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        val bar = when { vm.clip.isNotEmpty() -> if (vm.cut) Color(0xFFB45309) else Color(0xFF1D4ED8); vm.selected.isNotEmpty() -> Line; else -> Bg }
        Row(Modifier.fillMaxWidth().background(bar).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (Ops.status != null) IconBtn("x") { Ops.cancelled = true }
            else if (vm.clip.isNotEmpty()) IconBtn("x") { vm.clip = emptyList() }
            else if (vm.stack.size > 1 || vm.selected.isNotEmpty()) IconBtn("back") { vm.back() }
            val title = when {
                Ops.status != null -> "${Ops.status} · ${Ops.bytes / 1048576} MB"
                vm.clip.isNotEmpty() -> "${if (vm.cut) "Move" else "Copy"} · ${vm.clip.size} items"
                vm.selected.isNotEmpty() -> "${vm.selected.size} selected"
                screen is Screen.Folder -> if (screen.path == vm.root) "Internal storage" else File(screen.path).name
                screen is Screen.Category -> screen.name
                else -> "FManager"
            }
            T(title, 18, bold = true, m = Modifier.weight(1f).padding(horizontal = 6.dp))
            if (vm.clip.isNotEmpty() && screen is Screen.Folder && Ops.status == null && screen.path !in vm.warnings) IconBtn("paste") { vm.paste(screen.path) }
            if (vm.selected.isNotEmpty()) IconBtn("more") { menu = true }
            else if (screen == Screen.Home) IconBtn("search") { vm.open(Screen.Category("Search")) }
        }
        when (screen) {
            Screen.Home -> Home(vm)
            is Screen.Folder -> key(screen.path) {
                val list = vm.folders[screen.path]
                val warning = vm.warnings[screen.path]
                if (warning != null) Column(Modifier.padding(14.dp).fillMaxWidth().card().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    T("⚠ Restricted folder", 16, Color(0xFFFBBF24), true)
                    BasicText(warning, style = TextStyle(color = Dim, fontSize = 13.sp, fontFamily = SF))
                }
                else LazyColumn(Modifier.fillMaxSize(), state = vm.scroll.getOrPut(screen.path) { LazyListState() }) {
                    if (list?.isEmpty() == true) item { T("Empty folder", color = Dim, m = Modifier.padding(16.dp)) }
                    items(list.orEmpty(), key = { it.path }, contentType = { it.dir }) { FileRow(vm, it) }
                }
            }
            is Screen.Category -> {
                var q by remember { mutableStateOf("") }
                if (screen.name == "Search") BasicTextField(q, { q = it }, Modifier.fillMaxWidth().padding(14.dp).card().padding(14.dp),
                    singleLine = true, textStyle = TextStyle(fontFamily = SF, color = Fg, fontSize = 16.sp), cursorBrush = SolidColor(Fg))
                val list by produceState(emptyList<Item>(), screen.name, q, vm.index) {
                    value = withContext(Dispatchers.Default) {
                        when (screen.name) {
                            "Search" -> if (q.length < 2) emptyList() else vm.index.filter { it.name.contains(q, true) }
                            "Downloads" -> vm.index.filter { it.path.startsWith("${vm.root}/Download/") }
                            else -> vm.byCat[screen.name].orEmpty()
                        }
                    }
                }
                val days by produceState(emptyMap<String, List<Item>>(), list) {
                    value = withContext(Dispatchers.Default) { list.groupBy { day(it.time) } }
                }
                if (screen.name == "Images" || screen.name == "Videos") LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxSize(),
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
        }
    }
    if (menu) Dialog({ menu = false }) {
        Column(Modifier.width(270.dp).card().padding(6.dp)) {
            val one = vm.selected.size == 1
            val zip = one && vm.selected.first().endsWith(".zip", true)
            listOf("Open", "Copy", "Cut", "Rename", "Compress", "Extract", "Share", "Delete", "Properties")
                .filter { (one || (it != "Open" && it != "Rename")) && (it != "Extract" || zip) }
                .forEach { a ->
                    Row(Modifier.fillMaxWidth().clickable {
                        menu = false
                        when (a) {
                            "Open" -> {
                                val f = File(vm.selected.first())
                                if (f.isDirectory) vm.open(Screen.Folder(f.path)) else view(ctx, Item(f.path, false, f.length(), f.lastModified()))
                            }
                            "Copy", "Cut" -> {
                                vm.cut = a == "Cut"; vm.clip = vm.selected.toList(); vm.selected = emptySet()
                                if (vm.stack.last() !is Screen.Folder) vm.open(Screen.Folder(vm.root))
                            }
                            "Share" -> share(ctx, vm.selected)
                            "Compress" -> vm.compress()
                            "Extract" -> vm.extract()
                            else -> dialog = a
                        }
                    }.padding(12.dp, 13.dp)) { Ic(a); T(a, m = Modifier.padding(start = 14.dp)) }
                }
        }
    }
    if (dialog.isNotEmpty() && vm.selected.isNotEmpty()) Dialog({ dialog = "" }) {
        Column(Modifier.fillMaxWidth().card().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val first = vm.selected.first()
            var name by remember { mutableStateOf(File(first).name) }
            T(if (dialog == "Delete") "Delete ${vm.selected.size} item(s) permanently?" else dialog, bold = true)
            if (dialog == "Rename") BasicTextField(name, { name = it }, Modifier.fillMaxWidth().card().padding(12.dp),
                singleLine = true, textStyle = TextStyle(fontFamily = SF, color = Fg, fontSize = 15.sp), cursorBrush = SolidColor(Fg))
            if (dialog == "Properties") {
                val size by produceState(-1L) {
                    value = withContext(Dispatchers.IO) { vm.selected.sumOf { p -> File(p).walkTopDown().filter { it.isFile }.sumOf { it.length() } } }
                }
                T(if (vm.selected.size == 1) first else "${vm.selected.size} items", 12, Dim)
                T(if (size < 0) "Calculating…" else Formatter.formatFileSize(ctx, size))
            } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("Cancel") { dialog = "" }
                Btn(dialog) { if (dialog == "Delete") vm.delete() else vm.rename(first, name.trim()); dialog = "" }
            }
        }
    }
}

@Composable fun Home(vm: Vm) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val full = maxHeight
    val ctx = LocalContext.current
    fun fmt(n: Long) = Formatter.formatShortFileSize(ctx, n)
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.heightIn(min = full).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val (total, free) = vm.space
                val sums = remember(vm.byCat) { listOf("Videos", "Images", "Audio", "Docs").map { c -> c to vm.byCat[c].orEmpty().sumOf { it.size } } }
                Column(Modifier.fillMaxWidth().card().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    T("Internal storage", 12, Dim)
                    T(fmt(total - free), 38, bold = true)
                    T("of ${fmt(total)} used · ${fmt(free)} free", 12, Dim)
                    Box(Modifier.fillMaxWidth().height(10.dp).background(Line)) {
                        Box(Modifier.fillMaxWidth(if (total > 0) (total - free).toFloat() / total else 0f).fillMaxHeight().background(Fg))
                    }
                    sums.forEach { (c, n) -> Row { T(c, 13, m = Modifier.weight(1f)); T(fmt(n), 12, Dim) } }
                }
                listOf("Images", "Videos", "Audio", "Docs", "Downloads", "APKs", "Archives", "All files").chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { c ->
                            Column(Modifier.weight(1f).card().clickable { vm.open(if (c == "All files") Screen.Folder(vm.root) else Screen.Category(c)) }.padding(vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Ic(c); T(c, 12, bold = true)
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                T("Swipe up for recent files", 12, Dim, m = Modifier.align(Alignment.CenterHorizontally))
            }
        }
        vm.recent.forEach { (header, list) ->
            item(key = header) { T(header, 12, Dim, true, Modifier.padding(14.dp, 12.dp)) }
            items(list, key = { it.path }) { FileRow(vm, it) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable fun Tile(vm: Vm, i: Item) {
    val ctx = LocalContext.current
    Box(Modifier.aspectRatio(1f).background(Line).combinedClickable(
        onLongClick = { vm.toggle(i.path) },
        onClick = { if (vm.selected.isNotEmpty()) vm.toggle(i.path) else view(ctx, i) })) {
        AsyncImage(java.io.File(i.path), i.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (i.path in vm.selected) Box(Modifier.fillMaxSize().background(Color(0x991D4ED8)), Alignment.Center) { T("✓", 22, bold = true) }
    }
}
