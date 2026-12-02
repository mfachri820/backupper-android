package io.github.mfachri820.backupper.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.data.MessageBus
import io.github.mfachri820.backupper.data.TrayRepository
import io.github.mfachri820.backupper.data.TraySummary
import io.github.mfachri820.backupper.data.UiMessage
import io.github.mfachri820.backupper.data.di.ApplicationScope
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** State for the app chrome: the global Tray bar and the snackbar host. */
@HiltViewModel
class ShellViewModel @Inject constructor(
    tray: TrayRepository,
    messageBus: MessageBus,
    @ApplicationScope private val appScope: CoroutineScope,
) : ViewModel() {
    val traySummary: StateFlow<TraySummary> =
        tray.observeSummary().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TraySummary(emptyList()))

    val messages: SharedFlow<UiMessage> = messageBus.messages

    /** Runs a snackbar action (e.g. Undo) in the app scope so navigation can't cancel it. */
    fun runAction(message: UiMessage) {
        val action = message.onAction ?: return
        appScope.launch { action() }
    }
}
