package com.beamlocal.app.features.transfer

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AudioRecorderHelper(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null

    fun startRecording(): Boolean {
        release()
        return try {
            val stamp = SimpleDateFormat("HHmmss", Locale.getDefault()).format(Date())
            val file = File(context.cacheDir, "voice_$stamp.m4a")
            val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(128_000)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(file.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            outputFile = file
            true
        } catch (_: Exception) {
            release()
            false
        }
    }

    fun getAmplitude(): Int {
        return runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
    }

    fun stopRecording(): File? {
        val file = outputFile
        return try {
            recorder?.stop()
            release()
            if (file != null && file.exists() && file.length() > 0L) file else null
        } catch (_: Exception) {
            release()
            file?.delete()
            null
        }
    }

    fun cancelRecording() {
        val file = outputFile
        runCatching { recorder?.stop() }
        release()
        file?.delete()
    }

    fun release() {
        runCatching { recorder?.reset() }
        runCatching { recorder?.release() }
        recorder = null
        outputFile = null
    }
}