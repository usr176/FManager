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
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.onFocusChanged
import androidx.core.view.WindowCompat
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
            dark = when (vm.theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
            SideEffect {
                window.statusBarColor = Bg.toArgb(); window.navigationBarColor = Bg.toArgb()
                WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
            }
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

var dark by mutableStateOf(true)
val Bg get() = Color(if (dark) 0xFF09090B else 0xFFFFFFFF)
val Card get() = Color(if (dark) 0xFF0F0F12 else 0xFFFAFAFA)
val Line get() = Color(if (dark) 0xFF27272A else 0xFFE4E4E7)
val Fg get() = Color(if (dark) 0xFFFAFAFA else 0xFF09090B)
val Dim get() = Color(if (dark) 0xFFA1A1AA else 0xFF71717A)
val Orange = Color(0xFFFF7A14)
val Accent get() = if (dark) Orange else Color(0xFFB45309)
val Teal get() = Color(if (dark) 0xFF2DD4BF else 0xFF0F766E)
@Composable fun Modifier.ring(): Modifier {
    var on by remember { mutableStateOf(false) }
    return onFocusChanged { on = it.isFocused }.border(2.dp, if (on) Fg else Color.Transparent, Shape)
}
private val FolderIcon = ImageVector.Builder("folder", 24.dp, 24.dp, 24f, 24f).addPath(
    PathParser().parsePathString("M2 6a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2z").toNodes(),
    fill = Brush.linearGradient(listOf(Color(0xFFFFAE1F), Color(0xFFFF6A00)), Offset.Zero, Offset(24f, 24f))
).build()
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
    "home" to "M3 11l9-8 9 8M5 10v10h14V10",
    "Apps" to "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z",
    "settings" to "M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6M10 3h4l.5 3 2.6 1.5 2.800-1.1 2 3.500-2.300 2v2.2l2.300 2-2 3.500-2.800-1.1-2.600 1.5-.5 3h-4l-.5-3-2.600-1.5-2.800 1.1-2-3.500 2.300-2v-2.2l-2.300-2 2-3.500 2.800 1.1L9.500 6z",
    "bug" to "M8 9h8v7a4 4 0 0 1-8 0zM9 9a3 3 0 0 1 6 0M4 8l4 3M20 8l-4 3M3 14h5M16 14h5M5 20l4-3M19 20l-4-3", "link" to "M14 4h6v6M20 4l-9 9M18 14v6H4V6h6", "down" to "M6 9l6 6 6-6",
    "drive" to "M3 13h18v7H3zM3 13l3-9h12l3 9M7 16.500h.01", "sd" to "M9 2h10v20H5V6zM10 5v4M13 5v4M16 5v4", "Open location" to "M3 5h6l2 3h10v11H3zM10 13h6M13 10l3 3-3 3",
    "filter" to "M4 5h16l-6 7v6l-4 2v-8z",
    "Delete" to "M4 7h16M9 7V4h6v3M6 7l1 14h10l1-14", "Properties" to "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M12 11v6M12 7h.01"
).mapValues { icon(it.value) }

@Composable fun Ic(k: String, tint: Color = Fg) = Image(Icons.getValue(k), k, Modifier.size(20.dp), colorFilter = ColorFilter.tint(tint))
@Composable fun T(s: String, size: Int = 14, color: Color = Fg, bold: Boolean = false, m: Modifier = Modifier) =
    BasicText(s, m, TextStyle(color = color, fontFamily = SF, fontSize = size.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis)
@Composable fun IconBtn(k: String, click: () -> Unit) = Box(Modifier.size(44.dp).ring().clip(Shape).clickable(onClick = click), Alignment.Center) { Ic(k) }
@Composable fun Btn(s: String, primary: Boolean = true, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val color = if (primary) { if (down) Color(0xFFC2540A) else Orange } else { if (down) Line else Card }
    Box(Modifier.ring().clip(Shape).background(color).border(1.dp, if (primary) color else Line, Shape)
        .clickable(src, null, onClick = onClick).padding(16.dp, 12.dp)) { T(s, color = if (primary) Color(0xFF09090B) else Fg, bold = primary) }
}

private val Page by lazy { icon("M3 2h13l5 5v15H3zM16 2v5h5") }

@Composable fun Badge(i: Item) {
    val color = Color(when (i.ext) {
        "pdf" -> 0xFFB91C1C; "doc", "docx" -> 0xFF2563EB; "ppt", "pptx" -> 0xFFFB923C
        "xls", "xlsx", "csv" -> 0xFF15803D; "zip", "rar", "7z" -> 0xFF92400E; "apk" -> 0xFF047857
        "mp3", "m4a", "wav", "ogg", "flac" -> 0xFF0E7490
        else -> 0xFF52525B
    })
    Box(Modifier.size(38.dp), Alignment.Center) {
        if (i.dir) Image(FolderIcon, "Folder", Modifier.fillMaxSize())
        else {
            Image(Page, null, Modifier.fillMaxSize(), colorFilter = ColorFilter.tint(color))
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).background(color, RoundedCornerShape(3.dp)).padding(horizontal = 3.dp)) {
                T(i.ext.take(4).uppercase().ifEmpty { "FILE" }, 8, if (i.ext == "ppt" || i.ext == "pptx") Color(0xFF09090B) else Color.White, true)
            }
            if (i.cat == "Images" || i.cat == "Videos") AsyncImage(File(i.path), null, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
            if (i.ext == "apk") apkInfo(i)?.icon?.let { Image(it, null, Modifier.fillMaxSize().background(Bg)) }
        }
    }
}

@Composable fun FileRow(vm: Vm, i: Item, date: Boolean = true, jump: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val on = i.path in vm.selected
    var back = if (on) Line else Bg
    if (vm.highlight == i.path) {
        val a by rememberInfiniteTransition(label = "flash").animateFloat(0.08f, 0.4f, infiniteRepeatable(tween(350), RepeatMode.Reverse), label = "a")
        back = Orange.copy(alpha = a)
    }
    val installed = !i.dir && i.ext == "apk" && apkInfo(i)?.installed == true
    Row(
        Modifier.fillMaxWidth().background(back).combinedClickable(
            onLongClick = if (jump == null) ({ vm.toggle(i.path) }) else null,
            onClick = {
                if (jump != null) jump()
                else if (vm.selected.isNotEmpty()) vm.toggle(i.path)
                else if (i.dir) vm.open(Screen.Folder(i.path)) else vm.openFile(ctx, i)
            }).padding(14.dp, 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Badge(i)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            T(i.name)
            T(if (i.dir) (if (i.time == 0L) "Folder" else "Folder · ${day(i.time)}") else Formatter.formatShortFileSize(ctx, i.size) + if (date) " · ${day(i.time)}" else "", 11, Dim)
            if (installed) T("Installed", 10, Accent, true, Modifier.padding(top = 3.dp).border(1.dp, Accent, RoundedCornerShape(50)).padding(8.dp, 1.dp))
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
