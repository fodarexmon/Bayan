package com.bayan.dictionary.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as Sys
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bayan.dictionary.*
import com.bayan.dictionary.R
import com.bayan.dictionary.data.Saved
import com.bayan.dictionary.popup.FloatingService
import com.bayan.dictionary.popup.Pin

class MainModel : ViewModel() { val search = SearchState(); var tab by mutableIntStateOf(0) }

class MainActivity : AppCompatActivity() {
    private val incoming = mutableStateOf<String?>(null)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge()
        if (savedInstanceState == null) incoming.value = word(intent)
        app.catalog.relabel(); app.catalog.installStarters()
        setContent { BayanTheme { val m: MainModel = viewModel()
            LaunchedEffect(incoming.value) { incoming.value?.takeIf { it.isNotBlank() }?.let { m.tab = 0; if (it.startsWith("root:")) m.search.root = it.drop(5) else { m.search.root = null; m.search.open(it) } }; incoming.value = null }
            MainScreen(m) } }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); incoming.value = word(i) }
    private fun word(i: Intent) = i.getStringExtra("root")?.let { "root:$it" } ?: i.getStringExtra("word")
}

@Composable fun MainScreen(m: MainModel) {
    val tabs = listOf(R.string.search to Icons.Rounded.Search, R.string.dictionaries to Icons.Rounded.AutoStories, R.string.favourites to Icons.Rounded.Star, R.string.history to Icons.Rounded.History, R.string.settings to Icons.Rounded.Settings)
    enableLightIcons()
    Scaffold(contentWindowInsets = WindowInsets(0), containerColor = MaterialTheme.colorScheme.background, bottomBar = {
        if (!WindowInsets.isImeVisible()) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
            tabs.forEachIndexed { i, (t, ic) -> NavigationBarItem(m.tab == i, { m.tab = i }, { Icon(ic, null) }, label = { Text(stringResource(t), maxLines = 1, fontWeight = if (m.tab == i) FontWeight.Bold else FontWeight.Medium) },
                colors = NavigationBarItemDefaults.colors(selectedIconColor = Color.White, indicatorColor = LocalPalette.current.primary)) }
        }
    }) { pad ->
        BackHandler(m.tab != 0) { m.tab = 0 }
        Box(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().fillMaxSize()) {
            val app = LocalContext.current.app
            val open: (String) -> Unit = { m.tab = 0; m.search.root = null; m.search.open(it) }
            when (m.tab) {
                0 -> if (m.search.root != null) RootScreen(m.search) else SearchScreen(m.search) { m.tab = 1 }
                1 -> DictionariesScreen()
                2 -> WordsScreen(R.string.favourites, "favourites", app.store.favourites.collectAsStateWithLifecycle().value, R.string.empty_fav, open)
                3 -> WordsScreen(R.string.history, "history", app.store.history.collectAsStateWithLifecycle().value, R.string.empty_history, open)
                else -> SettingsScreen()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class) @Composable private fun WindowInsets.Companion.isImeVisible() = isImeVisible

/** The header is always a deep colour, so the status bar icons stay white in both themes. */
@Composable private fun enableLightIcons() {
    val view = androidx.compose.ui.platform.LocalView.current; val dark = LocalDark.current
    if (!view.isInEditMode) SideEffect { (view.context as? android.app.Activity)?.window?.let { val c = androidx.core.view.WindowCompat.getInsetsController(it, view); c.isAppearanceLightStatusBars = false; c.isAppearanceLightNavigationBars = !dark } }
}

@Composable private fun WordsScreen(title: Int, table: String, words: List<Saved>, empty: Int, open: (String) -> Unit) {
    val app = LocalContext.current.app; var ask by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Header(stringResource(title))
        if (words.isEmpty()) Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.Center) { Text(stringResource(empty), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium) }
        else LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton({ ask = true }) { Text(stringResource(R.string.clear_all)) } } }
            items(words, key = { it.word + it.time }) { w ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).clickable { open(w.word) }.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Text(w.word, style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content), fontWeight = FontWeight.Bold)
                        Text(android.text.format.DateUtils.getRelativeTimeSpanString(w.time, System.currentTimeMillis(), 60_000).toString(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton({ app.store.remove(table, w.word) }) { Icon(Icons.Rounded.Close, stringResource(R.string.delete), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
    if (ask) AlertDialog({ ask = false }, title = { Text(stringResource(R.string.clear_q)) }, confirmButton = { TextButton({ app.store.clear(table); ask = false }) { Text(stringResource(R.string.clear_all), color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton({ ask = false }) { Text(stringResource(R.string.cancel)) } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable fun SettingsScreen() {
    val context = LocalContext.current; val app = context.app; val p by app.settings.state.collectAsStateWithLifecycle(); val floating by FloatingService.running.collectAsStateWithLifecycle()
    var repo by remember { mutableStateOf(false) }; var sources by remember { mutableStateOf(false) }; var waiting by rememberSaveable { mutableStateOf(false) }
    fun startFloat() { try { ContextCompat.startForegroundService(context, Intent(context, FloatingService::class.java)) } catch (_: Exception) { } }
    fun pin(on: Boolean) { app.settings.set(p.copy(pinned = on)); if (on) Pin.show(context) else Pin.hide(context) }
    val overlay = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (waiting && Sys.canDrawOverlays(context)) startFloat(); waiting = false }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> pin(ok) }
    Column(Modifier.fillMaxSize()) {
        Header(stringResource(R.string.settings))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Group(R.string.anywhere, Icons.Rounded.Layers, Color(0xFFDB2777)) {
                Toggle(R.string.floating, R.string.floating_sub, floating) { on ->
                    if (!on) context.stopService(Intent(context, FloatingService::class.java))
                    else if (Sys.canDrawOverlays(context)) startFloat()
                    else { waiting = true; Toast.makeText(context, R.string.overlay_ask, Toast.LENGTH_LONG).show(); try { overlay.launch(Intent(Sys.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))) } catch (_: Exception) { waiting = false } }
                }
                Toggle(R.string.pinned, R.string.pinned_sub, p.pinned) { on -> if (on && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) notify.launch(Manifest.permission.POST_NOTIFICATIONS) else pin(on) }
                Toggle(R.string.use_clip, R.string.use_clip_sub, p.clipboard) { app.settings.set(p.copy(clipboard = it)) }
                Text(stringResource(R.string.process_sub), Modifier.padding(16.dp, 4.dp, 16.dp, 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Group(R.string.appearance, Icons.Rounded.Palette, Color(0xFF7C3AED)) {
                Label(R.string.palette)
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PALETTES.forEachIndexed { i, x -> Box(Modifier.size(44.dp).clip(CircleShape).background(x.brush).clickable { app.settings.set(p.copy(palette = i)) }, contentAlignment = Alignment.Center) { if (p.palette == i) Icon(Icons.Rounded.Check, stringResource(R.string.enable), tint = Color.White) } }
                }
                Label(R.string.theme)
                Choice(listOf("system" to R.string.system, "light" to R.string.light, "dark" to R.string.dark), p.theme) { app.settings.set(p.copy(theme = it)) }
                Label(R.string.language)
                val lang = AppCompatDelegate.getApplicationLocales()[0]?.language ?: ""
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("" to stringResource(R.string.system), "ar" to "العربية", "en" to "English").forEach { (c, n) -> FilterChip(lang == c, { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(c)) }, { Text(n) }) }
                }
                Label(R.string.font_size, "${p.font}%")
                Slider(p.font.toFloat(), { app.settings.set(p.copy(font = (it / 10).toInt() * 10)) }, Modifier.padding(horizontal = 16.dp), valueRange = 80f..200f, steps = 11)
                Toggle(R.string.classic_font, null, p.classicFont) { app.settings.set(p.copy(classicFont = it)) }
            }
            Group(R.string.reading, Icons.Rounded.TouchApp, Color(0xFF0D9488)) {
                Toggle(R.string.tap_words, null, p.tapWords) { app.settings.set(p.copy(tapWords = it)) }
                Toggle(R.string.save_history, null, p.saveHistory) { app.settings.set(p.copy(saveHistory = it)) }
            }
            Group(R.string.about, Icons.Rounded.Info, Color(0xFFEA580C)) {
                Line(R.string.repo, p.repo.ifBlank { stringResource(R.string.repo_hint) }) { repo = true }
                Line(R.string.sources, "${stringResource(R.string.app_name)} ${BuildConfig.VERSION_NAME}") { sources = true }
            }
        }
    }
    if (repo) RepoDialog { repo = false }
    if (sources) { val items by app.catalog.items.collectAsStateWithLifecycle(); val ar = app.settings.arabic(context)
        AlertDialog({ sources = false }, title = { Text(stringResource(R.string.sources)) }, text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items.forEach { Column { Text(if (ar) it.nameAr else it.nameEn, fontWeight = FontWeight.Bold); Text(it.license + "\n" + it.source, style = MaterialTheme.typography.bodySmall) } }
            Text("Tajawal, Amiri: SIL Open Font License 1.1\nApache Commons Compress, AndroidX: Apache License 2.0", style = MaterialTheme.typography.bodySmall) } }, confirmButton = { TextButton({ sources = false }) { Text(stringResource(R.string.close)) } }) }
}

@Composable private fun Group(title: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, c: Color, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(vertical = 12.dp)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(c), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(21.dp), tint = Color.White) }
            Text(stringResource(title), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        content()
    }
@Composable private fun Label(t: Int, extra: String = "") = Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)) { Text(stringResource(t), Modifier.weight(1f), fontWeight = FontWeight.Medium); Text(extra, color = MaterialTheme.colorScheme.primary) }
@OptIn(ExperimentalLayoutApi::class) @Composable private fun Choice(o: List<Pair<String, Int>>, now: String, set: (String) -> Unit) = FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { o.forEach { (v, t) -> FilterChip(now == v, { set(v) }, { Text(stringResource(t)) }) } }
@Composable private fun Toggle(t: Int, sub: Int?, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clickable { set(!on) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(stringResource(t), style = MaterialTheme.typography.titleMedium); if (sub != null) Text(stringResource(sub), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
    Switch(on, set)
}
@Composable private fun Line(t: Int, sub: String, click: () -> Unit) = Column(Modifier.fillMaxWidth().clickable(onClick = click).padding(horizontal = 16.dp, vertical = 10.dp)) { Text(stringResource(t), style = MaterialTheme.typography.titleMedium); Text(sub, color = MaterialTheme.colorScheme.primary) }
