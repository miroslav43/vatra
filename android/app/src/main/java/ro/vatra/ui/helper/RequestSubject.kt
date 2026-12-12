package ro.vatra.ui.helper

import android.util.Log
import ro.vatra.core.Session
import ro.vatra.core.model.PersonRef
import ro.vatra.core.net.Net
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall

private const val TAG = "VatraRequest"

/**
 * Persoana sprijinită dintr-un incident, ca să-i găsim numărul salvat local.
 *
 * `IncidentOut` nu are `subject_id` (doar `subject_name`), deci:
 *  1. potrivire unică după nume printre Session.supported();
 *  2. altfel, `subject_id` din `GET /inbox`, pentru acest incident;
 *  3. altfel, dacă omul sprijină o singură persoană, aceea.
 * TODO(contract): `subject_id` în IncidentOut ar face pasul 2 inutil (notat în WP-C1).
 */
suspend fun resolveSubject(incidentId: String, subjectName: String): PersonRef? {
    val supported = Session.supported()
    supported.singleOrNull { it.displayName == subjectName }?.let { return it }

    val fromInbox = when (val result = uiCall(TAG, "inbox pentru subiect") { Net.api().inbox() }) {
        is UiResult.Ok -> result.value.firstOrNull { it.incidentId == incidentId }
        is UiResult.Error -> null
    }
    if (fromInbox != null) {
        return supported.firstOrNull { it.id == fromInbox.subjectId }
            ?: PersonRef(id = fromInbox.subjectId, displayName = fromInbox.subjectName)
    }
    val single = supported.singleOrNull()
    if (single == null) Log.w(TAG, "Nu pot afla persoana pentru incidentul $incidentId")
    return single
}
