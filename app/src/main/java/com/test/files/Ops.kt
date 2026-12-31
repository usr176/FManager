package com.test.files

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.widget.Toast
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.io.*
import java.util.zip.*

object Ops {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var status by mutableStateOf<String?>(null); private set
    var bytes by mutableStateOf(0L)
    @Volatile var cancelled = false
    var background by mutableStateOf(false)

    fun run(c: Context, label: String, block: () -> Unit, done: () -> Unit): Boolean {
        if (status != null) return false
        status = label; bytes = 0; cancelled = false; background = false
        val app = c.applicationContext
        app.startForegroundService(Intent(app, TransferService::class.java))
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching(block) }
            status = null
            r.onFailure { Toast.makeText(app, it.message ?: "Failed", Toast.LENGTH_LONG).show() }
            done()
        }
        return true
    }

    private fun check() { if (cancelled) throw IOException("Cancelled") }

    private fun pump(i: InputStream, o: OutputStream) {
        val buf = ByteArray(1 shl 20)
        while (true) { check(); val n = i.read(buf); if (n < 0) return; o.write(buf, 0, n); bytes += n }
    }

    fun copy(src: File, dst: File) {
        check()
        if (src.isDirectory) {
            val names = src.list() ?: throw IOException("No permission: ${src.name}")
            if (!dst.mkdirs()) throw IOException("Can't create ${dst.name}")
            names.forEach { copy(File(src, it), File(dst, it)) }
        } else src.inputStream().use { i -> dst.outputStream().use { pump(i, it) } }
    }

    fun zip(sources: List<File>, out: File) = ZipOutputStream(out.outputStream().buffered()).use { z ->
        fun add(f: File, name: String) {
            check()
            if (f.isDirectory) {
                val names = f.list() ?: throw IOException("No permission: ${f.name}")
                if (names.isEmpty()) { z.putNextEntry(ZipEntry("$name/")); z.closeEntry() }
                names.forEach { add(File(f, it), "$name/$it") }
            } else { z.putNextEntry(ZipEntry(name)); f.inputStream().use { pump(it, z) }; z.closeEntry() }
        }
        sources.forEach { add(it, it.name) }
    }

    fun unzip(src: File, dir: File) = ZipFile(src).use { z ->
        if (!dir.mkdirs()) throw IOException("Can't create ${dir.name}")
        val root = dir.canonicalPath + "/"
        for (e in z.entries()) {
            check()
            val f = File(dir, e.name)
            if (!f.canonicalPath.startsWith(root)) throw IOException("Unsafe path in archive")
            if (e.isDirectory) f.mkdirs() else {
                f.parentFile?.mkdirs()
                z.getInputStream(e).use { i -> f.outputStream().use { pump(i, it) } }
            }
        }
    }
}

class TransferService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main)
    private var job: Job? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("ops", "File operations", NotificationManager.IMPORTANCE_LOW))
        fun note() = Notification.Builder(this, "ops").setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(Ops.status ?: "Finishing").setContentText("${Ops.bytes / 1048576} MB processed")
            .setOnlyAlertOnce(true).apply { if (android.os.Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }.build()
        startForeground(1, note())
        job?.cancel()
        job = scope.launch {
            while (Ops.status != null) { nm.notify(1, note()); delay(700) }
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() { scope.cancel() }
}
