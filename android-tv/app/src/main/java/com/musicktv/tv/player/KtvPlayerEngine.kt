package com.musicktv.tv.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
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
import kotlin.math.pow

@OptIn(UnstableApi::class)
class KtvPlayerEngine(
    context: Context,
    private val onEnded: () -> Unit,
    private val onError: (String) -> Unit = {}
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
    private var currentSongIsVideo = false
    private var detectedMultiAudioTracks = false
    val hasMultipleAudioTracks: Boolean get() = detectedMultiAudioTracks
    private var audioMode: String = "original"
    private var channelMode: String = "auto"
    private var pitchSemitones: Int = 0
    private var masterVolume: Float = 0.85f
    private var vocalVolume: Float = 1.0f

    init {
        primaryPlayer.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                val audioCount = countAudioTracks(tracks)
                detectedMultiAudioTracks = currentSongIsVideo && audioCount >= 2
                if (detectedMultiAudioTracks) {
                    applyVideoTrackSelection()
                }
                applyAudioProcessorState()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && usingDualAudioStems) {
                    vocalPlayer.seekTo(primaryPlayer.currentPosition)
                }
                if (playbackState == Player.STATE_ENDED) {
                    onEnded()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                onError(error.localizedMessage ?: "媒体解码失败 (${error.errorCodeName})")
            }
        })
        vocalPlayer.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (currentSongIsVideo && usingDualAudioStems) {
                    usingDualAudioStems = false
                    applyAudioProcessorState()
                } else {
                    onError(error.localizedMessage ?: "分轨音频播放失败")
                }
            }
        })
    }

    fun loadSong(baseUrl: String, song: Song, playWhenReady: Boolean) {
        currentSongId = song.id
        currentSongIsVideo = song.mediaType == "video"
        detectedMultiAudioTracks = currentSongIsVideo && song.dualTrackMv
        usingDualAudioStems = song.hasStems && !detectedMultiAudioTracks

        primaryPlayer.stop()
        vocalPlayer.stop()
        primaryPlayer.clearMediaItems()
        vocalPlayer.clearMediaItems()

        // Clear any leftover audio track override from the previous video
        primaryPlayer.trackSelectionParameters = primaryPlayer.trackSelectionParameters
            .buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .build()

        if (usingDualAudioStems) {
            val media = "$baseUrl/api/media/${song.id}"
            primaryPlayer.setMediaItem(MediaItem.fromUri(if (currentSongIsVideo) media else "$media/instrumental"))
            vocalPlayer.setMediaItem(MediaItem.fromUri(if (currentSongIsVideo) "$media/instrumental" else "$media/vocals"))
            primaryPlayer.prepare()
            vocalPlayer.prepare()
            primaryPlayer.playWhenReady = playWhenReady
            vocalPlayer.playWhenReady = playWhenReady
        } else {
            primaryPlayer.setMediaItem(MediaItem.fromUri("$baseUrl/api/media/${song.id}"))
            primaryPlayer.prepare()
            primaryPlayer.playWhenReady = playWhenReady
        }
        applyPitch()
        applyAudioProcessorState()
    }

    fun clear() {
        currentSongId = null
        currentSongIsVideo = false
        detectedMultiAudioTracks = false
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

    fun applyAudioMix(
        audioMode: String,
        channelMode: String,
        pitchSemitones: Int,
        vocalVol: Float,
        masterVol: Float
    ) {
        this.audioMode = audioMode
        this.channelMode = channelMode
        this.pitchSemitones = pitchSemitones.coerceIn(-4, 4)
        this.vocalVolume = vocalVol.coerceIn(0f, 1f)
        this.masterVolume = masterVol.coerceIn(0f, 1f)

        applyPitch()
        applyAudioProcessorState()
        if (detectedMultiAudioTracks) {
            applyVideoTrackSelection()
        }
    }

    private fun applyPitch() {
        val ratio = 2.0.pow(pitchSemitones.toDouble() / 12.0).toFloat()
        val params = PlaybackParameters(1.0f, ratio)
        primaryPlayer.playbackParameters = params
        if (usingDualAudioStems) {
            vocalPlayer.playbackParameters = params
        }
    }

    private fun applyAudioProcessorState() {
        primaryPlayer.volume = masterVolume
        vocalCanceller.channelMode = if (channelMode == "left" || channelMode == "right") channelMode else "auto"

        if (usingDualAudioStems) {
            vocalCanceller.vocalMix = 1.0f
            if (currentSongIsVideo) {
                // Keep the video running and crossfade its original mix with the separated backing track.
                primaryPlayer.volume = masterVolume * vocalVolume
                vocalPlayer.volume = masterVolume * (1f - vocalVolume)
            } else {
                vocalPlayer.volume = masterVolume * vocalVolume
            }
        } else if (detectedMultiAudioTracks) {
            vocalCanceller.vocalMix = 1.0f
        } else {
            // Instant real-time vocal reduction fallback for unseparated MP3s / single-track MVs
            vocalCanceller.vocalMix = vocalVolume
        }
    }

    private fun applyVideoTrackSelection() {
        val wantAccomp = audioMode == "accompaniment"
        val swapped = channelMode == "swap_track"
        val desiredIndex = if (wantAccomp xor swapped) 1 else 0
        selectVideoAudioTrack(desiredIndex)
    }

    private fun countAudioTracks(tracks: Tracks): Int {
        return tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.sumOf { it.length }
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
        if (diff > 35L && primaryPlayer.isPlaying) {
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
