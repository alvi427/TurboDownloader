package com.alvi.turbodl

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLongArray

data class Item(
    val id: String,
    val url: String,
    val name: String,
    val total: Long = -1,
    val conns: Int = 1,
    val ranged: Boolean = false,
    val seg: List<Long> = emptyList(),
    val state: String = "QUEUED", // QUEUED RUNNING PAUSED ERROR DONE
    val speed: Long = 0,
    val uri: String = "",
    val err: String = "",
    val cookie: String = "",
    val ua: String = "",
    val ref: String = "",
    val dir: String = ""
) {
    val done: Long get() = seg.sum()
}

fun fmt(b: Long): String {
    if (b < 0) return "?"
    val u = arrayOf("B", "KB", "MB", "GB")
    var v = b.toDouble()
    var i = 0
    while (v >= 1024 && i < 3) { v /= 1024; i++ }
    return String.format(java.util.Locale.US, "%.1f %s", v, u[i])
}

data class Req(val url: String, val cookie: String = "", val ua: String = "", val ref: String = "", val hint: String? = null)

object DM {
    val pending = MutableStateFlow<List<Req>>(emptyList())
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    val items = MutableStateFlow<List<Item>>(emptyList())
    private val jobs = HashMap<String, Job>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .dispatcher(Dispatcher().apply { maxRequests = 64; maxRequestsPerHost = 32 })
        .build()

    var saveDir: String
        get() = prefs.getString("dir", "") ?: ""
        set(v) { prefs.edit().putString("dir", v).apply() }

    var ask: Boolean
        get() = prefs.getBoolean("ask", true)
        set(v) { prefs.edit().putBoolean("ask", v).apply() }

    fun normalize(u: String): String {
        val m = Regex("^https?://(?:www\\.)?pixeldrain\\.(?:com|net|dev)/u/([A-Za-z0-9]+)").find(u) ?: return u
        return "https://pixeldrain.com/api/file/${m.groupValues[1]}?download"
    }

    fun request(list: List<Req>) {
        val l = list.map { it.copy(url = normalize(it.url)) }
        if (ask) pending.value = l else l.forEach { add(it.url, it.cookie, it.ua, it.ref, it.hint) }
    }

    fun confirm() {
        val l = pending.value
        pending.value = emptyList()
        l.forEach { add(it.url, it.cookie, it.ua, it.ref, it.hint) }
    }

    fun cancelPending() { pending.value = emptyList() }

    var conns: Int
        get() = prefs.getInt("conns", 8)
        set(v) { prefs.edit().putInt("conns", v).apply() }

    fun init(c: Context) {
        app = c.applicationContext
        prefs = app.getSharedPreferences("dm", 0)
        val s = prefs.getString("items", null) ?: return
        runCatching {
            val a = JSONArray(s)
            items.value = List(a.length()) { fromJson(a.getJSONObject(it)) }
                .map { if (it.state == "RUNNING" || it.state == "QUEUED") it.copy(state = "PAUSED") else it }
        }
    }

    private fun Item.json() = JSONObject().put("id", id).put("url", url).put("name", name)
        .put("total", total).put("conns", conns).put("ranged", ranged)
        .put("seg", JSONArray(seg)).put("state", state).put("uri", uri)
        .put("cookie", cookie).put("ua", ua).put("ref", ref).put("dir", dir)

    private fun fromJson(o: JSONObject): Item {
        val a = o.getJSONArray("seg")
        return Item(o.getString("id"), o.getString("url"), o.getString("name"), o.getLong("total"),
            o.getInt("conns"), o.getBoolean("ranged"), List(a.length()) { a.getLong(it) },
            o.getString("state"), 0, o.getString("uri"),
            cookie = o.optString("cookie"), ua = o.optString("ua"), ref = o.optString("ref"), dir = o.optString("dir"))
    }

    private fun save() {
        prefs.edit().putString("items", JSONArray(items.value.map { it.json() }).toString()).apply()
    }

    private fun upd(id: String, f: (Item) -> Item) {
        items.update { l -> l.map { x -> if (x.id == id) f(x) else x } }
    }

    private fun clean(s: String) = s.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "download" }

    private fun guessName(url: String): String =
        clean(Uri.decode(Uri.parse(url).lastPathSegment ?: "download"))

    private fun nameFrom(cd: String?): String? {
        if (cd == null) return null
        Regex("filename\\*=(?:UTF-8'')?([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.let {
            return clean(Uri.decode(it.groupValues[1].trim().trim('"')))
        }
        Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(cd)?.let {
            return clean(it.groupValues[1].trim())
        }
        return null
    }

    private fun Request.Builder.auth(d: Item): Request.Builder {
        if (d.cookie.isNotEmpty()) header("Cookie", d.cookie)
        if (d.ua.isNotEmpty()) header("User-Agent", d.ua)
        if (d.ref.isNotEmpty()) header("Referer", d.ref)
        return this
    }

    fun add(url: String, cookie: String = "", ua: String = "", ref: String = "", hint: String? = null) {
        val id = UUID.randomUUID().toString()
        val name = if (hint.isNullOrBlank()) guessName(url) else clean(hint)
        items.update { listOf(Item(id, url, name, cookie = cookie, ua = ua, ref = ref, dir = saveDir)) + it }
        start(id)
    }

    fun start(id: String) {
        if (jobs[id]?.isActive == true) return
        upd(id) { it.copy(state = "RUNNING", err = "") }
        ContextCompat.startForegroundService(app, Intent(app, DlService::class.java))
        jobs[id] = scope.launch {
            try {
                run(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                upd(id) { it.copy(state = "ERROR", err = e.message ?: "Error", speed = 0) }
            } finally {
                save()
            }
        }
    }

    fun pause(id: String) {
        jobs.remove(id)?.cancel()
        upd(id) { it.copy(state = "PAUSED", speed = 0) }
        save()
    }

    fun remove(id: String, deleteFile: Boolean = false) {
        jobs.remove(id)?.cancel()
        val item = items.value.firstOrNull { it.id == id }
        File(app.getExternalFilesDir(null), "$id.part").delete()
        if (deleteFile && item != null && item.uri.isNotEmpty()) {
            runCatching {
                val u = Uri.parse(item.uri)
                if (DocumentsContract.isDocumentUri(app, u)) DocumentsContract.deleteDocument(app.contentResolver, u)
                else app.contentResolver.delete(u, null, null)
            }
        }
        items.update { l -> l.filter { x -> x.id != id } }
        save()
    }

    private suspend fun run(id: String) {
        var d = items.value.first { it.id == id }
        val part = File(app.getExternalFilesDir(null), "$id.part")

        if (d.seg.isEmpty()) {
            val call = client.newCall(Request.Builder().url(d.url).header("Range", "bytes=0-0").auth(d).build())
            val h = currentCoroutineContext().job.invokeOnCompletion { call.cancel() }
            try {
                call.execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    val cr = r.header("Content-Range")
                    val total: Long
                    val ranged: Boolean
                    if (r.code == 206 && cr != null) {
                        total = cr.substringAfter('/').toLongOrNull() ?: -1
                        ranged = total > 0
                    } else {
                        total = r.header("Content-Length")?.toLongOrNull() ?: -1
                        ranged = false
                    }
                    val n = if (ranged && total >= 1_000_000) conns else 1
                    d = d.copy(total = total, ranged = ranged, conns = n,
                        name = nameFrom(r.header("Content-Disposition")) ?: d.name,
                        seg = List(n) { 0L })
                }
            } finally { h.dispose() }
            upd(id) { d }
            part.delete()
        }

        val n = d.conns
        val prog = AtomicLongArray(n)
        for (i in 0 until n) prog.set(i, d.seg.getOrElse(i) { 0L })
        if (!d.ranged || !part.exists()) {
            for (i in 0 until n) prog.set(i, 0)
            part.delete()
            RandomAccessFile(part, "rw").use { if (d.total > 0) it.setLength(d.total) }
        }

        val size = if (d.total > 0) (d.total + n - 1) / n else 0L
        fun sum(): Long { var s = 0L; for (i in 0 until n) s += prog.get(i); return s }
        fun publish(sp: Long) {
            val snap = List(n) { prog.get(it) }
            upd(id) { it.copy(seg = snap, speed = sp) }
        }

        try {
            coroutineScope {
                val ticker = launch {
                    var lastB = sum(); var lastT = System.nanoTime(); var c = 0
                    while (true) {
                        delay(500)
                        val b = sum(); val t = System.nanoTime()
                        publish((b - lastB) * 1_000_000_000L / (t - lastT))
                        lastB = b; lastT = t
                        if (++c % 4 == 0) save()
                    }
                }
                (0 until n).map { i ->
                    val st = i * size
                    val en = if (d.total > 0) minOf(d.total, (i + 1) * size) - 1 else -1L
                    async { worker(d, i, st, en, prog, part) }
                }.awaitAll()
                ticker.cancel()
            }
            val name = items.value.first { it.id == id }.name
            finish(id, name, part)
        } finally {
            withContext(NonCancellable) {
                if (items.value.any { it.id == id && it.state != "DONE" }) publish(0)
                save()
            }
        }
    }

    private suspend fun worker(d: Item, i: Int, st: Long, en: Long, prog: AtomicLongArray, part: File) {
        var attempts = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val pos = st + prog.get(i)
            if (en >= 0 && pos > en) return
            val rb = Request.Builder().url(d.url).auth(d)
            if (d.ranged) rb.header("Range", "bytes=$pos-$en")
            val call = client.newCall(rb.build())
            val h = currentCoroutineContext().job.invokeOnCompletion { call.cancel() }
            try {
                call.execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    if (d.ranged && r.code != 206) throw IOException("Server ignored range")
                    val src = r.body!!.byteStream()
                    RandomAccessFile(part, "rw").use { raf ->
                        raf.seek(pos)
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            val c = src.read(buf)
                            if (c < 0) break
                            raf.write(buf, 0, c)
                            prog.addAndGet(i, c.toLong())
                            attempts = 0
                            if (en >= 0 && st + prog.get(i) > en) break
                        }
                    }
                }
                if (en < 0 || st + prog.get(i) > en) return
                throw IOException("Connection closed early")
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (++attempts > 6) throw e
                delay(1000L * attempts)
            } finally {
                h.dispose()
            }
        }
    }

    private fun finish(id: String, name: String, part: File) {
        val dir = items.value.first { it.id == id }.dir
        val mime = MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
        var uri: Uri? = null
        if (dir.isNotEmpty()) {
            uri = runCatching {
                val tree = Uri.parse(dir)
                val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                DocumentsContract.createDocument(app.contentResolver, parent, mime, name)
            }.getOrNull()
        }
        if (uri == null) {
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
                ?: throw IOException("Cannot create file")
        }
        app.contentResolver.openOutputStream(uri)!!.use { o ->
            FileInputStream(part).use { it.copyTo(o, 1 shl 17) }
        }
        val len = part.length()
        part.delete()
        upd(id) { it.copy(state = "DONE", total = len, seg = listOf(len), uri = uri.toString(), speed = 0) }
    }
}
