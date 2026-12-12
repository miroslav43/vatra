package ro.vatra.core.queue

import android.content.Context
import ro.vatra.core.db.OutboxItem
import ro.vatra.core.db.VatraDb
import ro.vatra.core.model.HelpKind
import ro.vatra.core.model.REQUEST_ID_PATTERN
import ro.vatra.core.model.Situation
import ro.vatra.core.model.isValidRequestId
import java.util.UUID

/**
 * Coada locală pentru „Ajutor acum” și „Cere ajutor” (F4). STUB din WP-00b; implementarea în WP-C1.
 *
 * Contract: pune cererea în Room (OutboxItem, PENDING) și întoarce imediat `requestId`; trimiterea o face
 * un worker WorkManager când există rețea (`POST /companion/help`, idempotent prin request_id).
 * Același requestId pus de două ori rămâne o singură cerere.
 */
object HelpQueue {

    /**
     * @return requestId-ul cererii (cel primit sau unul nou, UUID).
     * @throws IllegalArgumentException dacă requestId nu respectă REQUEST_ID_PATTERN sau dacă
     *   HELP_REQUEST vine fără situation.
     */
    suspend fun enqueue(
        context: Context,
        kind: HelpKind,
        situation: Situation? = null,
        requestId: String = UUID.randomUUID().toString(),
    ): String {
        require(isValidRequestId(requestId)) { "request_id nu respectă $REQUEST_ID_PATTERN" }
        require(kind != HelpKind.HELP_REQUEST || situation != null) { "HELP_REQUEST cere o situație" }
        VatraDb.get(context).outbox().insert(OutboxItem(requestId = requestId, kind = kind, situation = situation))
        // TODO(WP-C1): programează HelpSendWorker (WorkManager, constrângere CONNECTED, unic pe requestId).
        return requestId
    }
}
