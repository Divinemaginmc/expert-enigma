package com.wangzan101.vexia_zovex.calls.ui

import android.media.MediaPlayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 通话Records里的录音Actions(#820);由Settings页从 [com.wangzan101.vexia_zovex.calls.CallRecordings] 接Up。 */
internal class CallRecordingAccess(
    val exists: (String) -> Boolean,
    /** 解密成缓存Directory里的临时 WAV;播完删。 */
    val open: (String, File) -> File?,
    val delete: suspend (String) -> Unit,
)

/** Play / Stop", "Delete recording。Play时先解密到缓存Directory,StoporLeave页面就删掉临时Files。 */
@Composable
internal fun CallRecordingPlayer(id: String, access: CallRecordingAccess) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var present by remember(id) { mutableStateOf(access.exists(id)) }
    var player by remember(id) { mutableStateOf<MediaPlayer?>(null) }
    var loading by remember(id) { mutableStateOf(false) }
    val temp = remember(id) { File(context.cacheDir, "call-recording-play.wav") }
    fun stop() {
        player?.runCatching { stop(); release() }
        player = null
        temp.delete()
    }
    DisposableEffect(id) { onDispose { stop() } }
    if (!present) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        VexiaZovexButton(
            text = stringResource(if (player != null) R.string.calls_recording_stop else R.string.calls_recording_play),
            onClick = {
                if (player != null) stop()
                else if (!loading) scope.launch {
                    loading = true
                    val file = withContext(Dispatchers.IO) { runCatching { access.open(id, temp) }.getOrNull() }
                    loading = false
                    if (file == null) { present = access.exists(id); return@launch }
                    player = runCatching {
                        MediaPlayer().apply {
                            setDataSource(file.path)
                            setOnCompletionListener { stop() }
                            prepare()
                            start()
                        }
                    }.getOrNull()
                    if (player == null) temp.delete()
                }
            },
            enabled = !loading,
            kind = ButtonKind.Tonal,
            size = ButtonSize.Small,
            modifier = Modifier.weight(1f).testTag("call-record-recording-play"),
        )
        VexiaZovexButton(
            text = stringResource(R.string.calls_recording_delete),
            onClick = {
                stop()
                scope.launch { access.delete(id); present = false }
            },
            kind = ButtonKind.Text,
            size = ButtonSize.Small,
            modifier = Modifier.weight(1f).testTag("call-record-recording-delete"),
        )
    }
}
