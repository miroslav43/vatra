package ro.vatra.core.push

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Semnal în proces: „a venit o notificare, reîmprospătează inbox-ul acum”. Îl emite
 * VatraMessagingService; îl ascultă HelperInboxScreen (pe lângă polling-ul la 3 s).
 * Nu poartă date: doar faptul că trebuie citit din nou serverul.
 */
object InboxEvents {
    private val events = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    val refresh: SharedFlow<Unit> = events.asSharedFlow()

    fun requestRefresh() {
        events.tryEmit(Unit)
    }
}
