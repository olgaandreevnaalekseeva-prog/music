package com.example.audio

import android.app.*
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.*
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import java.io.IOException

class AudioPlayerService : Service(), MediaPlayer.OnPreparedListener,
    MediaPlayer.OnCompletionListener, MediaPlayer.OnErrorListener {

    companion object {
        const val ACTION_PLAY = "action_play"
        const val ACTION_PAUSE = "action_pause"
        const val ACTION_NEXT = "action_next"
        const val ACTION_PREV = "action_prev"
        const val ACTION_SEEK = "action_seek"
        const val ACTION_SET_VOLUME = "action_set_volume"
        const val EXTRA_POSITION = "extra_position"

        private const val NOTIFICATION_ID = 101
        private const val CHANNEL_ID = "audio_player_channel"

        var callback: PlayerCallback? = null
    }

    interface PlayerCallback {
        fun onTrackChanged(track: Track?)
        fun onPlaybackStateChanged(isPlaying: Boolean)
        fun onProgressUpdated(currentMs: Int, durationMs: Int)
        fun onError(message: String)
    }

    data class Track(
        val title: String,
        val fileName: String
    )

    object PlaylistManager {
        private val defaultTracks = listOf(
            Track("Track 1", "track1.mp3"),
            Track("Track 2", "track2.mp3"),
            Track("Track 3", "track3.mp3"),
            Track("Track 4", "track4.mp3"),
            Track("Track 5", "track5.mp3")
        )

        var currentPlaylist: List<Track> = defaultTracks
        var currentIndex = 0

        fun getCurrentTrack(): Track? = currentPlaylist.getOrNull(currentIndex)
        fun next() { currentIndex = (currentIndex + 1) % currentPlaylist.size }
        fun prev() { currentIndex = if (currentIndex == 0) currentPlaylist.lastIndex else currentIndex - 1 }
    }

    private lateinit var mediaPlayer: MediaPlayer
    private lateinit var notificationManager: NotificationManager
    private var isPrepared = false
    private val handler = Handler(Looper.getMainLooper())
    private var focusRequest: AudioFocusRequest? = null

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        initMediaPlayer()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    private fun initMediaPlayer() {
        mediaPlayer = MediaPlayer().apply {
            setOnPreparedListener(this@AudioPlayerService)
            setOnCompletionListener(this@AudioPlayerService)
            setOnErrorListener(this@AudioPlayerService)
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Audio Player",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Controls for audio playback"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(isPlaying: Boolean = mediaPlayer.isPlaying): Notification {
        val intent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent, PendingIntent.FLAG_IMMUTABLE
        )

        val playAction = if (isPlaying) {
            NotificationCompat.Action(
                android.R.drawable.ic_media_pause,
                "Pause",
                getActionIntent(ACTION_PAUSE)
            )
        } else {
            NotificationCompat.Action(
                android.R.drawable.ic_media_play,
                "Play",
                getActionIntent(ACTION_PLAY)
            )
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(PlaylistManager.getCurrentTrack()?.title ?: "Audio Player")
            .setContentText("Playing music...")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_previous, "Prev", getActionIntent(ACTION_PREV))
            .addAction(playAction)
            .addAction(android.R.drawable.ic_media_next, "Next", getActionIntent(ACTION_NEXT))
            .setStyle(MediaStyle()  // ✅ Теперь разрешено
                .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun getActionIntent(action: String): PendingIntent {
        val intent = Intent(this, AudioPlayerService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this, action.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun updateNotification() {
        notificationManager.notify(NOTIFICATION_ID, buildNotification(mediaPlayer.isPlaying))
    }

    // === API ===
    fun loadTrack(assetPath: String) {
        try {
            mediaPlayer.reset()
            isPrepared = false

            val fd = assets.openFd(assetPath)
            mediaPlayer.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            fd.close()

            requestAudioFocus()
            mediaPlayer.prepareAsync()
        } catch (e: Exception) {
            Log.e("AudioPlayerService", "Load failed: $assetPath", e)
            callback?.onError("Не удалось загрузить: ${e.message}")
        }
    }

    fun play() {
        if (mediaPlayer.isPlaying) return
        if (!isPrepared) {
            try {
                mediaPlayer.prepare()
                isPrepared = true
            } catch (e: Exception) {
                callback?.onError("Подготовка не удалась")
                return
            }
        }
        try {
            mediaPlayer.start()
            updateNotification()
            callback?.onPlaybackStateChanged(true)
        } catch (e: IllegalStateException) {
            callback?.onError("Плеер в недопустимом состоянии")
        }
    }

    fun pause() {
        if (mediaPlayer.isPlaying) {
            mediaPlayer.pause()
            updateNotification()
            callback?.onPlaybackStateChanged(false)
        }
    }

    fun seekTo(positionMs: Int) {
        if (isPrepared || mediaPlayer.isPlaying) {
            mediaPlayer.seekTo(positionMs)
        }
    }

    fun setVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        mediaPlayer.setVolume(v, v)
    }

    fun getAudioSessionId(): Int = mediaPlayer.audioSessionId

    // === MediaPlayer Callbacks ===
    override fun onPrepared(mp: MediaPlayer) {
        isPrepared = true
        callback?.onTrackChanged(PlaylistManager.getCurrentTrack())
        callback?.onProgressUpdated(0, mp.duration)
        startProgressUpdater()
        play()
    }

    override fun onCompletion(mp: MediaPlayer) {
        callback?.onPlaybackStateChanged(false)
        PlaylistManager.next()
        PlaylistManager.getCurrentTrack()?.let { track ->
            loadTrack("audio/${track.fileName}")
        } ?: stopSelf()
    }

    override fun onError(mp: MediaPlayer?, what: Int, extra: Int): Boolean {
        Log.e("AudioPlayerService", "MediaPlayer error: $what, extra: $extra")
        callback?.onError("Ошибка воспроизведения ($what)")
        return true
    }

    private fun startProgressUpdater() {
        object : Runnable {
            override fun run() {
                try {
                    if (mediaPlayer.isPlaying) {
                        callback?.onProgressUpdated(mediaPlayer.currentPosition, mediaPlayer.duration)
                    }
                    if (mediaPlayer.isPlaying) {
                        handler.postDelayed(this, 200)
                    }
                } catch (e: IllegalStateException) {
                    // mediaPlayer released
                }
            }
        }.run()
    }

    private fun requestAudioFocus() {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val listener = AudioManager.OnAudioFocusChangeListener { focus ->
            when (focus) {
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> if (mediaPlayer.isPlaying) pause()
                AudioManager.AUDIOFOCUS_GAIN -> if (!mediaPlayer.isPlaying) play()
                AudioManager.AUDIOFOCUS_LOSS -> pause()
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setOnAudioFocusChangeListener(listener)
                .build()
            audioManager.requestAudioFocus(focusRequest!!)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    // === Service Lifecycle ===
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> play()
            ACTION_PAUSE -> pause()
            ACTION_NEXT -> {
                PlaylistManager.next()
                PlaylistManager.getCurrentTrack()?.let { loadTrack("audio/${it.fileName}") }
            }
            ACTION_PREV -> {
                PlaylistManager.prev()
                PlaylistManager.getCurrentTrack()?.let { loadTrack("audio/${it.fileName}") }
            }
            ACTION_SEEK -> intent?.getIntExtra(EXTRA_POSITION, 0)?.let { seekTo(it) }
            ACTION_SET_VOLUME -> intent?.getFloatExtra("volume", 0.7f)?.let { setVolume(it) }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = PlayerBinder()

    inner class PlayerBinder : Binder() {
        fun getService(): AudioPlayerService = this@AudioPlayerService
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let {
                    (getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocusRequest(it)
                }
            } else {
                @Suppress("DEPRECATION")
                (getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocus(null)
            }
            mediaPlayer.release()
        } catch (e: Exception) {
            Log.w("AudioPlayerService", "Cleanup error", e)
        }
        handler.removeCallbacksAndMessages(null)
        notificationManager.cancel(NOTIFICATION_ID)
    }
}