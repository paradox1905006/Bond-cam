package com.dparadox.bondcam.ui.stream

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.dparadox.bondcam.R
import com.dparadox.bondcam.core.common.describe
import com.dparadox.bondcam.core.database.RecordingDao
import com.dparadox.bondcam.stream.StreamLinks
import com.dparadox.bondcam.stream.StreamManager
import com.dparadox.bondcam.ui.components.ActionButton
import com.dparadox.bondcam.ui.components.ErrorText
import com.dparadox.bondcam.ui.components.ProtoCard
import com.dparadox.bondcam.ui.components.ScreenScaffold
import com.dparadox.bondcam.core.designsystem.MonoFamily
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber

sealed interface StreamState {
    data object Loading : StreamState
    data class Ready(val links: StreamLinks, val title: String) : StreamState
    data class Error(val message: String) : StreamState
}

@HiltViewModel
class StreamViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val manager: StreamManager,
    recordings: RecordingDao,
) : ViewModel() {
    private val fileId: String = savedState.get<String>("fileId").orEmpty()
    val state = MutableStateFlow<StreamState>(StreamState.Loading)
    private var opened = false

    init {
        viewModelScope.launch {
            try {
                val file = recordings.get(fileId)
                val links = manager.open(fileId)
                opened = true
                state.value = StreamState.Ready(links, file?.cameraName.orEmpty())
            } catch (e: Exception) {
                Timber.tag("Stream").w("could not open the stream: %s", e.describe())
                state.value = StreamState.Error(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    override fun onCleared() {
        if (opened) manager.release()
    }
}

/**
 * Plays a recording through BondCam's own stream server: from the phone when the file is still there, otherwise straight
 * from Telegram, a piece at a time. Nothing is saved. With Wi-Fi sharing on it also shows the link for other devices.
 */
@Composable
fun StreamScreen(viewModel: StreamViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val ready = state as? StreamState.Ready
    ScreenScaffold(titleText = ready?.title?.takeIf { it.isNotEmpty() } ?: stringResource(R.string.stream_title)) {
        when (val s = state) {
            StreamState.Loading -> Text(stringResource(R.string.stream_loading), Modifier.padding(16.dp))
            is StreamState.Error -> ErrorText(stringResource(R.string.stream_error) + " " + s.message, Modifier.padding(16.dp))
            is StreamState.Ready -> {
                var playerError by remember { mutableStateOf<String?>(null) }
                val player = remember(s.links.local) {
                    ExoPlayer.Builder(context).build().apply {
                        addListener(object : Player.Listener {
                            override fun onPlayerError(error: PlaybackException) {
                                Timber.tag("Stream").w("player error %s: %s (cause: %s)", error.errorCodeName, error.message, error.cause?.message)
                                playerError = error.errorCodeName
                            }
                        })
                        setMediaItem(MediaItem.fromUri(Uri.parse(s.links.local)))
                        prepare()
                        playWhenReady = true
                    }
                }
                DisposableEffect(player) { onDispose { player.release() } }
                Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
                    AndroidView(
                        factory = {
                            PlayerView(it).apply {
                                this.player = player
                                setBackgroundColor(android.graphics.Color.BLACK)
                                setShutterBackgroundColor(android.graphics.Color.BLACK)
                                setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    playerError?.let { ErrorText(stringResource(R.string.stream_player_error, it)) }
                    Text(stringResource(R.string.stream_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    s.links.lan?.let { lan ->
                        ProtoCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.stream_lan_title), style = MaterialTheme.typography.titleSmall)
                                SelectionContainer { Text(lan, style = MaterialTheme.typography.bodySmall, fontFamily = MonoFamily) }
                                ActionButton(R.string.stream_copy, { copyLink(context, lan) }, primary = false)
                                Text(stringResource(R.string.stream_lan_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun copyLink(context: Context, text: String) {
    val ok = runCatching {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("BondCam link", text))
    }.isSuccess
    Toast.makeText(context, context.getString(if (ok) R.string.stream_copied else R.string.log_copy_failed), Toast.LENGTH_SHORT).show()
}
