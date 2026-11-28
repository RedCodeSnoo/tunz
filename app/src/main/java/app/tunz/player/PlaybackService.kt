package app.tunz.player

import android.app.PendingIntent
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.tunz.MainActivity
import app.tunz.R
import app.tunz.core.ErrorMessages
import app.tunz.core.Messenger
import app.tunz.data.library.TrackRepository
import app.tunz.data.settings.SettingsRepository
import app.tunz.data.sponsorblock.SkipSegment
import app.tunz.data.sponsorblock.SponsorBlockRepository
import app.tunz.data.youtube.StreamResolver
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.IOException
import javax.inject.Inject

@OptIn(UnstableApi::class)
@AndroidEntryPoint
class PlaybackService : MediaSessionService() {

    @Inject lateinit var resolver: StreamResolver
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var queueStore: QueueStore
    @Inject lateinit var tracks: TrackRepository
    @Inject lateinit var sleepTimer: SleepTimer
    @Inject lateinit var sponsorBlock: SponsorBlockRepository
    @Inject lateinit var messenger: Messenger
    @Inject lateinit var okHttp: OkHttpClient
    @Inject lateinit var effects: AudioEffects
    @Inject lateinit var registry: PlayableRegistry

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null

    private var segments: List<SkipSegment> = emptyList()
    private val retried = mutableSetOf<String>()
    private var sponsorBlockEnabled = false
    private var resumeOnHeadset = false
    private var fadedBySleep = false
    private var restored = false
    private var deviceCallbackPrimed = false

    override fun onCreate() {
        super.onCreate()
        val dataSourceFactory = ResolvingDataSource.Factory(
            DefaultDataSource.Factory(this, OkHttpDataSource.Factory(okHttp)),
        ) { spec ->
            val id = StreamResolver.videoIdOf(spec.uri) ?: return@Factory spec
            val stream = try {
                resolver.resolveBlocking(id)
            } catch (e: Exception) {
                throw IOException(ErrorMessages.from(e), e)
            }
            spec.buildUpon()
                .setUri(stream.url)
                .setHttpRequestHeaders(spec.httpRequestHeaders + stream.headers)
                .build()
        }

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true, // appels, notifications (baisse du volume), autres apps
            )
            .setHandleAudioBecomingNoisy(true) // pause quand on débranche les écouteurs
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(listener)

        val sessionIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(sessionIntent)
            .setCallback(SessionCallback())
            .build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().also { it.setSmallIcon(R.drawable.ic_notification) }
        )

        scope.launch { restoreState() }
        scope.launch { tick() }
        scope.launch {
            settings.settings.collect { s ->
                sponsorBlockEnabled = s.sponsorBlock
                resumeOnHeadset = s.resumeOnHeadset
                if (player.playbackParameters.speed != s.playbackSpeed) player.setPlaybackSpeed(s.playbackSpeed)
                effects.apply(player.audioSessionId, s)
            }
        }
        getSystemService(AudioManager::class.java)?.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    private suspend fun restoreState() {
        val s = settings.current()
        player.shuffleModeEnabled = s.shuffle
        player.repeatMode = s.repeatMode
        player.setPlaybackSpeed(s.playbackSpeed)
        if (player.mediaItemCount == 0) {
            val saved = withContext(Dispatchers.IO) { queueStore.load() }
            if (saved != null && player.mediaItemCount == 0) {
                registry.register(saved.items)
                player.setMediaItems(saved.items.map { it.toMediaItem() }, saved.index.coerceIn(0, saved.items.lastIndex), saved.positionMs)
                // Préparation sans lecture : les morceaux locaux sont prêts immédiatement
                if (saved.items.getOrNull(saved.index)?.isLocal == true) player.prepare()
            }
        }
        restored = true
    }

    private fun saveState(sync: Boolean = false) {
        if (!restored) return
        val items = (0 until player.mediaItemCount).map { Playable.from(player.getMediaItemAt(it)) }
        val queue = SavedQueue(items, player.currentMediaItemIndex.coerceAtLeast(0), player.currentPosition.coerceAtLeast(0))
        if (sync) queueStore.save(queue) else scope.launch(Dispatchers.IO) { queueStore.save(queue) }
    }

    /** Boucle de fond : SponsorBlock, minuteur de sommeil, sauvegarde de la position. */
    private suspend fun tick() {
        var counter = 0
        while (scope.isActive) {
            delay(500)
            counter++
            if (player.isPlaying) {
                handleSponsorBlock()
                if (counter % 20 == 0) saveState()
            }
            handleSleepTimer()
        }
    }

    private fun handleSponsorBlock() {
        if (!sponsorBlockEnabled || segments.isEmpty()) return
        val pos = player.currentPosition
        val seg = segments.firstOrNull { pos >= it.startMs && pos < it.endMs - 500 } ?: return
        val duration = player.duration
        if (duration != C.TIME_UNSET && seg.endMs >= duration - 1000) {
            if (player.hasNextMediaItem()) player.seekToNextMediaItem() else player.seekTo(duration)
        } else {
            player.seekTo(seg.endMs)
        }
        messenger.show("SponsorBlock : passage sauté")
    }

    private fun handleSleepTimer() {
        val state = sleepTimer.state.value
        if (!state.active) {
            if (fadedBySleep) {
                player.volume = 1f
                fadedBySleep = false
            }
            if (player.pauseAtEndOfMediaItems) player.pauseAtEndOfMediaItems = false
            return
        }
        val remaining: Long = when {
            state.endsAt != null -> state.endsAt - System.currentTimeMillis()
            else -> {
                player.pauseAtEndOfMediaItems = true
                val d = player.duration
                if (d == C.TIME_UNSET) Long.MAX_VALUE else d - player.currentPosition
            }
        }
        if (state.endsAt != null && remaining <= 0) {
            player.pause()
            player.volume = 1f
            fadedBySleep = false
            sleepTimer.cancel()
            return
        }
        if (remaining < FADE_MS && player.isPlaying) {
            player.volume = (remaining.toFloat() / FADE_MS).coerceIn(0.05f, 1f)
            fadedBySleep = true
        } else if (fadedBySleep && remaining >= FADE_MS) {
            player.volume = 1f
            fadedBySleep = false
        }
    }

    private fun isRemote(item: MediaItem?): Boolean =
        StreamResolver.videoIdOf(item?.localConfiguration?.uri ?: item?.requestMetadata?.mediaUri) != null

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            segments = emptyList()
            if (mediaItem == null) return
            Log.d(TAG, "Transition: ${mediaItem.mediaId} « ${mediaItem.mediaMetadata.title} » (${mediaItem.localConfiguration?.uri})")
            val id = mediaItem.mediaId
            if (!isRemote(mediaItem)) {
                scope.launch(Dispatchers.IO) { runCatching { tracks.incrementPlayCount(id) } }
            } else if (sponsorBlockEnabled) {
                scope.launch {
                    val segs = sponsorBlock.segments(id)
                    if (player.currentMediaItem?.mediaId == id) segments = segs
                }
            }
            saveState()
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) saveState()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            scope.launch { settings.setShuffle(shuffleModeEnabled) }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            scope.launch { settings.setRepeatMode(repeatMode) }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) saveState()
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            scope.launch { effects.apply(audioSessionId, settings.current()) }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && sleepTimer.state.value.endOfTrack) {
                sleepTimer.cancel()
                player.pauseAtEndOfMediaItems = false
                player.volume = 1f
                fadedBySleep = false
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) player.currentMediaItem?.mediaId?.let { retried.remove(it) }
        }

        override fun onPlayerError(error: PlaybackException) {
            val item = player.currentMediaItem
            val id = item?.mediaId
            Log.w(TAG, "Erreur de lecture ($id)", error)
            val httpCode = (findCause<HttpDataSource.InvalidResponseCodeException>(error))?.responseCode
            if (id != null && isRemote(item) && id !in retried &&
                (httpCode in listOf(403, 404, 410) || error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
            ) {
                // Lien de streaming expiré : on en récupère un nouveau et on reprend au même endroit
                retried += id
                resolver.invalidate(id)
                player.prepare()
                player.play()
                return
            }
            val networkIssue = error.errorCode in listOf(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            )
            val message = when {
                networkIssue -> "Pas de connexion : impossible de lire ce morceau en ligne."
                error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "Fichier introuvable : il a peut-être été supprimé."
                else -> ErrorMessages.from(error.cause ?: error)
            }
            messenger.show(message)
            if (!networkIssue && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
            }
        }
    }

    private inline fun <reified T : Throwable> findCause(t: Throwable): T? {
        var c: Throwable? = t
        while (c != null) {
            if (c is T) return c
            c = c.cause
        }
        return null
    }

    /** Reprise auto quand on branche des écouteurs (option). */
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            if (!deviceCallbackPrimed) {
                deviceCallbackPrimed = true // premier appel = appareils déjà présents
                return
            }
            val headset = addedDevices.any {
                it.isSink && it.type in setOf(
                    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_HEADSET,
                )
            }
            if (headset && resumeOnHeadset && player.mediaItemCount > 0 && !player.isPlaying) {
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                player.play()
            }
        }
    }

    private fun resolveItem(item: MediaItem): MediaItem =
        (registry.get(item.mediaId) ?: registry.byUri((item.requestMetadata.mediaUri ?: item.localConfiguration?.uri)?.toString()))
            ?.toMediaItem() ?: run {
            val uri = item.localConfiguration?.uri ?: item.requestMetadata.mediaUri ?: StreamResolver.streamUri(item.mediaId)
            item.buildUpon().setUri(uri).build()
        }

    private inner class SessionCallback : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            // Les MediaItems reçus d'un contrôleur perdent leur URI : on la reconstruit
            val resolved = mediaItems.map { resolveItem(it) }.toMutableList()
            return Futures.immediateFuture(resolved)
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(mediaItems.map { resolveItem(it) }, startIndex, startPositionMs)
            )
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val saved = runBlocking(Dispatchers.IO) { queueStore.load() }
            return if (saved != null) {
                Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(saved.items.map { it.toMediaItem() }, saved.index, saved.positionMs)
                )
            } else {
                Futures.immediateFailedFuture(UnsupportedOperationException("Aucune file à reprendre"))
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        saveState()
        if (!player.playWhenReady || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        saveState(sync = true)
        getSystemService(AudioManager::class.java)?.unregisterAudioDeviceCallback(deviceCallback)
        effects.release()
        session?.run {
            player.release()
            release()
        }
        session = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "TunzPlayer"
        private const val FADE_MS = 15_000L
    }
}
