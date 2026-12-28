package com.bayan.dictionary.ui

import android.net.Uri
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bayan.dictionary.R
import com.bayan.dictionary.app
import com.bayan.dictionary.core.BadDictionary
import com.bayan.dictionary.data.*
import com.bayan.dictionary.data.Job
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException

fun reasonText(r: Reason) = when (r) { Reason.NoRepo -> R.string.err_repo; Reason.NotFound -> R.string.err_notfound; Reason.Network -> R.string.err_network; Reason.Damaged -> R.string.err_damaged; Reason.NotStarDict -> R.string.err_stardict; Reason.Incomplete -> R.string.err_incomplete }
private fun hex(s: String) = try { Color(android.graphics.Color.parseColor(s)) } catch (_: Exception) { Color.Gray }

/** An import outlives the screen that started it. */
object Import { val progress = MutableStateFlow<Float?>(null); val message = MutableStateFlow<Pair<Boolean, Any>?>(null) }

@Composable fun Header(title: String, content: @Composable ColumnScope.() -> Unit = {}) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 30.dp, bottomEnd = 30.dp)).background(LocalPalette.current.brush).statusBarsPadding().padding(horizontal = 18.dp, vertical = 16.dp)) {
        Text(title, color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold); content()
    }
}

@Composable fun DictionariesScreen(initialTab: Int = 0) {
    val context = LocalContext.current; val app = context.app; val ar = app.settings.arabic(context); val scope = rememberCoroutineScope()
    val dicts by app.library.dicts.collectAsStateWithLifecycle(); val items by app.catalog.items.collectAsStateWithLifecycle(); val jobs by app.catalog.jobs.collectAsStateWithLifecycle()
    val prefs by app.settings.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable(initialTab)
    var details by remember { mutableStateOf<String?>(null) }; var askRepo by remember { mutableStateOf(false) }; var refreshing by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            linking = true
            try { app.catalog.linkDrive(uris) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { Toast.makeText(context, R.string.drive_error, Toast.LENGTH_LONG).show() }
            finally { linking = false }
        }
    }
    fun get(l: List<CatalogItem>) {
        for (item in l) {
            if (item.document == null && app.catalog.url("x") == null) askRepo = true
            else app.catalog.download(item)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Header(stringResource(R.string.dictionaries)) {
            Row(Modifier.padding(top = 12.dp).fillMaxWidth().clip(CircleShape).background(Color.Black.copy(alpha = .22f)).padding(4.dp)) {
                listOf(R.string.installed, R.string.available, R.string.import_title).forEachIndexed { i, t ->
                    Box(Modifier.weight(1f).clip(CircleShape).background(if (tab == i) Color.White else Color.Transparent).clickable { tab = i }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(t), color = if (tab == i) LocalPalette.current.primary else Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        when (tab) {
            0 -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                jobs.forEach { (id, j) -> if (j is Job.Running && dicts.none { it.id == id }) item(key = "job-$id") { items.find { it.id == id }?.let { CatalogRow(it, ar, j, false, {}, {}) } } }
                for (d in DIRECTIONS) { val l = dicts.filter { it.direction == d }; if (l.isEmpty()) continue
                    item(key = d) { GroupTitle(d) }
                    items(l, key = { it.id }) { x ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).clickable { details = x.id }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Badge(hex(x.color), x.name)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(x.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.entries, "%,d".format(java.util.Locale.ROOT, x.entries)), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                            }
                            Switch(x.enabled, { on -> app.library.update { l2 -> l2.map { if (it.id == x.id) it.copy(enabled = on) else it } } }, colors = SwitchDefaults.colors(checkedTrackColor = hex(x.color), checkedThumbColor = Color.White))
                        }
                    }
                }
            }
            1 -> {
                val todo = items.filter { i -> dicts.none { it.id == i.id } }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).clickable { askRepo = true }.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.CloudDownload, null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f).padding(12.dp)) { Text(stringResource(R.string.repo), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(prefs.repo.ifBlank { stringResource(R.string.repo_hint) }, fontWeight = FontWeight.Bold) }
                            IconButton({ if (app.catalog.url("x") == null) askRepo = true else { refreshing = true; scope.launch { val r = app.catalog.refresh(); refreshing = false; Toast.makeText(context, r?.let(::reasonText) ?: R.string.refreshed, Toast.LENGTH_LONG).show() } } }, enabled = !refreshing) {
                                if (refreshing) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh)) }
                        }
                    }
                    item {
                        val linked = items.filter { it.document != null }
                        val busy = linking || linked.any { jobs[it.id] is Job.Running }
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(14.dp)) {
                            Text("Google Drive", fontWeight = FontWeight.Bold)
                            Text(stringResource(R.string.drive_hint), style = MaterialTheme.typography.bodyMedium)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FilledTonalButton({ picker.launch(arrayOf("*/*")) }, enabled = !busy) {
                                    Text(stringResource(R.string.drive_link))
                                }
                                if (linking) CircularProgressIndicator(Modifier.padding(start = 8.dp).size(20.dp))
                                if (linked.isNotEmpty()) TextButton({
                                    scope.launch {
                                        linking = true
                                        try { app.catalog.unlinkDrive() } finally { linking = false }
                                    }
                                }, enabled = !busy) { Text(stringResource(R.string.drive_unlink)) }
                            }
                        }
                    }
                    if (todo.isNotEmpty()) item { Button({ get(todo) }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) { Text(stringResource(R.string.download_all, Formatter.formatShortFileSize(context, todo.sumOf { it.size })), fontWeight = FontWeight.Bold) } }
                    for (d in DIRECTIONS) { val l = items.filter { it.direction == d }; if (l.isEmpty()) continue
                        item(key = d) { GroupTitle(d) }
                        items(l, key = { it.id }) { x -> CatalogRow(x, ar, jobs[x.id], dicts.any { it.id == x.id }, { get(listOf(x)) }, { app.catalog.cancel(x.id) }) }
                    }
                }
            }
            else -> ImportPage()
        }
    }
    dicts.find { it.id == details }?.let { DetailsDialog(it) { details = null } }
    if (askRepo) RepoDialog { askRepo = false }
}

@Composable private fun rememberSaveable(i: Int) = androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(i) }

@Composable private fun GroupTitle(d: String) = Row(Modifier.padding(top = 8.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(dirColor(d))); Text(stringResource(dirName(d)), Modifier.padding(start = 8.dp), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
}
@Composable private fun Badge(c: Color, name: String) = Box(Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(c), contentAlignment = Alignment.Center) {
    Text(name.removePrefix("ال").firstOrNull { it.isLetter() }?.uppercase() ?: "?", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge) }

@Composable private fun CatalogRow(x: CatalogItem, ar: Boolean, job: Job?, installed: Boolean, get: () -> Unit, cancel: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Badge(hex(x.color), if (ar) x.nameAr else x.nameEn)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(if (ar) x.nameAr else x.nameEn, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.entries, "%,d".format(java.util.Locale.ROOT, x.entries)) + " · " + Formatter.formatShortFileSize(context, x.size), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            when {
                job is Job.Running -> if (!job.installing) IconButton(cancel) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) }
                installed -> Icon(Icons.Rounded.CheckCircle, stringResource(R.string.installed), tint = Color(0xFF16A34A))
                else -> FilledTonalButton(get, contentPadding = PaddingValues(horizontal = 14.dp)) { Text(stringResource(if (job is Job.Failed) R.string.retry else R.string.download), fontWeight = FontWeight.Bold) }
            }
        }
        Text((if (x.document != null) "Google Drive · " else "") + (if (ar) x.descAr else x.descEn), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
        if (job is Job.Running) {
            Text(if (job.installing) stringResource(R.string.installing) else "${(job.progress * 100).toInt()}%", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            LinearProgressIndicator({ job.progress }, Modifier.fillMaxWidth().padding(top = 4.dp), color = hex(x.color))
        }
        if (job is Job.Failed) Text(stringResource(if (x.document != null && job.reason == Reason.NotFound) R.string.drive_error else reasonText(job.reason)), Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable private fun ImportPage() {
    val context = LocalContext.current; val app = context.app
    val p by Import.progress.collectAsStateWithLifecycle(); val msg by Import.message.collectAsStateWithLifecycle()
    fun run(sources: () -> List<Library.Source>) {
        if (Import.progress.value != null) return
        Import.message.value = null; Import.progress.value = 0f
        app.scope.launch(Dispatchers.IO) {
            Import.message.value = try { true to app.library.install(sources()) { Import.progress.value = it }.joinToString("، ") { it.name } }
            catch (e: BadDictionary) { false to when (e.message) { "no-ifo" -> R.string.err_stardict; "no-idx", "no-dict" -> R.string.err_incomplete; else -> R.string.err_damaged } }
            catch (_: IOException) { false to R.string.err_damaged } catch (_: RuntimeException) { false to R.string.err_damaged }
            Import.progress.value = null
        }
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { l: List<Uri> -> if (l.isNotEmpty()) run { app.library.sourcesFrom(l) } }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u: Uri? -> if (u != null) run { app.library.sourcesFromTree(u) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.import_text), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.import_help), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button({ files.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth().height(54.dp), enabled = p == null, shape = RoundedCornerShape(18.dp)) { Icon(Icons.Rounded.UploadFile, null); Text(stringResource(R.string.import_files), Modifier.padding(start = 10.dp), fontWeight = FontWeight.Bold) }
        FilledTonalButton({ folder.launch(null) }, Modifier.fillMaxWidth().height(54.dp), enabled = p == null, shape = RoundedCornerShape(18.dp)) { Icon(Icons.Rounded.FolderOpen, null); Text(stringResource(R.string.import_folder), Modifier.padding(start = 10.dp), fontWeight = FontWeight.Bold) }
        p?.let { Text(stringResource(R.string.importing), color = MaterialTheme.colorScheme.primary); LinearProgressIndicator({ it }, Modifier.fillMaxWidth()) }
        msg?.let { (ok, m) -> Text(if (ok) stringResource(R.string.imported, m as String) else stringResource(m as Int), color = if (ok) (if (LocalDark.current) Color(0xFF86EFAC) else Color(0xFF15803D)) else MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun DetailsDialog(d: Dict, close: () -> Unit) {
    val app = LocalContext.current.app; val scope = rememberCoroutineScope(); var name by remember { mutableStateOf(d.name) }; var ask by remember { mutableStateOf(false) }
    fun edit(f: (Dict) -> Dict) = app.library.update { l -> l.map { if (it.id == d.id) f(it) else it } }
    fun move(by: Int) = app.library.update { l ->
        val group = l.filter { it.direction == d.direction }.toMutableList(); val i = group.indexOfFirst { it.id == d.id }; val j = i + by
        if (j !in group.indices) l else { group.add(j, group.removeAt(i)); val it2 = group.iterator(); l.map { if (it.direction == d.direction) it2.next() else it } }
    }
    fun done() { if (name.isNotBlank() && name != d.name) edit { it.copy(name = name.trim()) }; close() }
    if (ask) { AlertDialog({ ask = false }, title = { Text(stringResource(R.string.delete_q, d.name)) }, text = { Text(stringResource(R.string.delete_text)) },
        confirmButton = { TextButton({ close(); app.scope.launch(Dispatchers.IO) { app.library.delete(d.id) } }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton({ ask = false }) { Text(stringResource(R.string.cancel)) } }); return }
    AlertDialog({ done() }, title = { Text(d.name) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (d.description.isNotBlank()) Text(d.description)
            if (d.license.isNotBlank()) Text(stringResource(R.string.licence) + ": " + d.license, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton({ move(-1) }) { Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.move_up)) }; FilledTonalIconButton({ move(1) }) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.move_down)) }
                Spacer(Modifier.weight(1f)); TextButton({ ask = true }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            }
            Text(stringResource(R.string.colour), fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Library.COLORS.forEach { c -> Box(Modifier.size(40.dp).clip(CircleShape).background(hex(c)).clickable { edit { it.copy(color = c) } }, contentAlignment = Alignment.Center) { if (d.color.equals(c, true)) Icon(Icons.Rounded.Check, null, tint = Color.White) } }
            }
            Text(stringResource(R.string.direction), fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { DIRECTIONS.forEach { x -> FilterChip(d.direction == x, { edit { it.copy(direction = x) } }, { Text(stringResource(dirName(x))) }) } }
        }
    }, confirmButton = { TextButton({ done() }) { Text(stringResource(R.string.done)) } })
}

@Composable fun RepoDialog(close: () -> Unit) {
    val app = LocalContext.current.app; val p = app.settings.state.value
    var repo by remember { mutableStateOf(p.repo) }; var branch by remember { mutableStateOf(p.branch) }
    AlertDialog(close, title = { Text(stringResource(R.string.repo)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.repo_sub))
            OutlinedTextField(repo, { repo = it }, label = { Text(stringResource(R.string.repo_hint)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(branch, { branch = it }, label = { Text(stringResource(R.string.branch)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
    }, confirmButton = { TextButton({
        val r = repo.trim().substringAfter("github.com/").removeSuffix("/").removeSuffix(".git").split('/').take(2).joinToString("/")
        app.settings.set(p.copy(repo = r, branch = branch.trim())); close() }) { Text(stringResource(R.string.save)) } }, dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } })
}
