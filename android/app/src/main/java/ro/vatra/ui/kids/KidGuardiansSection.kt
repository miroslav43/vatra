package ro.vatra.ui.kids

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ro.vatra.core.model.GuardianAdd
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.PersonRef
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle

internal object KidGuardianTexts {

    const val NOTE =
        "Doar tutorii văd zona copilului și răspund la cereri. Un adult propus devine tutore abia după ce citește " +
            "acordul și acceptă el singur; până atunci nu vede nimic."

    const val WAITING = "Așteaptă răspunsul"

    const val WITHDRAWN = "Am retras propunerea."

    fun offered(name: String): String = "I-am trimis propunerea către $name. Devine tutore când o acceptă."
}

/**
 * Tutorii copilului: cei care au acceptat, cei propuși („așteaptă răspunsul”, cu „Retrage propunerea”) și adulții
 * care pot fi propuși. [onLeave] iese din ecranul copilului când tutorele se scoate pe el însuși.
 */
@Composable
internal fun GuardiansSection(
    kid: KidOut,
    myId: String?,
    adults: List<PersonRef>,
    actions: KidActions,
    onLeave: () -> Unit,
) {
    var toRemove by remember { mutableStateOf<PersonRef?>(null) }

    toRemove?.let { person ->
        val self = person.id == myId
        ConfirmDialog(
            title = if (self) "Nu mai vrei să fii tutore?" else "Scoți pe ${person.displayName} dintre tutori?",
            text = if (self) {
                "Nu vei mai vedea nimic din zona copilului."
            } else {
                "Nu va mai vedea nimic din zona copilului."
            },
            confirm = if (self) "Da, ies" else "Scoate",
            onConfirm = {
                actions.run("Am scos tutorele.", {
                    kidCall("scoaterea tutorelui") { removeGuardian(kid.id, person.id) }
                }) {
                    if (self) onLeave()
                }
            },
            onDismiss = { toRemove = null },
            destructive = true,
        )
    }

    SectionTitle("Tutorii")
    GroupedList {
        kid.guardians.forEachIndexed { index, person ->
            if (index > 0) RowDivider()
            ListRow(
                title = if (person.id == myId) "${person.displayName} (tu)" else person.displayName,
                leading = { Avatar(person.displayName, person.id) },
                // Ultimul tutore nu se poate scoate; pentru asta se șterge zona.
                trailing = if (kid.guardians.size > 1) {
                    ({ RowAction("Scoate", enabled = !actions.busy) { toRemove = person } })
                } else {
                    null
                },
            )
        }
        kid.pendingGuardians.forEach { person ->
            RowDivider()
            ListRow(
                title = person.displayName,
                detail = KidGuardianTexts.WAITING,
                leading = { Avatar(person.displayName, person.id) },
                trailing = {
                    RowAction(
                        text = "Retrage propunerea",
                        enabled = !actions.busy,
                        spoken = "Retrage propunerea pentru ${person.displayName}",
                    ) {
                        actions.run(KidGuardianTexts.WITHDRAWN, {
                            kidCall("retragerea") { removeGuardian(kid.id, person.id) }
                        })
                    }
                },
            )
        }
        val candidates = adults.filter { adult ->
            kid.guardians.none { it.id == adult.id } && kid.pendingGuardians.none { it.id == adult.id }
        }
        candidates.forEach { adult ->
            RowDivider()
            ListRow(
                title = adult.displayName,
                detail = "Nu e tutore",
                leading = { Avatar(adult.displayName, adult.id) },
                trailing = {
                    RowAction("Propune", enabled = !actions.busy, spoken = "Propune pe ${adult.displayName}") {
                        actions.run(KidGuardianTexts.offered(adult.displayName), {
                            kidCall("propunerea de tutore") { addGuardian(kid.id, GuardianAdd(adult.id)) }
                        })
                    }
                },
            )
        }
    }
    SectionNote(KidGuardianTexts.NOTE)
}
