package com.example.audio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaPlayer
import android.media.audiofx.Visualizer
import android.util.AttributeSet
import android.util.Log
import android.view.View
import kotlin.math.sin

class VisualizerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var visualizer: Visualizer? = null
    private var fallbackEnabled = false
    private var mediaPlayerRef: MediaPlayer? = null

    private val paint = Paint().apply {
        color = Color.WHITE
        strokeWidth = 2f
        style = Paint.Style.STROKE
    }

    private val captureSize = 128
    private val waveform = ByteArray(captureSize)

    init {
        // Инициализируем
        for (i in waveform.indices) {
            waveform[i] = 0
        }
    }

    private fun updateFallbackWaveform() {
        val mp = mediaPlayerRef ?: return
        val pos = mp.currentPosition.toLong()
        val dur = mp.duration.toLong().coerceAtLeast(1)
        val progress = pos.toDouble() / dur
        val time = System.currentTimeMillis() / 40.0

        for (i in waveform.indices) {
            val phase = i * 0.15 + progress * 10
            val ampMod = 0.3 + 0.7 * sin(time * 0.1 + i * 0.05)
            val value = (sin(phase) * 100 * ampMod).toInt().coerceIn(-128, 127).toByte()
            waveform[i] = value
        }
    }

    fun linkToMediaPlayer(mediaPlayer: MediaPlayer) {
        release()
        mediaPlayerRef = mediaPlayer

        try {
            visualizer = Visualizer(mediaPlayer.audioSessionId).apply {
                setCaptureSize(captureSize)
                setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(v: Visualizer?, data: ByteArray?, rate: Int) {
                            data?.let {
                                System.arraycopy(it, 0, waveform, 0, kotlin.math.min(it.size, waveform.size))
                                postInvalidate()
                            }
                        }
                        override fun onFftDataCapture(v: Visualizer?, data: ByteArray?, rate: Int) {}
                    },
                    Visualizer.getMaxCaptureRate() / 2,
                    true, false
                )
                enabled = true
            }
            fallbackEnabled = false
            Log.d("Visualizer", "Native mode")
            return
        } catch (e: Exception) {
            Log.w("Visualizer", "Native failed", e)
        }

        fallbackEnabled = true
        Log.d("Visualizer", "✅ Fallback mode")
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        canvas.drawLine(0f, height / 2f, width.toFloat(), height / 2f, paint.apply { alpha = 64 })

        if (fallbackEnabled) {
            if (mediaPlayerRef?.isPlaying == true) {
                updateFallbackWaveform()
            }
        }

        val step = if (waveform.size > 1) width.toFloat() / (waveform.size - 1) else 1f
        for (i in waveform.indices) {
            val x = i * step
            val amp = (waveform[i].toInt() + 128) / 256f
            val y = height - amp * height

            if (i == 0) {
                canvas.drawLine(x, height / 2f, x, y, paint)
            } else {
                val prevX = (i - 1) * step
                val prevAmp = (waveform[i - 1].toInt() + 128) / 256f
                val prevY = height - prevAmp * height
                canvas.drawLine(prevX, prevY, x, y, paint)
            }
        }

        if (fallbackEnabled) {
            paint.color = Color.argb(128, 255, 255, 0)
            canvas.drawText("Fallback", 10f, 25f, paint)
        }
    }

    fun release() {
        visualizer?.release()
        visualizer = null
        mediaPlayerRef = null
        fallbackEnabled = false
        waveform.fill(0)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        release()
    }
}