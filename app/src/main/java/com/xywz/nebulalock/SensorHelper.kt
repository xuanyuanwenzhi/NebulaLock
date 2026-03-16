package com.xywz.nebulalock

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.suspendCancellableCoroutine
import java.security.MessageDigest
import kotlin.coroutines.resume

object SensorHelper {

    suspend fun collectSensorData(context: Context, durationMs: Long = 3000): ByteArray? =
        suspendCancellableCoroutine { continuation ->
            try {
                val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
                val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                if (accelerometer == null) {
                    continuation.resume(null)
                    return@suspendCancellableCoroutine
                }

                val bufferSize = AudioRecord.getMinBufferSize(
                    44100,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (bufferSize == AudioRecord.ERROR || bufferSize == AudioRecord.ERROR_BAD_VALUE) {
                    continuation.resume(null)
                    return@suspendCancellableCoroutine
                }

                val audioRecord = try {
                    AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        44100,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufferSize
                    )
                } catch (e: SecurityException) {
                    continuation.resume(null)
                    return@suspendCancellableCoroutine
                }

                val sensorData = mutableListOf<Float>()
                val audioData = mutableListOf<Byte>()

                val sensorListener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                            sensorData.addAll(event.values.toList())
                        }
                    }
                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
                }

                sensorManager.registerListener(sensorListener, accelerometer, SensorManager.SENSOR_DELAY_GAME)

                audioRecord.startRecording()
                val audioBuffer = ByteArray(bufferSize)

                val audioThread = Thread {
                    val startTime = System.currentTimeMillis()
                    while (System.currentTimeMillis() - startTime < durationMs && !Thread.currentThread().isInterrupted) {
                        val read = audioRecord.read(audioBuffer, 0, audioBuffer.size)
                        if (read > 0) {
                            audioData.addAll(audioBuffer.sliceArray(0 until read).toList())
                        }
                    }
                }
                audioThread.start()
                audioThread.join(durationMs)
                audioThread.interrupt()

                sensorManager.unregisterListener(sensorListener)
                audioRecord.stop()
                audioRecord.release()

                val combined = sensorData.toByteArray() + audioData.toByteArray()
                val digest = MessageDigest.getInstance("SHA-256").digest(combined)
                continuation.resume(digest)
            } catch (e: Exception) {
                e.printStackTrace()
                continuation.resume(null)
            }
        }

    private fun List<Float>.toByteArray(): ByteArray {
        val buffer = java.nio.ByteBuffer.allocate(size * 4)
        forEach { buffer.putFloat(it) }
        return buffer.array()
    }
}