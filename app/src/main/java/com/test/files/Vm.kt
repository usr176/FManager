package com.test.files

import android.app.Application
import android.app.usage.StorageStatsManager
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.text.SimpleDateFormat
import java.util.*

data class Vol(val name: String, val path: String, val total: Long, val free: Long)
data class Item(val path: String, val dir: Boolean, val size: Long, val time: Long) {
    val name get() = path.substringAfterLast('/')
    val ext get() = name.substringAfterLast('.', "").lowercase()
    val cat get() = when (ext) {
        "jpg", "jpeg", "png", "webp", "gif", "heic" -> "Images"
        "mp4", "mkv", "webm", "3gp", "mov" -> "Videos"
        "mp3", "m4a", "wav", "ogg", "flac", "opus" -> "Audio"
        "pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "txt", "csv", "md", "log", "kt", "kts", "java", "py", "js", "ts", "c", "cpp", "h", "cs", "html", "css", "xml", "json", "sql", "sh", "yml", "gradle", "properties" -> "Docs"
        "apk" -> "APKs"
        "zip", "rar", "7z", "tar", "gz" -> "Archives"
        else -> "Other"
    }
}
sealed interface Screen {
    data object Home : Screen
    data class Folder(val path: String) : Screen
    data class Category(val name: String) : Screen
    data class Breakdown(val path: String, val name: String) : Screen
    data object Apps : Screen
    data object Settings : Screen
    data object Explorer : Screen
    data class Open(val path: String) : Screen
}

fun day(t: Long): String = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(t))

class Vm(app: Application) : AndroidViewModel(app) {
    val root: String = Environment.getExternalStorageDirectory().path
    var granted by mutableStateOf(false)
    val stack = mutableStateListOf<Screen>(Screen.Home)
    var index by mutableStateOf(emptyList<Item>())
    var byCat by mutableStateOf(emptyMap<String, List<Item>>())
    var recent by mutableStateOf(emptyMap<String, List<Item>>())
    var vols by mutableStateOf(listOf(Vol("Internal storage", root, 0L, 0L)))
    var usage by mutableStateOf(emptyMap<String, Map<String, Long>>())
    var query by mutableStateOf<String?>(null)
    var type by mutableStateOf("All")
    var sort by mutableStateOf("Default")
    var tick by mutableStateOf(0)
    var dirty = false
    var askDiscard by mutableStateOf(false)
    private val prefs = app.getSharedPreferences("settings", 0)
    var theme by mutableStateOf(prefs.getInt("theme", 0)); private set
    var showHidden by mutableStateOf(prefs.getBoolean("hidden", false)); private set
    fun toggleHidden() { showHidden = !showHidden; prefs.edit().putBoolean("hidden", showHidden).apply(); refresh() }
    fun saveTheme(t: Int) { theme = t; prefs.edit().putInt("theme", t).apply() }

    fun ext(p: String) = p.substringAfterLast('/').substringAfterLast('.', "").lowercase()
    fun kind(p: String): String? {
        val i = Item(p, false, 0, 0)
        return when {
            i.cat == "Images" -> "image"
            i.cat == "Videos" -> "video"
            i.cat == "Docs" && i.ext !in listOf("pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx") -> "text"
            else -> null
        }
    }
    fun openFile(c: android.content.Context, i: Item) { if (kind(i.path) != null) open(Screen.Open(i.path)) else view(c, i) }
    val folders = mutableStateMapOf<String, List<Item>>()
    val scroll = HashMap<String, LazyListState>()
    var selected by mutableStateOf(emptySet<String>())
    var clip by mutableStateOf(emptyList<String>())
    var cut by mutableStateOf(false)
    val warnings = mutableStateMapOf<String, String>()
    private var indexJob: Job? = null

    fun open(target: Screen) { val s = if (target is Screen.Folder && target.path == "/sdcard") Screen.Folder(root) else target; selected = emptySet(); query = null; type = "All"; stack.add(s); if (s is Screen.Folder) load(s.path) }
    val locked get() = clip.isNotEmpty() || (Ops.status != null && !Ops.background)
    fun back() {
        val top = stack.last()
        if (selected.isNotEmpty()) selected = emptySet()
        else if (query != null && (top as? Screen.Category)?.name != "Search") query = null
        else if (dirty) askDiscard = true
        else {
            if (top is Screen.Folder && stack.getOrNull(1) == Screen.Explorer && vols.none { it.path == top.path }) {
                val p = File(top.path).parent
                if (p != null) {
                    if ((stack[stack.size - 2] as? Screen.Folder)?.path == p) stack.removeAt(stack.lastIndex)
                    else { stack[stack.lastIndex] = Screen.Folder(p); load(p) }
                    return
                }
            }
            if (locked && stack.size <= 2) return
            if (stack.size > 1) { stack.removeAt(stack.lastIndex); query = null; type = "All" }
        }
    }
    fun locate(dir: String) {
        tab(true)
        while (stack.size > 2) stack.removeAt(stack.lastIndex)
        open(Screen.Folder(dir))
    }
    fun toggle(p: String) { selected = if (p in selected) selected - p else selected + p }

    fun load(path: String) = viewModelScope.launch {
        val warning = when {
            restricted(path) -> "Android blocks apps from opening this folder, even with All files access."
            !File(path).exists() -> "This folder no longer exists."
            withContext(Dispatchers.IO) { names(path) } == null -> "You don't have permission to read this folder."
            else -> null
        }
        if (warning != null) { warnings[path] = warning; folders[path] = emptyList(); return@launch }
        warnings.remove(path)
        folders[path] = withContext(Dispatchers.IO) {
            names(path).orEmpty().mapNotNull { n ->
                runCatching {
                    val f = File(path, n)
                    val a = Files.readAttributes(f.toPath(), BasicFileAttributes::class.java)
                    Item(f.path, a.isDirectory, a.size(), a.lastModifiedTime().toMillis())
                }.getOrElse { Item(File(path, n).path, true, 0, 0) }
            }.sortedWith(compareBy<Item> { !it.dir }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        }
    }

    private fun names(path: String): List<String>? {
        File(path).list()?.let { return it.toList() }
        val known = when (path) {
            "/" -> listOf("sdcard", "storage", "system", "system_ext", "vendor", "product", "data", "apex", "etc", "mnt", "root", "usr")
            "/storage" -> listOf("emulated") + vols.drop(1).map { File(it.path).name }
            "/storage/emulated" -> listOf("0")
            else -> return null
        }
        return known.filter { File(path, it).exists() }.ifEmpty { null }
    }

    fun tab(explorer: Boolean) {
        if (!explorer && locked) return
        val inside = stack.getOrNull(1) == Screen.Explorer
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        selected = emptySet(); query = null; type = "All"; highlight = null
        if (explorer) { stack.add(Screen.Explorer); if (!inside) open(Screen.Folder(root)) }
    }
    var highlight by mutableStateOf<String?>(null)
    fun reveal(path: String) { locate(File(path).parent ?: root); highlight = path }

    private var pending: Job? = null
    private val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            pending?.cancel(); pending = viewModelScope.launch { delay(600); if (granted) refresh() }
        }
    }
    init { app.contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, observer) }
    override fun onCleared() { getApplication<Application>().contentResolver.unregisterContentObserver(observer) }

    fun refresh() {
        (stack.last() as? Screen.Folder)?.let { load(it.path) }
        indexJob?.cancel()
        indexJob = viewModelScope.launch {
            val sm = getApplication<Application>().getSystemService(StorageStatsManager::class.java)
            vols = listOf(withContext(Dispatchers.IO) {
                Vol("Internal storage", root, sm.getTotalBytes(StorageManager.UUID_DEFAULT), sm.getFreeBytes(StorageManager.UUID_DEFAULT))
            }) + vols.drop(1)
            val all = withContext(Dispatchers.IO) { query() }
            val grouped = withContext(Dispatchers.Default) {
                all.groupBy { it.cat } to all.take(100).groupBy { "${day(it.time)} · ${it.cat}" }
            }
            index = all; byCat = grouped.first; recent = grouped.second
            val (volumes, sums) = withContext(Dispatchers.IO) {
                val c = getApplication<Application>()
                val st = c.getSystemService(StorageStatsManager::class.java)
                val list = mutableListOf(Vol("Internal storage", root, st.getTotalBytes(StorageManager.UUID_DEFAULT), st.getFreeBytes(StorageManager.UUID_DEFAULT)))
                c.getSystemService(StorageManager::class.java).storageVolumes
                    .filter { !it.isPrimary && it.state.startsWith(Environment.MEDIA_MOUNTED) }
                    .forEach { sv -> sv.directory?.let { d -> runCatching {
                        val fs = android.os.StatFs(d.path)
                        list.add(Vol(sv.getDescription(c), d.path, fs.totalBytes, fs.availableBytes))
                    } } }
                c.getExternalFilesDirs(null).filterNotNull().forEach { f ->
                    runCatching {
                        val path = f.path.substringBefore("/Android/")
                        if (Environment.isExternalStorageRemovable(f) && list.none { it.path == path }) {
                            val fs = android.os.StatFs(path)
                            list.add(Vol("SD card", path, fs.totalBytes, fs.availableBytes))
                        }
                    }
                }
                MediaStore.getExternalVolumeNames(c).filter { it != MediaStore.VOLUME_EXTERNAL_PRIMARY }.forEach { n ->
                    runCatching {
                        val path = "/storage/" + n.uppercase()
                        if (list.none { it.path.equals(path, true) }) {
                            val fs = android.os.StatFs(path)
                            list.add(Vol("SD card", path, fs.totalBytes, fs.availableBytes))
                        }
                    }
                }
                list to list.associate { vol ->
                    vol.path to all.filter { it.path.startsWith(vol.path + "/") }.groupBy { it.cat }.mapValues { e -> e.value.sumOf { it.size } }
                }
            }
            vols = volumes; usage = sums; tick++
        }
    }

    private fun query(): List<Item> {
        val out = ArrayList<Item>()
        val cols = arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED)
        getApplication<Application>().contentResolver.query(
            MediaStore.Files.getContentUri("external"), cols,
            "${MediaStore.MediaColumns.MIME_TYPE} IS NOT NULL", null,
            "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
        )?.use { c ->
            while (c.moveToNext()) {
                val p = c.getString(0) ?: continue
                if ((!showHidden && "/." in p) || !File(p).exists()) continue
                out.add(Item(p, false, c.getLong(1), c.getLong(2) * 1000))
            }
        }
        return out
    }

    fun restricted(p: String) = Regex("/storage/(emulated/\\d+|[^/]+)/Android/(data|obb)(/.*)?", RegexOption.IGNORE_CASE).matches(p)

    private fun guard(paths: Collection<String>) = paths.forEach {
        require(it.startsWith("/storage/")) { "System folders are read-only" }
        require(!Regex("/storage/[^/]+|/storage/emulated/\\d+").matches(it)) { "A whole storage volume can't be changed" }
        require(!restricted(it) && !it.endsWith("/Android", true)) { "Protected by Android: ${File(it).name}" }
    }

    private fun files(p: String) = File(p).walkTopDown().map { it.path }.toList()

    private fun run(label: String, block: (MutableList<String>) -> Unit): Boolean {
        val touched = ArrayList<String>()
        var gone = emptySet<String>()
        return Ops.run(getApplication(), label, {
            try { block(touched) } finally {
                gone = touched.filterTo(HashSet()) { !File(it).exists() }
                if (touched.isNotEmpty()) android.media.MediaScannerConnection.scanFile(getApplication(), touched.toTypedArray(), null, null)
            }
        }) {
            selected = emptySet()
            index = index.filter { it.path !in gone }
            byCat = byCat.mapValues { e -> e.value.filter { it.path !in gone } }
            recent = recent.mapValues { e -> e.value.filter { it.path !in gone } }.filterValues { it.isNotEmpty() }
            folders.keys.toList().forEach { load(it) }
            refresh()
        }
    }

    private fun free(dir: File, name: String): File {
        var f = File(dir, name); var i = 1
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        while (f.exists()) f = File(dir, name.substring(0, dot) + " (${i++})" + name.substring(dot))
        return f
    }

    fun paste(to: String) {
        val sources = clip; val move = cut
        val started = run(if (move) "Moving" else "Copying") { t ->
            guard(sources); guard(listOf(to))
            for (p in sources) {
                val src = File(p)
                require(src.exists()) { "${src.name} no longer exists" }
                require(to != p && !to.startsWith("$p/")) { "Can't put a folder inside itself" }
                if (move && src.parent == to) continue
                val dst = free(File(to), src.name)
                if (move) t.addAll(files(p))
                if (move && src.renameTo(dst)) { t.addAll(files(dst.path)); continue }
                try { Ops.copy(src, dst) } catch (e: Exception) { dst.deleteRecursively(); throw e }
                t.addAll(files(dst.path))
                if (move) check(src.deleteRecursively()) { "Copied, but couldn't remove ${src.name}" }
            }
        }
        if (started) clip = emptyList()
    }

    fun delete() {
        val s = selected
        run("Deleting") { t ->
            guard(s)
            for (p in s) { if (Ops.cancelled) break; t.addAll(files(p)); check(File(p).deleteRecursively()) { "Couldn't delete ${File(p).name}" } }
        }
    }

    fun rename(path: String, name: String) = run("Renaming") { t ->
        guard(listOf(path))
        require(name.isNotBlank() && '/' !in name && name != "." && name != "..") { "Invalid name" }
        val to = File(File(path).parent, name)
        require(!to.exists()) { "Name already exists" }
        t.addAll(files(path)); check(File(path).renameTo(to)) { "Rename failed" }; t.addAll(files(to.path))
    }

    fun compress() {
        val src = selected.map(::File)
        run("Compressing") { t ->
            guard(src.map { it.path })
            val dir = src.first().parentFile!!
            val out = free(dir, (if (src.size == 1) src[0].nameWithoutExtension else "Archive") + ".zip")
            try { Ops.zip(src, out) } catch (e: Exception) { out.delete(); throw e }
            t.add(out.path)
        }
    }

    fun extract() {
        val src = File(selected.first())
        run("Extracting") { t ->
            val out = free(src.parentFile!!, src.nameWithoutExtension)
            try { Ops.unzip(src, out) } catch (e: Exception) { out.deleteRecursively(); throw e }
            t.addAll(files(out.path))
        }
    }
}
