package com.bayan.dictionary.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bayan.dictionary.R
import com.bayan.dictionary.app
import com.bayan.dictionary.core.Page
import com.bayan.dictionary.core.Text as Norm
import com.bayan.dictionary.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

fun dirName(d: String?) = when (d) { "ar-ar" -> R.string.ar_ar; "ar-en" -> R.string.ar_en; "en-en" -> R.string.en_en; "en-ar" -> R.string.en_ar; else -> R.string.all }
fun dirColor(d: String?) = when (d) { "ar-ar" -> Color(0xFFC2410C); "ar-en" -> Color(0xFF0F766E); "en-en" -> Color(0xFF1D4ED8); "en-ar" -> Color(0xFF7E22CE); else -> Color(0xFF475569) }

/** State of the search tab; kept outside the screen so that switching tabs does not lose the word. */
class SearchState {
    var text by mutableStateOf("")
    var word by mutableStateOf("")
    var direction by mutableStateOf<String?>(null)
    /** The word in the root finder; null while the finder is closed. */
    var root by mutableStateOf<String?>(null)
    val trail = mutableStateListOf<String>()
    fun open(w: String) { val c = cleanWord(w); if (c.isEmpty()) return; if (word.isNotEmpty() && word != c) trail += word; word = c; text = c }
    fun back(): Boolean {
        if (text != word && word.isNotEmpty()) { text = word; return true }
        if (trail.isNotEmpty()) { word = trail.removeAt(trail.lastIndex); text = word; return true }
        if (word.isNotEmpty() || text.isNotEmpty()) { word = ""; text = ""; return true }
        return false
    }
    fun clear() { word = ""; text = ""; trail.clear() }
    private fun cleanWord(w: String) = w.replace(Regex("\\s+"), " ").trim().take(200)
}

@Composable fun SearchBox(text: String, onText: (String) -> Unit, modifier: Modifier = Modifier, compact: Boolean = false, onSearch: () -> Unit = {}, trailing: @Composable RowScope.() -> Unit = {}) {
    val focus = LocalFocusManager.current
    Row(Modifier.then(if (compact) modifier.height(44.dp) else modifier.height(56.dp)).clip(RoundedCornerShape(if (compact) 15.dp else 20.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.primary)
        BasicTextField(text, onText, Modifier.weight(1f).padding(horizontal = 10.dp), singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurface, textDirection = TextDirection.Content, fontSize = if (compact) 17.sp else 19.sp),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); onSearch() }),
            decorationBox = { f -> Box(contentAlignment = Alignment.CenterStart) { if (text.isEmpty()) Text(stringResource(if (compact) R.string.search else R.string.search_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis); f() } })
        if (text.isNotEmpty()) IconButton({ onText("") }, Modifier.size(40.dp)) { Icon(Icons.Rounded.Close, stringResource(R.string.clear), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        trailing()
    }
}

/** Shows the results for [word]; in the quick window this follows the typing. */
@Composable fun Results(word: String, direction: String?, modifier: Modifier = Modifier, compact: Boolean = false, delay: Long = 0, onFound: (Found?) -> Unit = {}, onRoot: ((String) -> Unit)? = null, onWord: (String) -> Unit) {
    val context = LocalContext.current; val dark = LocalDark.current; val app = context.app
    val prefs by app.settings.state.collectAsStateWithLifecycle(); val dicts by app.library.dicts.collectAsStateWithLifecycle()
    var found by remember { mutableStateOf<Found?>(null) }; var busy by remember { mutableStateOf(false) }
    val w = word.trim()
    LaunchedEffect(w, direction, dark, prefs.font, prefs.classicFont, prefs.tapWords, prefs.palette, dicts) {
        if (w.isEmpty()) { found = null; onFound(null); return@LaunchedEffect }
        if (delay > 0) delay(delay)
        busy = true
        val f = withContext(Dispatchers.Default) { lookup(context, w, direction, dark, compact) }
        busy = false; found = f; onFound(f)
        if (f.cards.isNotEmpty() && prefs.saveHistory) { delay(if (compact) 1500 else 0); withContext(Dispatchers.IO) { app.store.visited(w) } }
    }
    // Without the clip a WebView's first frame can paint over the bars around it.
    Box(modifier.fillMaxWidth().clipToBounds()) {
        if (found != null && !LocalInspectionMode.current) {
            var shown by remember { mutableStateOf<Found?>(null) }
            AndroidView({ ResultView(it) }, Modifier.fillMaxSize().clipToBounds(), onRelease = { it.destroy() }) { v -> v.onWord = onWord; onRoot?.let { v.onRoot = it }; if (shown !== found) { shown = found; found?.let { v.show(it.html) } } }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
    }
}

@Composable fun SearchScreen(s: SearchState, toDictionaries: () -> Unit) {
    val context = LocalContext.current; val app = context.app; val focus = LocalFocusManager.current
    val history by app.store.history.collectAsStateWithLifecycle(); val favs by app.store.favourites.collectAsStateWithLifecycle()
    val dicts by app.library.dicts.collectAsStateWithLifecycle(); val jobs by app.catalog.jobs.collectAsStateWithLifecycle()
    var found by remember { mutableStateOf<Found?>(null) }
    var suggestions by remember { mutableStateOf<List<Suggestion>>(emptyList()) }
    val open: (String) -> Unit = { focus.clearFocus(); s.open(it) }
    val typing = s.text.isNotBlank() && s.text != s.word
    BackHandler(s.word.isNotEmpty() || s.text.isNotEmpty()) { s.back() }
    LaunchedEffect(s.text, s.direction, dicts) {
        if (!typing) { suggestions = emptyList(); return@LaunchedEffect }
        delay(90); suggestions = withContext(Dispatchers.Default) { app.library.suggest(s.text, s.direction) }
    }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(open)
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 30.dp, bottomEnd = 30.dp)).background(LocalPalette.current.brush).statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp)) {
            AnimatedVisibility(s.word.isEmpty() && s.text.isEmpty()) {
                Column(Modifier.padding(bottom = 14.dp)) {
                    Text(stringResource(R.string.app_name), color = Color.White, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.tagline), color = Color.White, style = MaterialTheme.typography.bodyLarge)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (s.word.isNotEmpty()) IconButton({ s.back() }, Modifier.padding(end = 4.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), tint = Color.White) }
                SearchBox(s.text, { if (it.isEmpty()) s.clear() else s.text = it }, Modifier.weight(1f), onSearch = { open(s.text) }) {
                    if (s.text.isEmpty()) IconButton({
                        val lang = if (s.direction?.startsWith("en") == true) "en-US" else if (s.direction != null || app.settings.arabic(context)) "ar-EG" else "en-US"
                        try { mic.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)) }
                        catch (_: Exception) { Toast.makeText(context, R.string.no_mic, Toast.LENGTH_SHORT).show() }
                    }) { Icon(Icons.Rounded.Mic, stringResource(R.string.voice), tint = MaterialTheme.colorScheme.primary) }
                }
            }
            LazyRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf<String?>(null) + DIRECTIONS) { d ->
                    val on = s.direction == d
                    Text(stringResource(dirName(d)), Modifier.clip(CircleShape).background(if (on) Color.White else Color.Black.copy(alpha = .22f)).clickable { s.direction = d }.padding(horizontal = 16.dp, vertical = 9.dp),
                        color = if (on) dirColor(d) else Color.White, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        when {
            typing -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp)) {
                items(suggestions, key = { it.key }) { g ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { open(g.display) }.padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Search, null, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(14.dp))
                        Text(g.display, style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            s.word.isNotEmpty() -> {
                WordBar(s.word, found, favs)
                Results(s.word, s.direction, Modifier.weight(1f), onFound = { found = it }, onRoot = { focus.clearFocus(); s.root = it }) { open(it) }
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (dicts.isEmpty()) item {
                    Tile(if (jobs.isNotEmpty()) R.string.preparing else R.string.no_dicts, Icons.Rounded.AutoStories, Color(0xFF7C3AED), jobs.isNotEmpty(), toDictionaries)
                }
                item { Tile(R.string.root_finder, Icons.Rounded.AccountTree, Color(0xFF0D9488)) { s.root = "" } }
                item {
                    Tile(R.string.random_word, Icons.Rounded.Casino, Color(0xFFDB2777)) { app.library.random(s.direction)?.let(open) }
                }
                if (history.isNotEmpty()) item {
                    Text(stringResource(R.string.recent), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        history.take(24).forEachIndexed { i, h ->
                            val c = dirColor(DIRECTIONS[i % 4])
                            Text(h.word, Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerLowest).border(1.5.dp, c.copy(alpha = .55f), CircleShape).clickable { open(h.word) }.padding(horizontal = 16.dp, vertical = 9.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }
}

/** "الكشف في المعاجم": type a word, get its root and the root's articles. */
@Composable fun RootScreen(s: SearchState) {
    val context = LocalContext.current; val dark = LocalDark.current; val app = context.app; val focus = LocalFocusManager.current
    val prefs by app.settings.state.collectAsStateWithLifecycle(); val dicts by app.library.dicts.collectAsStateWithLifecycle()
    val given = s.root.orEmpty(); var text by remember { mutableStateOf(given.substringBefore('|')) }
    var choice by remember { mutableStateOf(given.substringAfter('|', "").ifEmpty { null }) }
    var found by remember { mutableStateOf<Found?>(null) }
    fun leave() { focus.clearFocus(); s.root = null }
    BackHandler { leave() }
    LaunchedEffect(given) { text = given.substringBefore('|'); choice = given.substringAfter('|', "").ifEmpty { null } }
    LaunchedEffect(text, choice, dark, prefs.font, prefs.classicFont, prefs.palette, prefs.tapWords, dicts) {
        if (text.isBlank()) { found = null; return@LaunchedEffect }
        delay(250); found = withContext(Dispatchers.Default) { lookupRoot(context, text, choice, dark) }
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 30.dp, bottomEnd = 30.dp)).background(LocalPalette.current.brush).statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ leave() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), tint = Color.White) }
                Text(stringResource(R.string.root_finder), color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            SearchBox(text, { text = it; choice = null }, Modifier.fillMaxWidth().padding(top = 6.dp))
        }
        if (found == null) Text(stringResource(R.string.root_hint), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        else Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            var shown by remember { mutableStateOf<Found?>(null) }
            AndroidView({ ResultView(it) }, Modifier.fillMaxSize().clipToBounds(), onRelease = { it.destroy() }) { v ->
                v.onWord = { w -> s.root = null; s.open(w) }
                v.onRoot = { r -> choice = r.substringAfter('|', "").ifEmpty { null } }
                if (shown !== found) { shown = found; found?.let { v.show(it.html) } }
            }
        }
    }
}

@Composable private fun Tile(text: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, busy: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(color), contentAlignment = Alignment.Center) { if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 3.dp) else Icon(icon, null, tint = Color.White) }
        Text(stringResource(text), Modifier.padding(start = 14.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable private fun WordBar(word: String, found: Found?, favs: List<Saved>) {
    val context = LocalContext.current; val app = context.app
    val key = remember(word) { Norm.normalize(word) }; val fav = remember(key, favs) { favs.any { Norm.normalize(it.word) == key } }
    fun plain() = word + "\n\n" + found?.cards.orEmpty().joinToString("\n\n") { c -> "【${c.name}】\n" + c.entries.joinToString("\n") { Page.plain(it.html) } }
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(word, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall.copy(textDirection = TextDirection.Content), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        IconButton({ app.speaker.say(word) }) { Icon(Icons.AutoMirrored.Rounded.VolumeUp, stringResource(R.string.listen), tint = MaterialTheme.colorScheme.primary) }
        IconButton({ app.store.toggle(word) }) { Icon(if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder, stringResource(if (fav) R.string.remove_fav else R.string.add_fav), tint = if (fav) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant) }
        if (found?.cards?.isNotEmpty() == true) {
            IconButton({ (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(word, plain().take(100_000))); Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show() }) { Icon(Icons.Rounded.ContentCopy, stringResource(R.string.copy), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            IconButton({ context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, plain().take(100_000)), null)) }) { Icon(Icons.Rounded.Share, stringResource(R.string.share), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
