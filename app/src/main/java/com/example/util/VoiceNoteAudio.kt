package com.example.util

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/**
 * Real voice-note recording (MediaRecorder, AAC in .m4a) and playback
 * (MediaPlayer). Before this, the mic button only ran a timer and the
 * play button only showed a spinner — no audio existed at all.
 *
 * The caller must already hold RECORD_AUDIO permission; [start] throws
 * with a user-facing message when recording cannot begin.
 */
class VoiceNoteRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startedAtEpoch: Long = 0L

    val isRecording: Boolean get() = recorder != null

    fun elapsedSeconds(): Int =
        if (startedAtEpoch == 0L) 0
        else ((System.currentTimeMillis() - startedAtEpoch) / 1000L).toInt()

    fun start(): File {
        stopQuietly(deleteFile = true)
        val dir = File(context.cacheDir, "voice_notes").apply { mkdirs() }
        val file = File(dir, "vn_${System.currentTimeMillis()}.m4a")
        val newRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        try {
            newRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            newRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            newRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            newRecorder.setAudioSamplingRate(22050)
            newRecorder.setAudioEncodingBitRate(24_000)
            newRecorder.setAudioChannels(1)
            newRecorder.setMaxDuration(RabtaMediaLimits.MAX_VOICE_SECONDS * 1000)
            newRecorder.setOutputFile(file.absolutePath)
            newRecorder.prepare()
            newRecorder.start()
        } catch (e: Exception) {
            runCatching { newRecorder.release() }
            file.delete()
            throw IllegalStateException(
                "Could not start recording. Check microphone permission and try again."
            )
        }
        recorder = newRecorder
        outputFile = file
        startedAtEpoch = System.currentTimeMillis()
        return file
    }

    /**
     * Stops recording. Returns the recorded file and its real duration in
     * seconds, or null when the recording was too short / failed (the
     * caller must tell the user, never send a fake voice note).
     */
    fun stop(): Pair<File, Int>? {
        val active = recorder ?: return null
        val file = outputFile
        val duration = elapsedSeconds()
        recorder = null
        outputFile = null
        startedAtEpoch = 0L
        val stoppedCleanly = runCatching { active.stop() }.isSuccess
        runCatching { active.release() }
        if (!stoppedCleanly || file == null || !file.exists() || file.length() == 0L) {
            file?.delete()
            return null
        }
        return file to maxOf(1, duration)
    }

    fun cancel() = stopQuietly(deleteFile = true)

    private fun stopQuietly(deleteFile: Boolean) {
        val active = recorder
        recorder = null
        startedAtEpoch = 0L
        if (active != null) {
            runCatching { active.stop() }
            runCatching { active.release() }
        }
        if (deleteFile) outputFile?.delete()
        outputFile = null
    }
}

/**
 * Single shared voice-note player: tapping play on another note stops the
 * current one, tapping the same note pauses/resumes it (WhatsApp style).
 */
object VoiceNotePlayer {

    private var player: MediaPlayer? = null

    var currentMessageId: String? = null
        private set

    val isPlaying: Boolean
        get() = runCatching { player?.isPlaying == true }.getOrDefault(false)

    fun positionMs(): Int = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)

    fun durationMs(): Int = runCatching { player?.duration ?: 0 }.getOrDefault(0)

    /**
     * Plays [file] for [messageId]. Returns false when the file cannot be
     * played (missing/damaged) so the UI can say so honestly.
     */
    fun play(messageId: String, file: File, onComplete: (String) -> Unit): Boolean {
        stop()
        if (!file.exists() || file.length() == 0L) return false
        val newPlayer = MediaPlayer()
        return try {
            newPlayer.setDataSource(file.absolutePath)
            newPlayer.setOnCompletionListener {
                val finishedId = currentMessageId
                stop()
                if (finishedId != null) onComplete(finishedId)
            }
            newPlayer.setOnErrorListener { _, _, _ ->
                val failedId = currentMessageId
                stop()
                if (failedId != null) onComplete(failedId)
                true
            }
            newPlayer.prepare()
            newPlayer.start()
            player = newPlayer
            currentMessageId = messageId
            true
        } catch (e: Exception) {
            runCatching { newPlayer.release() }
            player = null
            currentMessageId = null
            false
        }
    }

    fun pause() {
        runCatching { if (player?.isPlaying == true) player?.pause() }
    }

    fun resume(): Boolean = runCatching {
        player?.start()
        player != null
    }.getOrDefault(false)

    fun stop() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        currentMessageId = null
    }
}
