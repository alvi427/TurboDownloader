package com.alvi.turbodl

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.*
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

private val Red = Color(0xFFE53935)
private val Card1 = Color(0xFF1C1C1C)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        val shared = if (intent?.action == Intent.ACTION_SEND) intent.getStringExtra(Intent.EXTRA_TEXT) else null
        setContent { AppUi(shared) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppUi(shared: String?) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Red, onPrimary = Color.White, secondary = Red,
            background = Color.Black, onBackground = Color.White,
            surface = Color(0xFF121212), onSurface = Color.White,
            surfaceVariant = Color(0xFF2A2A2A), onSurfaceVariant = Color(0xFFBBBBBB)
        )
    ) {
        var tab by remember { mutableStateOf(0) }
        var menu by remember { mutableStateOf(false) }
        var dlg by remember { mutableStateOf(0) }
        val all by DM.items.collectAsState()
        val titles = listOf("Link", "Running", "Done", "Browser")
        val pend by DM.pending.collectAsState()
        val ctx = LocalContext.current
        val br = remember { BrowserState(ctx) }
        DisposableEffect(Unit) { onDispose { br.wv.destroy() } }
        BackHandler(enabled = tab == 3) { if (br.wv.canGoBack()) br.wv.goBack() else tab = 0 }

        Scaffold(
            containerColor = Color.Black,
            topBar = {
                TopAppBar(
                    title = { Text("Turbo Downloader") },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color(0xFFB71C1C),
                        titleContentColor = Color.White,
                        actionIconContentColor = Color.White
                    ),
                    actions = {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "Menu") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Settings") }, onClick = { menu = false; dlg = 1 })
                            DropdownMenuItem(text = { Text("Developer Info") }, onClick = { menu = false; dlg = 2 })
                        }
                    }
                )
            }
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize().background(Color.Black)) {
                TabRow(selectedTabIndex = tab, containerColor = Color(0xFF121212), contentColor = Red) {
                    titles.forEachIndexed { i, t ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, maxLines = 1) })
                    }
                }
                when (tab) {
                    0 -> PasteTab(shared) { tab = 1 }
                    1 -> RunningTab(all.filter { it.state != "DONE" })
                    2 -> DoneTab(all.filter { it.state == "DONE" })
                    else -> BrowserTab(br)
                }
            }
        }

        PendingDialog(pend)

        if (dlg == 1) {
            var n by remember { mutableStateOf(DM.conns.toFloat()) }
            AlertDialog(
                onDismissRequest = { dlg = 0 },
                confirmButton = { TextButton(onClick = { dlg = 0 }) { Text("OK") } },
                title = { Text("Settings") },
                text = {
                    Column {
                        Text("Connections per download: ${n.toInt()}")
                        Slider(value = n, onValueChange = { n = it; DM.conns = it.toInt() }, valueRange = 1f..16f, steps = 14)
                        Text("Applies to new downloads. Higher is not always faster.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        var ask by remember { mutableStateOf(DM.ask) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Ask folder before download", Modifier.weight(1f))
                            Switch(checked = ask, onCheckedChange = { ask = it; DM.ask = it })
                        }
                    }
                }
            )
        }
        if (dlg == 2) {
            AlertDialog(
                onDismissRequest = { dlg = 0 },
                confirmButton = { TextButton(onClick = { dlg = 0 }) { Text("OK") } },
                title = { Text("Developer Info") },
                text = { Text("Developer: Alvi\nGitHub: alvi427\nVersion: 1.0") }
            )
        }
    }
}

@Composable
fun PasteTab(shared: String?, onStarted: () -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf(shared ?: "") }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Paste download link(s), one per line") },
            minLines = 4
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                text = cm.primaryClip?.getItemAt(0)?.text?.toString() ?: text
            }) { Text("Paste") }
            Button(onClick = {
                val links = text.lines().map { it.trim() }.filter { it.startsWith("http") }
                if (links.isEmpty()) Toast.makeText(ctx, "No valid link", Toast.LENGTH_SHORT).show()
                else { DM.request(links.map { Req(it) }); text = ""; onStarted() }
            }) { Text("Download") }
        }
    }
}

@Composable
fun RunningTab(list: List<Item>) {
    if (list.isEmpty()) { Empty("No active downloads"); return }
    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list, key = { it.id }) { d ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Card1)) {
                Column(Modifier.padding(12.dp)) {
                    Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    when {
                        d.total > 0 -> LinearProgressIndicator(progress = { d.done.toFloat() / d.total }, modifier = Modifier.fillMaxWidth())
                        d.state == "RUNNING" -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        else -> LinearProgressIndicator(progress = { 0f }, modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(6.dp))
                    val pct = if (d.total > 0) " • ${(d.done * 100 / d.total)}%" else ""
                    Text("${fmt(d.done)} / ${fmt(d.total)}$pct • ${fmt(d.speed)}/s • ${d.conns}x",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (d.state == "ERROR") Text("Error: ${d.err}", color = Red)
                    if (d.state == "PAUSED") Text("Paused", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row {
                        if (d.state == "RUNNING") TextButton(onClick = { DM.pause(d.id) }) { Text("Pause") }
                        else TextButton(onClick = { DM.start(d.id) }) { Text("Resume") }
                        TextButton(onClick = { DM.remove(d.id) }) { Text("Cancel") }
                    }
                }
            }
        }
    }
}

@Composable
fun DoneTab(list: List<Item>) {
    val ctx = LocalContext.current
    if (list.isEmpty()) { Empty("No completed downloads"); return }
    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list, key = { it.id }) { d ->
            Card(Modifier.fillMaxWidth().clickable { openFile(ctx, d) }, colors = CardDefaults.cardColors(containerColor = Card1)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(fmt(d.total), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { DM.remove(d.id, true) }) { Text("Delete") }
                }
            }
        }
    }
}

@Composable
fun Empty(msg: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(msg, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

fun openFile(c: Context, d: Item) {
    try {
        val u = Uri.parse(d.uri)
        val mime = c.contentResolver.getType(u) ?: "*/*"
        c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Toast.makeText(c, "Can't open file", Toast.LENGTH_SHORT).show()
    }
}


class BrowserState(ctx: Context) {
    var addr by mutableStateOf("")
    var loadPct by mutableStateOf(0)
    val wv: WebView = WebView(ctx).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.userAgentString = settings.userAgentString.replace("; wv", "").replace("Version/4.0 ", "")
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webViewClient = object : WebViewClient() {
            override fun doUpdateVisitedHistory(v: WebView, u: String, isReload: Boolean) { addr = u }
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url.toString()
                val n = DM.normalize(u)
                if (n != u) { DM.request(listOf(Req(n))); return true }
                return false
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v: WebView, p: Int) { loadPct = p }
        }
        setDownloadListener { u, agent, cd, mime, _ ->
            if (u.startsWith("http")) {
                DM.request(listOf(Req(u, CookieManager.getInstance().getCookie(u) ?: "", agent ?: "",
                    this.url ?: "", URLUtil.guessFileName(u, cd, mime))))
            } else {
                Toast.makeText(ctx, "This link type isn't supported", Toast.LENGTH_SHORT).show()
            }
        }
        loadUrl("https://www.google.com")
    }

    fun go(input: String) {
        val s = input.trim()
        if (s.isEmpty()) return
        val u = when {
            s.startsWith("http://") || s.startsWith("https://") -> s
            !s.contains(' ') && s.contains('.') -> "https://$s"
            else -> "https://www.google.com/search?q=" + Uri.encode(s)
        }
        val n = DM.normalize(u)
        if (n != u) { DM.request(listOf(Req(n))); return }
        wv.loadUrl(u)
    }
}

@Composable
fun BrowserTab(br: BrowserState) {
    var text by remember(br.addr) { mutableStateOf(br.addr) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                modifier = Modifier.weight(1f), singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, keyboardType = KeyboardType.Uri),
                keyboardActions = KeyboardActions(onGo = { br.go(text) })
            )
            TextButton(onClick = { br.go(text) }) { Text("Go") }
        }
        Row {
            TextButton(onClick = { if (br.wv.canGoBack()) br.wv.goBack() }) { Text("Back") }
            TextButton(onClick = { if (br.wv.canGoForward()) br.wv.goForward() }) { Text("Forward") }
            TextButton(onClick = { br.wv.reload() }) { Text("Reload") }
            TextButton(onClick = { br.go("https://www.google.com") }) { Text("Home") }
        }
        if (br.loadPct in 1..99) LinearProgressIndicator(progress = { br.loadPct / 100f }, modifier = Modifier.fillMaxWidth())
        AndroidView(
            factory = { (br.wv.parent as? ViewGroup)?.removeView(br.wv); br.wv },
            modifier = Modifier.fillMaxWidth().weight(1f)
        )
    }
}


fun dirLabel(d: String): String {
    if (d.isEmpty()) return "Downloads (default)"
    val seg = Uri.parse(d).lastPathSegment ?: return d
    val vol = seg.substringBefore(':')
    val path = seg.substringAfter(':', "")
    return (if (vol == "primary") "Internal storage" else "SD card / USB") + "/" + path
}

@Composable
fun PendingDialog(list: List<Req>) {
    if (list.isEmpty()) return
    val ctx = LocalContext.current
    var dir by remember(list) { mutableStateOf(DM.saveDir) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            DM.saveDir = uri.toString()
            dir = uri.toString()
        }
    }
    AlertDialog(
        onDismissRequest = { DM.cancelPending() },
        title = { Text("Download") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val first = list[0]
                Text(
                    if (list.size == 1) (first.hint ?: Uri.decode(Uri.parse(first.url).lastPathSegment ?: first.url))
                    else "${list.size} files",
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Text("Save to:", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(dirLabel(dir))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picker.launch(null) }) { Text("Choose folder") }
                    if (dir.isNotEmpty()) TextButton(onClick = { DM.saveDir = ""; dir = "" }) { Text("Default") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { DM.confirm() }) { Text("Download") } },
        dismissButton = { TextButton(onClick = { DM.cancelPending() }) { Text("Cancel") } }
    )
}
