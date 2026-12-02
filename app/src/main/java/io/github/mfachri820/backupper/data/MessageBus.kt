package io.github.mfachri820.backupper.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** A one-off message for the app-wide snackbar, optionally with an action such as Undo. */
data class UiMessage(
    val text: String,
    val actionLabel: String? = null,
    val durationMs: Long = 4_000,
    val onAction: (suspend () -> Unit)? = null,
)

/** App-wide one-off events (brief: Undo snackbar after Apply). */
@Singleton
class MessageBus @Inject constructor() {
    private val _messages = MutableSharedFlow<UiMessage>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val messages: SharedFlow<UiMessage> = _messages.asSharedFlow()

    fun post(message: UiMessage) {
        _messages.tryEmit(message)
    }
}
