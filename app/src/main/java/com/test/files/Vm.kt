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

data class Item(val path: String, val dir: Boolean, val size: Long, val time: Long) {
    val name get() = path.substringAfterLast('/')
    val ext get() = name.substringAfterLast('.', "").lowercase()
    val cat get() = when (ext) {
        "jpg", "jpeg", "png", "webp", "gif", "heic" -> "Images"
        "mp4", "mkv", "webm", "3gp", "mov" -> "Videos"
        "mp3", "m4a", "wav", "ogg", "flac", "opus" -> "Audio"
        "pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "txt", "csv" -> "Docs"
        "apk" -> "APKs"
        "zip", "rar", "7z", "tar", "gz" -> "Archives"
        else -> "Other"
    }
}
sealed interface Screen {
    data object Home : Screen
    data class Folder(val path: String) : Screen
    data class Category(val name: String) : Screen
}

fun day(t: Long): String = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(t))

class Vm(app: Application) : AndroidViewModel(app) {
    val root: String = Environment.getExternalStorageDirectory().path
    var granted by mutableStateOf(false)
    val stack = mutableStateListOf<Screen>(Screen.Home)
    var index by mutableStateOf(emptyList<Item>())
    var byCat by mutableStateOf(emptyMap<String, List<Item>>())
    var recent by mutableStateOf(emptyMap<String, List<Item>>())
    var space by mutableStateOf(0L to 0L)
    val folders = mutableStateMapOf<String, List<Item>>()
    val scroll = HashMap<String, LazyListState>()
    var selected by mutableStateOf(emptySet<String>())
    var clip by mutableStateOf(emptyList<String>())
    var cut by mutableStateOf(false)
    val warnings = mutableStateMapOf<String, String>()
    private var indexJob: Job? = null

    fun open(s: Screen) { selected = emptySet(); stack.add(s); if (s is Screen.Folder) load(s.path) }
    fun back() { if (selected.isNotEmpty()) selected = emptySet() else if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun toggle(p: String) { selected = if (p in selected) selected - p else selected + p }

    fun load(path: String) = viewModelScope.launch {
        val warning = when {
            restricted(path) -> "Android blocks apps from opening this folder, even with All files access."
            !File(path).exists() -> "This folder no longer exists."
            withContext(Dispatchers.IO) { File(path).list() } == null -> "You don't have permission to read this folder."
            else -> null
        }
        if (warning != null) { warnings[path] = warning; folders[path] = emptyList(); return@launch }
        warnings.remove(path)
        folders[path] = withContext(Dispatchers.IO) {
            File(path).list().orEmpty().mapNotNull { n ->
                runCatching {
                    val f = File(path, n)
                    val a = Files.readAttributes(f.toPath(), BasicFileAttributes::class.java)
                    Item(f.path, a.isDirectory, a.size(), a.lastModifiedTime().toMillis())
                }.getOrNull()
            }.sortedWith(compareBy<Item> { !it.dir }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        }
    }

    fun refresh() {
        (stack.last() as? Screen.Folder)?.let { load(it.path) }
        indexJob?.cancel()
        indexJob = viewModelScope.launch {
            val all = withContext(Dispatchers.IO) { query() }
            val grouped = withContext(Dispatchers.Default) {
                all.groupBy { it.cat } to all.take(100).groupBy { "${day(it.time)} · ${it.cat}" }
            }
            index = all; byCat = grouped.first; recent = grouped.second
            val stats = getApplication<Application>().getSystemService(StorageStatsManager::class.java)
            space = withContext(Dispatchers.IO) {
                stats.getTotalBytes(StorageManager.UUID_DEFAULT) to stats.getFreeBytes(StorageManager.UUID_DEFAULT)
            }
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
                out.add(Item(p, false, c.getLong(1), c.getLong(2) * 1000))
            }
        }
        return out
    }

    fun restricted(p: String) = listOf("$root/Android/data", "$root/Android/obb")
        .any { p.equals(it, true) || p.startsWith("$it/", true) }

    private fun guard(paths: Collection<String>) = paths.forEach {
        require(!restricted(it) && !it.equals("$root/Android", true)) { "Protected by Android: ${File(it).name}" }
    }

    private fun run(label: String, block: () -> Unit) =
        Ops.run(getApplication(), label, block) { selected = emptySet(); refresh() }

    private fun free(dir: File, name: String): File {
        var f = File(dir, name); var i = 1
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        while (f.exists()) f = File(dir, name.substring(0, dot) + " (${i++})" + name.substring(dot))
        return f
    }

    fun paste(to: String) {
        val sources = clip; val move = cut
        val started = run(if (move) "Moving" else "Copying") {
            guard(sources); guard(listOf(to))
            for (p in sources) {
                val src = File(p)
                require(src.exists()) { "${src.name} no longer exists" }
                require(to != p && !to.startsWith("$p/")) { "Can't put a folder inside itself" }
                if (move && src.parent == to) continue
                val dst = free(File(to), src.name)
                if (move && src.renameTo(dst)) continue
                try { Ops.copy(src, dst) } catch (e: Exception) { dst.deleteRecursively(); throw e }
                if (move) check(src.deleteRecursively()) { "Copied, but couldn't remove ${src.name}" }
            }
        }
        if (started) clip = emptyList()
    }

    fun delete() {
        val s = selected
        run("Deleting") {
            guard(s)
            for (p in s) { if (Ops.cancelled) break; check(File(p).deleteRecursively()) { "Couldn't delete ${File(p).name}" } }
        }
    }

    fun rename(path: String, name: String) = run("Renaming") {
        guard(listOf(path))
        require(name.isNotBlank() && '/' !in name && name != "." && name != "..") { "Invalid name" }
        val to = File(File(path).parent, name)
        require(!to.exists()) { "Name already exists" }
        check(File(path).renameTo(to)) { "Rename failed" }
    }

    fun compress() {
        val src = selected.map(::File)
        run("Compressing") {
            guard(src.map { it.path })
            val dir = src.first().parentFile!!
            val out = free(dir, (if (src.size == 1) src[0].nameWithoutExtension else "Archive") + ".zip")
            try { Ops.zip(src, out) } catch (e: Exception) { out.delete(); throw e }
        }
    }

    fun extract() {
        val src = File(selected.first())
        run("Extracting") {
            val out = free(src.parentFile!!, src.nameWithoutExtension)
            try { Ops.unzip(src, out) } catch (e: Exception) { out.deleteRecursively(); throw e }
        }
    }
}
