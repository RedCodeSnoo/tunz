package app.tunz.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class SleepState(
    /** Heure de fin (ms epoch), ou null. */
    val endsAt: Long? = null,
    /** Arrêt à la fin du morceau en cours. */
    val endOfTrack: Boolean = false,
) {
    val active: Boolean get() = endsAt != null || endOfTrack
}

/** Minuteur de sommeil, appliqué par le service de lecture (avec baisse progressive du volume). */
@Singleton
class SleepTimer @Inject constructor() {
    private val _state = MutableStateFlow(SleepState())
    val state: StateFlow<SleepState> = _state.asStateFlow()

    fun startMinutes(minutes: Int) {
        _state.value = SleepState(endsAt = System.currentTimeMillis() + minutes * 60_000L)
    }

    fun startEndOfTrack() {
        _state.value = SleepState(endOfTrack = true)
    }

    fun cancel() {
        _state.value = SleepState()
    }
}
