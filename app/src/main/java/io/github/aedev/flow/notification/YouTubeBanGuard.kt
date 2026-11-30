package io.github.aedev.flow.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.util.UnstableApi
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.data.wellbeing.YouTubeBanPolicy
import io.github.aedev.flow.data.wellbeing.YouTubeBanRuntime
import io.github.aedev.flow.data.wellbeing.YouTubeBanStore
import io.github.aedev.flow.di.ApplicationScope
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import io.github.aedev.flow.player.EnhancedPlayerManager
import io.github.aedev.flow.player.PictureInPictureHelper
import io.github.aedev.flow.player.shorts.ShortsPlayerPool
import io.github.aedev.flow.service.VideoPlayerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Watches the hidden quiet-window schedule and device clock, pausing any active online YouTube
 * long video, Short, or Music playback the moment the restricted window starts.
 */
@Singleton
@OptIn(UnstableApi::class)
class YouTubeBanGuard
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val store: YouTubeBanStore,
        @ApplicationScope private val scope: CoroutineScope,
        private val videoPlayer: Lazy<EnhancedPlayerManager>,
        private val shortsPlayers: Lazy<ShortsPlayerPool>,
        private val musicDownloads: Lazy<DownloadManager>,
    ) {
        private var installed = false

        fun install() {
            if (installed) return
            installed = true
            YouTubeBanRuntime.attach()
            registerTimeReceiver()
            observeForeground()

            scope.launch(Dispatchers.Main.immediate) {
                store.settings.distinctUntilChanged().collectLatest { settings ->
                    YouTubeBanRuntime.updateSettings(settings)
                    while (true) {
                        enforceIfBanned()
                        val waitMs = YouTubeBanPolicy.millisUntilNextTransition(settings, ZonedDateTime.now())
                        delay(minOf(waitMs + TRANSITION_SLACK_MS, MAX_RECHECK_MS))
                    }
                }
            }
        }

        private fun registerTimeReceiver() {
            val filter =
                IntentFilter().apply {
                    addAction(Intent.ACTION_TIME_CHANGED)
                    addAction(Intent.ACTION_TIMEZONE_CHANGED)
                    addAction(Intent.ACTION_DATE_CHANGED)
                }
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(
                        ctx: Context?,
                        intent: Intent?,
                    ) {
                        scope.launch(Dispatchers.Main.immediate) { enforceIfBanned() }
                    }
                }
            runCatching {
                ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            }
        }

        private fun observeForeground() {
            scope.launch(Dispatchers.Main.immediate) {
                ProcessLifecycleOwner.get().lifecycle.addObserver(
                    object : DefaultLifecycleObserver {
                        override fun onStart(owner: LifecycleOwner) {
                            scope.launch(Dispatchers.Main.immediate) { enforceIfBanned() }
                        }
                    },
                )
            }
        }

        private suspend fun enforceIfBanned() {
            if (!YouTubeBanRuntime.isBannedNow()) return

            val message = context.getString(R.string.error_youtube_banned)

            val videoState = videoPlayer.get().playerState.value
            val videoId = videoState.currentVideoId
            val videoActive = videoState.isPlaying || videoState.playWhenReady || videoState.isBuffering
            if (videoId != null && !videoPlayer.get().isCurrentPlaybackLocalOrOffline()) {
                if (videoActive) {
                    videoPlayer.get().pauseForYouTubeBan(message)
                    if (PictureInPictureHelper.isPopupActive) {
                        runCatching {
                            context.startService(
                                Intent(context, VideoPlayerService::class.java).setAction(VideoPlayerService.ACTION_HIDE_POPUP),
                            )
                        }
                        YouTubeBanRuntime.emitWarning(message)
                    }
                }
            }

            if (shortsPlayers.get().anyPlaying.value || shortsPlayers.get().currentVideoId.value != null) {
                shortsPlayers.get().pauseAll()
            }

            val musicTrack = EnhancedMusicPlayerManager.currentTrack.value
            val musicState = EnhancedMusicPlayerManager.playerState.value
            val musicActive = musicState.isPlaying || musicState.playWhenReady || musicState.isBuffering
            if (musicTrack != null && musicActive && !LocalMediaIds.isLocal(musicTrack.videoId)) {
                val offline =
                    EnhancedMusicPlayerManager.isTrackKnownOffline(musicTrack.videoId) ||
                        musicDownloads.get().isCachedForOffline(musicTrack.videoId) ||
                        musicDownloads.get().isDownloaded(musicTrack.videoId)
                if (!offline && YouTubeBanRuntime.isBannedNow()) {
                    EnhancedMusicPlayerManager.pause()
                    EnhancedMusicPlayerManager.showPlaybackWarning(message)
                }
            }
        }

        private companion object {
            const val TRANSITION_SLACK_MS = 500L
            const val MAX_RECHECK_MS = 60_000L
        }
    }
