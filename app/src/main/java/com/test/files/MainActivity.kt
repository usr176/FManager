@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.test.files

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import java.io.File

class App : Application(), ImageLoaderFactory {
    override fun newImageLoader() = ImageLoader.Builder(this).components { add(VideoFrameDecoder.Factory()) }.build()
}

class MainActivity : ComponentActivity() {
    private val vm: Vm by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        setContent {
            Box(Modifier.fillMaxSize().background(Bg).systemBarsPadding()) {
                if (vm.granted) Main(vm) else Box(Modifier.align(Alignment.Center)) {
                    Btn("Allow all files access") {
                        startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
                    }
                }
            }
        }
    }
    override fun onResume() {
        super.onResume()
        vm.granted = Environment.isExternalStorageManager()
        if (vm.granted) vm.refresh()
    }
}

val Bg = Color(0xFF09090B); val Card = Color(0xFF0F0F12); val Line = Color(0xFF27272A)
val Fg = Color(0xFFFAFAFA); val Dim = Color(0xFFA1A1AA)
val SF = FontFamily(Font(R.font.sf))
val Shape = RoundedCornerShape(12.dp)
fun Modifier.card() = clip(Shape).background(Card).border(1.dp, Line, Shape)

private fun icon(d: String) = ImageVector.Builder("i", 24.dp, 24.dp, 24f, 24f).addPath(
    PathParser().parsePathString(d).toNodes(), stroke = SolidColor(Color.White),
    strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
).build()

val Icons = mapOf(
    "Images" to "M4 4h16v16H4zM4 16l5-5 11 9", "Videos" to "M3 6h13v12H3zM16 10l5-3v10l-5-3",
    "Audio" to "M9 18V5l11-2v13M4 18h5M15 16h5", "Docs" to "M6 2h8l5 5v15H6zM14 2v6h5M9 13h7M9 17h7",
    "Downloads" to "M12 3v12M7 10l5 5 5-5M4 21h16", "APKs" to "M5 16a7 7 0 0 1 14 0v3H5zM8 5l2 5M16 5l-2 5",
    "Archives" to "M3 4h18v5H3zM5 9v11h14V9M10 13h4", "All files" to "M3 5h6l2 3h10v11H3z",
    "back" to "M15 18l-6-6 6-6", "more" to "M12 5h.01M12 12h.01M12 19h.01", "x" to "M6 6l12 12M18 6L6 18",
    "search" to "M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16M21 21l-4-4", "paste" to "M9 4h6v4H9zM9 6H5v15h14V6h-4",
    "Open" to "M5 4l14 8-14 8z", "Copy" to "M9 9h11v11H9zM5 15H4V4h11v1", "Cut" to "M5 4l14 14M19 4L5 18",
    "Rename" to "M4 20h4L19 9l-4-4L4 16z", "Share" to "M12 15V3M8 7l4-4 4 4M5 12v9h14v-9",
    "Compress" to "M3 4h18v5H3zM5 9v11h14V9M10 13h4", "Extract" to "M12 15V3M7 8l5-5 5 5M4 14v7h16v-7",
    "Delete" to "M4 7h16M9 7V4h6v3M6 7l1 14h10l1-14", "Properties" to "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M12 11v6M12 7h.01"
).mapValues { icon(it.value) }

@Composable fun Ic(k: String, tint: Color = Fg) = Image(Icons.getValue(k), k, Modifier.size(20.dp), colorFilter = ColorFilter.tint(tint))
@Composable fun T(s: String, size: Int = 14, color: Color = Fg, bold: Boolean = false, m: Modifier = Modifier) =
    BasicText(s, m, TextStyle(color = color, fontFamily = SF, fontSize = size.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis)
@Composable fun IconBtn(k: String, click: () -> Unit) = Box(Modifier.size(44.dp).clip(Shape).clickable(onClick = click), Alignment.Center) { Ic(k) }
@Composable fun Btn(s: String, click: () -> Unit) = Box(Modifier.card().clickable(onClick = click).padding(16.dp, 12.dp)) { T(s) }

@Composable fun Badge(i: Item) {
    val color = when (i.ext) {
        "pdf" -> 0xFFDC2626; "doc", "docx" -> 0xFF2563EB; "ppt", "pptx" -> 0xFFEA580C
        "xls", "xlsx", "csv" -> 0xFF16A34A; "zip", "rar", "7z" -> 0xFFA16207; "apk" -> 0xFF15803D
        else -> 0xFF52525B
    }
    Box(Modifier.size(38.dp).clip(RoundedCornerShape(8.dp)).background(if (i.dir) Line else Color(color)), Alignment.Center) {
        if (i.dir) Ic("All files") else T(i.ext.take(4).uppercase().ifEmpty { "FILE" }, 9, bold = true)
        if (!i.dir && (i.cat == "Images" || i.cat == "Videos"))
            AsyncImage(File(i.path), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable fun FileRow(vm: Vm, i: Item) {
    val ctx = LocalContext.current
    val on = i.path in vm.selected
    Row(
        Modifier.fillMaxWidth().background(if (on) Line else Bg).combinedClickable(
            onLongClick = { vm.toggle(i.path) },
            onClick = {
                if (vm.selected.isNotEmpty()) vm.toggle(i.path)
                else if (i.dir) vm.open(Screen.Folder(i.path)) else view(ctx, i)
            }).padding(14.dp, 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Badge(i)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            T(i.name)
            T(if (i.dir) "Folder · ${day(i.time)}" else "${Formatter.formatShortFileSize(ctx, i.size)} · ${day(i.time)}", 11, Dim)
        }
        if (on) T("✓", 16, bold = true)
    }
}

private fun uri(c: android.content.Context, p: String) = FileProvider.getUriForFile(c, "com.test.files.fp", File(p))
private fun mime(i: Item) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(i.ext) ?: "*/*"
fun view(c: android.content.Context, i: Item) {
    runCatching {
        c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri(c, i.path), mime(i)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }.onFailure { android.widget.Toast.makeText(c, "No app can open this", android.widget.Toast.LENGTH_SHORT).show() }
}
fun share(c: android.content.Context, paths: Collection<String>) {
    val list = ArrayList(paths.filter { File(it).isFile }.map { uri(c, it) })
    if (list.isEmpty()) return
    val send = Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, list)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { c.startActivity(Intent.createChooser(send, "Share")) }
}
