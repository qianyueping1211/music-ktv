package com.musicktv.tv.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.musicktv.tv.model.Song
import kotlin.math.abs

@OptIn(UnstableApi::class)
class KtvPlayerEngine(
    context: Context,
    private val onEnded: () -> Unit
) {
    private val vocalCanceller = VocalCancelAudioProcessor()

    val primaryPlayer: ExoPlayer = run {
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                ctx: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(ctx)
                    .setAudioProcessors(arrayOf(vocalCanceller))
                    .build()
            }
        }
        ExoPlayer.Builder(context, renderersFactory).build()
    }
    private val vocalPlayer: ExoPlayer = ExoPlayer.Builder(context).build()

    private var usingDualAudioStems = false
    private var currentSongId: String? = null
    private var desiredTrack = 0
    private var currentSongIsDualMv = false
    private var masterVolume: Float = 0.85f
    private var vocalVolume: Float = 1.0f

    init {
        primaryPlayer.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                if (currentSongIsDualMv) selectVideoAudioTrack(desiredTrack)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    onEnded()
                }
            }
        })
    }

    fun loadSong(baseUrl: String, song: Song, playWhenReady: Boolean) {
        currentSongId = song.id
        currentSongIsDualMv = song.mediaType == "video" && song.dualTrackMv
        usingDualAudioStems = song.mediaType == "audio" && song.hasStems

        primaryPlayer.stop()
        vocalPlayer.stop()
        primaryPlayer.clearMediaItems()
        vocalPlayer.clearMediaItems()

        if (usingDualAudioStems) {
            primaryPlayer.setMediaItem(MediaItem.fromUri("$baseUrl/api/media/${song.id}/instrumental"))
            vocalPlayer.setMediaItem(MediaItem.fromUri("$baseUrl/api/media/${song.id}/vocals"))
            primaryPlayer.prepare()
            vocalPlayer.prepare()
            primaryPlayer.playWhenReady = playWhenReady
            vocalPlayer.playWhenReady = playWhenReady
        } else {
            primaryPlayer.setMediaItem(MediaItem.fromUri("$baseUrl/api/media/${song.id}"))
            primaryPlayer.prepare()
            primaryPlayer.playWhenReady = playWhenReady
        }
        applyVolumes()
    }

    fun clear() {
        currentSongId = null
        usingDualAudioStems = false
        primaryPlayer.stop()
        vocalPlayer.stop()
        primaryPlayer.clearMediaItems()
        vocalPlayer.clearMediaItems()
    }

    fun setPlaying(play: Boolean) {
        primaryPlayer.playWhenReady = play
        if (usingDualAudioStems) {
            vocalPlayer.playWhenReady = play
            if (play) syncVocalDrift()
        }
    }

    fun seekTo(posMs: Long) {
        primaryPlayer.seekTo(posMs)
        if (usingDualAudioStems) {
            vocalPlayer.seekTo(posMs)
        }
    }

    fun applyAudioMix(audioMode: String, vocalVol: Float, masterVol: Float) {
        this.vocalVolume = vocalVol.coerceIn(0f, 1f)
        this.masterVolume = masterVol.coerceIn(0f, 1f)
        applyVolumes()

        if (currentSongIsDualMv) {
            desiredTrack = if (audioMode == "accompaniment") 1 else 0
            selectVideoAudioTrack(desiredTrack)
        }
    }

    private fun applyVolumes() {
        primaryPlayer.volume = masterVolume
        if (usingDualAudioStems) {
            vocalCanceller.vocalMix = 1.0f
            vocalPlayer.volume = masterVolume * vocalVolume
        } else if (!currentSongIsDualMv) {
            // Instant real-time vocal reduction fallback for unseparated MP3s
            vocalCanceller.vocalMix = vocalVolume
        } else {
            vocalCanceller.vocalMix = 1.0f
        }
    }

    private fun selectVideoAudioTrack(trackIndex: Int) {
        val groups = primaryPlayer.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val tracks = groups.flatMap { group -> (0 until group.length).map { group to it } }
        if (tracks.size <= 1) return
        val (target, index) = tracks.getOrNull(trackIndex) ?: return
        if (target.isTrackSelected(index)) return
        val params = primaryPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .addOverride(TrackSelectionOverride(target.mediaTrackGroup, index))
            .build()
        primaryPlayer.trackSelectionParameters = params
    }

    fun syncVocalDrift() {
        if (!usingDualAudioStems) return
        val diff = abs(primaryPlayer.currentPosition - vocalPlayer.currentPosition)
        if (diff > 45L && primaryPlayer.isPlaying) {
            vocalPlayer.seekTo(primaryPlayer.currentPosition)
        }
    }

    val currentPositionMs: Long get() = primaryPlayer.currentPosition.coerceAtLeast(0L)
    val durationMs: Long get() = primaryPlayer.duration.coerceAtLeast(0L)
    val isActuallyPlaying: Boolean get() = primaryPlayer.isPlaying

    fun release() {
        primaryPlayer.release()
        vocalPlayer.release()
    }
}
