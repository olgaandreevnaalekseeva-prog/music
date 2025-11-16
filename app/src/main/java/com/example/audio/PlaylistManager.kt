package com.example.audio


data class Track(
    val title: String,
    val resourceId: Int,
    val durationMs: Long = 0L
)

object PlaylistManager {
    private val defaultTracks = listOf(
        Track("track1", R.raw.track1),
        Track("track2", R.raw.track2),
        Track("track3", R.raw.track3),
        Track("track4", R.raw.track4),
        Track("track5", R.raw.track5)
    )

    var currentPlaylist: MutableList<Track> = defaultTracks.toMutableList()
    var currentIndex = 0

    fun getCurrentTrack(): Track? = currentPlaylist.getOrNull(currentIndex)
    fun next() { currentIndex = (currentIndex + 1) % currentPlaylist.size }
    fun prev() {
        currentIndex = if (currentIndex == 0) currentPlaylist.lastIndex else currentIndex - 1
    }
    fun shuffle() {
        currentPlaylist.shuffle()
        currentIndex = 0
    }
}