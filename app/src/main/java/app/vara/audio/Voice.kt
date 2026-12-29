package app.vara.audio

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** Records voice notes as AAC in .m4a files. */
class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    val isRecording get() = recorder != null

    fun start(target: File) {
        stopQuietly()
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioSamplingRate(44_100)
        r.setAudioEncodingBitRate(64_000)
        r.setAudioChannels(1)
        r.setOutputFile(target.path)
        r.prepare()
        r.start()
        recorder = r
        file = target
        startedAt = SystemClock.elapsedRealtime()
    }

    fun elapsedMs(): Long = if (recorder != null) SystemClock.elapsedRealtime() - startedAt else 0

    /** Stops and returns the duration, or null if the recording failed or was too short. */
    fun stop(): Long? {
        val r = recorder ?: return null
        val ms = elapsedMs()
        recorder = null
        return try {
            r.stop()
            ms
        } catch (e: RuntimeException) {
            file?.delete()
            null
        } finally {
            r.release()
        }
    }

    fun cancel() {
        stopQuietly()
        file?.delete()
    }

    private fun stopQuietly() {
        recorder?.let { runCatching { it.stop() }; it.release() }
        recorder = null
    }
}

/** Plays one voice note at a time. */
class VoicePlayer {
    data class State(val path: String? = null, val playing: Boolean = false)

    private var player: MediaPlayer? = null
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun toggle(file: File) {
        val cur = _state.value
        if (cur.path == file.path && cur.playing) {
            stop()
            return
        }
        stop()
        val p = MediaPlayer()
        try {
            p.setDataSource(file.path)
            p.setOnCompletionListener { stop() }
            p.prepare()
            p.start()
            player = p
            _state.value = State(file.path, true)
        } catch (e: Exception) {
            p.release()
        }
    }

    fun stop() {
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        _state.value = State()
    }
}
