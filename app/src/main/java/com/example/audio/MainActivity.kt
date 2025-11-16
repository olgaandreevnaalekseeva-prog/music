package com.example.audio

import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var mediaPlayer: MediaPlayer
    private lateinit var visualizerView: VisualizerView
    private lateinit var seekBar: SeekBar
    private lateinit var volumeSeekBar: SeekBar
    private lateinit var tvTrackTitle: TextView
    private lateinit var tvCurrentTime: TextView
    private lateinit var tvTotalTime: TextView
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnPrev: ImageButton
    private lateinit var btnNext: ImageButton
    private lateinit var lvPlaylist: ListView

    private var isSeeking = false
    private val handler = Handler(Looper.getMainLooper())

    private val seekBarUpdater = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed && ::mediaPlayer.isInitialized) {
                try {
                    if (mediaPlayer.isPlaying && !isSeeking) {
                        seekBar.progress = mediaPlayer.currentPosition
                        tvCurrentTime.text = formatTime(mediaPlayer.currentPosition.toLong())
                        visualizerView.invalidate()
                    }
                } catch (e: IllegalStateException) {
                    // ignore
                }
                handler.postDelayed(this, 50) // ← уменьшите до 50 мс для плавности
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        initViews()
        initMediaPlayer()
        initPlaylist()
        initControls()
        loadCurrentTrack()
    }

    private fun initViews() {
        visualizerView = findViewById(R.id.visualizerView)
        seekBar = findViewById(R.id.seekBar)
        volumeSeekBar = findViewById(R.id.volumeSeekBar)
        tvTrackTitle = findViewById(R.id.tvTrackTitle)
        tvCurrentTime = findViewById(R.id.tvCurrentTime)
        tvTotalTime = findViewById(R.id.tvTotalTime)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnPrev = findViewById(R.id.btnPrev)
        btnNext = findViewById(R.id.btnNext)
        lvPlaylist = findViewById(R.id.lvPlaylist)
    }

    private fun initMediaPlayer() {
        mediaPlayer = MediaPlayer().apply {
            setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            setOnPreparedListener { mp ->
                seekBar.max = mp.duration
                tvTotalTime.text = formatTime(mp.duration.toLong())
                Log.d("MediaPlayer", "Prepared, duration=${mp.duration}ms")
            }
            setOnCompletionListener {
                PlaylistManager.next()
                loadCurrentTrack()
            }
        }
    }

    private fun enableVisualizer() {
        try {
            visualizerView.release()
            visualizerView.linkToMediaPlayer(mediaPlayer)
        } catch (e: Exception) {
            Log.e("Visualizer", "Fallback will be used", e)
        }
    }

    private fun initPlaylist() {
        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_list_item_1,
            PlaylistManager.currentPlaylist.map { it.title }
        )
        lvPlaylist.adapter = adapter
        lvPlaylist.setOnItemClickListener { _, _, position, _ ->
            PlaylistManager.currentIndex = position
            loadCurrentTrack()
        }
    }

    private fun initControls() {
        btnPlayPause.setOnClickListener {
            if (mediaPlayer.isPlaying) {
                mediaPlayer.pause()
                btnPlayPause.setImageResource(R.drawable.ic_play)
                visualizerView.invalidate() // заморозить волну
            } else {
                try {
                    mediaPlayer.start()
                    btnPlayPause.setImageResource(R.drawable.ic_pause)
                    handler.post(seekBarUpdater)
                    enableVisualizer() // можно без задержки — sessionId уже готов
                } catch (e: IllegalStateException) {
                    Toast.makeText(this, "Ошибка воспроизведения", Toast.LENGTH_SHORT).show()
                    loadCurrentTrack()
                }
            }
        }

        btnPrev.setOnClickListener {
            PlaylistManager.prev()
            loadCurrentTrack()
        }

        btnNext.setOnClickListener {
            PlaylistManager.next()
            loadCurrentTrack()
        }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser && !isSeeking) {
                    tvCurrentTime.text = formatTime(progress.toLong())
                    // Обновляем визуализацию в реальном времени
                    if (!mediaPlayer.isPlaying) {
                        visualizerView.invalidate()
                    }
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) {
                isSeeking = true
                handler.removeCallbacks(seekBarUpdater) // избегаем конфликта
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                isSeeking = false
                if (seekBar.max > 0) {
                    try {
                        mediaPlayer.seekTo(seekBar.progress)
                        tvCurrentTime.text = formatTime(seekBar.progress.toLong())
                        visualizerView.invalidate() // синхронизируем волну
                        if (mediaPlayer.isPlaying) {
                            handler.post(seekBarUpdater)
                        }
                    } catch (e: IllegalStateException) {
                        Log.e("Seek", "Seek failed", e)
                    }
                }
            }
        })

                volumeSeekBar.progress = 70
                volumeSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val volume = progress / 100f
                    mediaPlayer.setVolume(volume, volume)
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {}
        })
    }

    private fun loadCurrentTrack() {
        val track = PlaylistManager.getCurrentTrack() ?: return

        try {
            // Сброс
            if (::mediaPlayer.isInitialized) {
                mediaPlayer.release()
            }
            mediaPlayer = MediaPlayer()
            initMediaPlayer() // восстанавливаем слушатели

            // UI
            tvTrackTitle.text = track.title
            btnPlayPause.setImageResource(R.drawable.ic_play)
            seekBar.progress = 0
            tvCurrentTime.text = "0:00"
            tvTotalTime.text = "0:00"

            // Загрузка
            val afd = resources.openRawResourceFd(track.resourceId)
            mediaPlayer.setDataSource(afd.fileDescriptor, afd.startOffset, afd.declaredLength)
            afd.close()

            mediaPlayer.prepareAsync()

        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, "Ошибка загрузки: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun formatTime(ms: Long): String {
        val totalSecs = ms / 1000
        val mins = totalSecs / 60
        val secs = totalSecs % 60
        return String.format("%02d:%02d", mins, secs) // 01:23, а не 1:23
    }

    override fun onResume() {
        super.onResume()
        if (::mediaPlayer.isInitialized && mediaPlayer.isPlaying) {
            handler.post(seekBarUpdater)
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(seekBarUpdater)
    }

    override fun onDestroy() {
        super.onDestroy()
        visualizerView.release()
        if (::mediaPlayer.isInitialized) {
            mediaPlayer.release()
        }
        handler.removeCallbacksAndMessages(null)
    }
}