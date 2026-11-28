package app.tunz.core

import android.content.IntentSender
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

data class UiMessage(
    val text: String,
    val actionLabel: String? = null,
    val action: (() -> Unit)? = null,
)

/** Bus global de messages (snackbars) affichés par l'écran principal. */
@Singleton
class Messenger @Inject constructor() {
    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val messages: SharedFlow<UiMessage> = _messages.asSharedFlow()

    fun show(text: String) {
        _messages.tryEmit(UiMessage(text))
    }

    fun show(text: String, actionLabel: String, action: () -> Unit) {
        _messages.tryEmit(UiMessage(text, actionLabel, action))
    }

    fun error(t: Throwable) = show(ErrorMessages.from(t))
}

/**
 * Permet à la couche données de demander à l'utilisateur l'autorisation de modifier
 * ou supprimer un fichier qui n'appartient pas à l'app (ex. après une réinstallation).
 */
@Singleton
class AccessRequester @Inject constructor() {
    data class Request(val sender: IntentSender, val result: CompletableDeferred<Boolean>)

    private val _requests = MutableSharedFlow<Request>(extraBufferCapacity = 4)
    val requests: SharedFlow<Request> = _requests.asSharedFlow()

    suspend fun request(sender: IntentSender): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        if (!_requests.tryEmit(Request(sender, deferred))) return false
        return deferred.await()
    }
}
