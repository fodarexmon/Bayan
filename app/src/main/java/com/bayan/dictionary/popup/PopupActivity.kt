package com.bayan.dictionary.popup

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.bayan.dictionary.R
import com.bayan.dictionary.app
import com.bayan.dictionary.ui.*

/** The quick window: opened from the text selection menu, the share sheet, a reader app or the notification. */
class PopupActivity : AppCompatActivity() {
    private val query = mutableStateOf("")
    private var waitingForClip = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        take(intent)
        val gravity = intent.getIntExtra("EXTRA_GRAVITY", Gravity.BOTTOM)
        val asked = intent.getIntExtra("EXTRA_HEIGHT", 0)
        setContent {
            BayanTheme {
                var text by query
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { if (text.isEmpty() && !waitingForClip) runCatching { focus.requestFocus() } }
                Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { finish() }.safeDrawingPadding().padding(10.dp),
                    contentAlignment = if (gravity and Gravity.VERTICAL_GRAVITY_MASK == Gravity.TOP) Alignment.TopCenter else Alignment.BottomCenter) {
                    val h = if (asked > 200) with(androidx.compose.ui.platform.LocalDensity.current) { asked.toDp() } else (resources.configuration.screenHeightDp * .6f).dp
                    Surface(Modifier.fillMaxWidth().widthIn(max = 560.dp).height(h).clickable(remember { MutableInteractionSource() }, null) { },
                        shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.background, shadowElevation = 12.dp) {
                        Column {
                            Row(Modifier.fillMaxWidth().background(LocalPalette.current.brush).padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                SearchBox(text, { text = it }, Modifier.weight(1f).focusRequester(focus), compact = true)
                                IconButton({ app.speaker.say(text) }) { Icon(Icons.AutoMirrored.Rounded.VolumeUp, stringResource(R.string.listen), tint = Color.White) }
                                IconButton({
                                    startActivity(Intent(this@PopupActivity, MainActivity::class.java).putExtra("word", text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish()
                                }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.open_app), tint = Color.White) }
                                IconButton({ finish() }) { Icon(Icons.Rounded.Close, stringResource(R.string.close), tint = Color.White) }
                            }
                            Results(text, null, Modifier.weight(1f), compact = true, delay = 250) { text = it }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); take(i) }

    private fun take(i: Intent) {
        val t = i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT) ?: i.getStringExtra("EXTRA_QUERY") ?: i.getStringExtra(Intent.EXTRA_TEXT)
        query.value = cleanQuery(t)
        waitingForClip = query.value.isEmpty() && app.settings.state.value.clipboard
    }

    override fun onWindowFocusChanged(has: Boolean) {
        super.onWindowFocusChanged(has)
        // Android lets an app read the clipboard only while its window has the focus.
        if (has && waitingForClip) { waitingForClip = false; if (query.value.isEmpty()) query.value = clipWord(this) }
    }
}

fun cleanQuery(t: CharSequence?): String = t?.toString().orEmpty().replace(Regex("\\s+"), " ").trim().trim('"', '“', '”', '«', '»', '(', ')', '.', ',', '،', '؛', ':', '!', '؟', '?', ' ').take(120)

fun clipWord(c: Context): String = try {
    val d = (c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
    if (d == null || d.itemCount == 0) "" else cleanQuery(d.getItemAt(0).text).takeIf { it.length <= 60 && !it.contains("://") }.orEmpty()
} catch (_: Exception) { "" }
