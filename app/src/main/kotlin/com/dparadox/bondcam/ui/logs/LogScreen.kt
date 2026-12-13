package com.dparadox.bondcam.ui.logs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dparadox.bondcam.R
import com.dparadox.bondcam.core.common.LogBuffer
import com.dparadox.bondcam.core.common.LogEntry
import com.dparadox.bondcam.ui.components.ScreenScaffold
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class LogViewModel @Inject constructor() : ViewModel() {
    val entries = MutableStateFlow<List<LogEntry>>(emptyList())

    init {
        viewModelScope.launch {
            // StateFlow keeps only the newest version, so the delay also limits redraws to about three per second.
            LogBuffer.version.collect {
                entries.value = LogBuffer.snapshot()
                delay(300)
            }
        }
    }

    fun clear() = LogBuffer.clear()
}

private enum class LogLevel(val minPriority: Int, val label: Int) {
    ALL(Log.VERBOSE, R.string.log_level_all),
    INFO(Log.INFO, R.string.log_level_info),
    WARN(Log.WARN, R.string.log_level_warn),
    ERROR(Log.ERROR, R.string.log_level_error),
}

/** logcat inside the app: every line the app logs (passwords and tokens masked), filterable, selectable, copyable. */
@Composable
fun LogScreen(viewModel: LogViewModel = hiltViewModel()) {
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var level by remember { mutableStateOf(LogLevel.ALL) }
    var query by remember { mutableStateOf("") }
    var follow by remember { mutableStateOf(true) }

    val shown = remember(entries, level, query) {
        val q = query.trim()
        entries.filter { it.priority >= level.minPriority && (q.isEmpty() || it.message.contains(q, true) || it.tag.contains(q, true)) }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(shown.lastOrNull()?.id, follow) {
        if (follow && shown.isNotEmpty()) listState.scrollToItem(shown.lastIndex)
    }

    ScreenScaffold(title = R.string.log_title) {
        Text(
            stringResource(R.string.log_hint), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall,
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LogLevel.entries.forEach { l ->
                FilterChip(selected = level == l, onClick = { level = l }, label = { Text(stringResource(l.label)) })
            }
            FilterChip(selected = follow, onClick = { follow = !follow }, label = { Text(stringResource(R.string.log_follow)) })
        }
        OutlinedTextField(
            query, { query = it }, label = { Text(stringResource(R.string.log_search)) }, singleLine = true,
            keyboardOptions = KeyboardOptions.Default, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = {
                val ok = copyToClipboard(context, LogBuffer.toText(shown))
                Toast.makeText(context, if (ok) context.getString(R.string.log_copied, shown.size) else context.getString(R.string.log_copy_failed), Toast.LENGTH_SHORT).show()
            }, enabled = shown.isNotEmpty()) { Text(stringResource(R.string.log_copy)) }
            TextButton(onClick = { share(context, LogBuffer.toText(shown)) }, enabled = shown.isNotEmpty()) { Text(stringResource(R.string.log_share)) }
            TextButton(onClick = { viewModel.clear() }, enabled = entries.isNotEmpty()) { Text(stringResource(R.string.log_clear)) }
            Text(
                stringResource(R.string.log_count, shown.size, entries.size),
                Modifier.padding(start = 8.dp).align(androidx.compose.ui.Alignment.CenterVertically),
                style = MaterialTheme.typography.labelSmall,
            )
        }
        if (shown.isEmpty()) {
            Text(stringResource(R.string.log_empty), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
        } else {
            SelectionContainer(Modifier.weight(1f)) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    items(shown, key = { it.id }) { e ->
                        Text(
                            LogBuffer.format(e),
                            Modifier.padding(vertical = 2.dp),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = when {
                                e.priority >= Log.ERROR -> MaterialTheme.colorScheme.error
                                e.priority == Log.WARN -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
            }
        }
    }
}

private const val MAX_COPY_CHARS = 400_000
private const val MAX_SHARE_CHARS = 200_000

private fun copyToClipboard(context: Context, text: String): Boolean = try {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("BondCam log", text.takeLast(MAX_COPY_CHARS)))
    true
} catch (e: Exception) {
    false
}

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text.takeLast(MAX_SHARE_CHARS))
        putExtra(Intent.EXTRA_SUBJECT, "BondCam log")
    }
    val chooser = Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(chooser) }
}
