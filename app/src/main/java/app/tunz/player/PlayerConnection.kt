package app.tunz.player

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.tunz.data.settings.SettingsRepository
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

data class QueueEntry(val index: Int, val item: Playable)

data class PlayerUiState(
    val current: Playable? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queue: List<QueueEntry> = emptyList(),
    val currentIndex: Int = -1,
    val hasNext: Boolean = false,
    val speed: Float = 1f,
)

data class Progress(val positionMs: Long = 0, val durationMs: Long = 0, val bufferedMs: Long = 0)

/** Pont entre l'interface et le service de lecture (MediaController). */
@Singleton
class PlayerConnection @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    val sleepTimer: SleepTimer,
    private val registry: PlayableRegistry,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private var connecting = false
    private val pending = mutableListOf<(MediaController) -> Unit>()

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress.asStateFlow()

    fun connect() {
        if (controller != null || connecting) return
        connecting = true
        scope.launch {
            try {
                val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
                val c = MediaController.Builder(context, token).buildAsync().await()
                controller = c
                c.addListener(listener)
                refresh()
                pending.toList().forEach { it(c) }
                pending.clear()
                launch { pollProgress() }
            } catch (t: Throwable) {
                android.util.Log.e("TunzPlayer", "Connexion au lecteur impossible", t)
            } finally {
                connecting = false
            }
        }
    }

    private fun withController(action: (MediaController) -> Unit) {
        val c = controller
        if (c != null) action(c) else {
            pending += action
            connect()
        }
    }

    private suspend fun pollProgress() {
        while (true) {
            controller?.let { c ->
                _progress.value = Progress(
                    positionMs = c.currentPosition.coerceAtLeast(0),
                    durationMs = c.duration.takeIf { it > 0 } ?: ((_state.value.current?.durationSec ?: 0) * 1000),
                    bufferedMs = c.bufferedPosition.coerceAtLeast(0),
                )
            }
            delay(if (_state.value.isPlaying) 250 else 1000)
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            refresh()
        }
    }

    private fun refresh() {
        val c = controller ?: return
        val items = (0 until c.mediaItemCount).map { QueueEntry(it, Playable.from(c.getMediaItemAt(it))) }
        _state.value = PlayerUiState(
            current = c.currentMediaItem?.let { Playable.from(it) },
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            shuffle = c.shuffleModeEnabled,
            repeatMode = c.repeatMode,
            queue = items,
            currentIndex = c.currentMediaItemIndex,
            hasNext = c.hasNextMediaItem(),
            speed = c.playbackParameters.speed,
        )
    }

    // ---------- Commandes ----------

    /** Lance une liste : l'élément choisi joue, la suite devient la file d'attente. */
    fun play(items: List<Playable>, startIndex: Int = 0, shuffle: Boolean? = null) {
        if (items.isEmpty()) return
        withController { c ->
            if (shuffle != null) c.shuffleModeEnabled = shuffle
            val start = if (shuffle == true) items.indices.random() else startIndex.coerceIn(0, items.lastIndex)
            registry.register(items)
            c.setMediaItems(items.map { it.toMediaItem() }, start, 0)
            c.prepare()
            c.play()
        }
    }

    fun playNext(items: List<Playable>) = withController { c ->
        if (c.mediaItemCount == 0) {
            play(items)
            return@withController
        }
        registry.register(items)
        c.addMediaItems((c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount), items.map { it.toMediaItem() })
    }

    fun addToQueue(items: List<Playable>) = withController { c ->
        if (c.mediaItemCount == 0) {
            play(items)
            return@withController
        }
        registry.register(items)
        c.addMediaItems(items.map { it.toMediaItem() })
    }

    fun togglePlay() = withController { c ->
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekTo(c.currentMediaItemIndex, 0)
            c.play()
        }
    }

    fun next() = withController { c -> if (c.hasNextMediaItem()) c.seekToNextMediaItem() else if (c.repeatMode == Player.REPEAT_MODE_ALL) c.seekTo(0, 0) }

    /** Revient au début du morceau s'il joue depuis plus de 3 s, sinon morceau précédent. */
    fun previous() = withController { c ->
        if (c.currentPosition > 3000 || !c.hasPreviousMediaItem()) c.seekTo(0) else c.seekToPreviousMediaItem()
    }

    fun seekTo(ms: Long) = withController { it.seekTo(ms) }

    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    /** Désactivée → Répéter tout → Répéter un morceau → Désactivée. */
    fun cycleRepeat() = withController { c ->
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun skipTo(index: Int) = withController { c ->
        if (index in 0 until c.mediaItemCount) {
            c.seekTo(index, 0)
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    fun moveItem(from: Int, to: Int) = withController { c ->
        if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount) c.moveMediaItem(from, to)
    }

    fun removeAt(index: Int) = withController { c -> if (index in 0 until c.mediaItemCount) c.removeMediaItem(index) }

    fun clearQueue() = withController { c ->
        c.stop()
        c.clearMediaItems()
    }

    fun setSpeed(speed: Float) {
        withController { it.setPlaybackSpeed(speed) }
        scope.launch { settings.setPlaybackSpeed(speed) }
    }

    /** Met à jour titre/artiste dans la file après un renommage, sans couper la lecture. */
    fun updateMetadata(updated: Playable) = withController { c ->
        for (i in 0 until c.mediaItemCount) {
            val item = c.getMediaItemAt(i)
            if (item.mediaId == updated.videoId) {
                val old = registry.get(item.mediaId) ?: Playable.from(item)
                val new = old.copy(title = updated.title, artist = updated.artist)
                registry.register(listOf(new))
                c.replaceMediaItem(i, new.toMediaItem())
            }
        }
    }

    /** Remplace un morceau en ligne par sa version téléchargée (si ce n'est pas celui en cours). */
    fun swapToLocal(local: Playable) = withController { c ->
        for (i in 0 until c.mediaItemCount) {
            if (i == c.currentMediaItemIndex) continue
            val item = c.getMediaItemAt(i)
            if (item.mediaId == local.videoId && !Playable.from(item).isLocal) {
                registry.register(listOf(local))
                c.replaceMediaItem(i, local.toMediaItem())
            }
        }
    }

    fun currentQueue(): List<Playable> = _state.value.queue.map { it.item }
}
