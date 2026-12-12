package ro.vatra.ui.kids

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.GuardianOfferOut
import ro.vatra.core.model.PersonRef
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionTitle

/*
 * Al doilea tutore e o propunere: cel propus citește acordul și acceptă singur; până atunci nu vede nimic din zona
 * copilului. Mai jos, și minorii fără tutore, pe care îi poate prelua doar cel mai vechi adult.
 */

internal object KidOfferTexts {

    fun title(offer: GuardianOfferOut): String =
        "${offer.offeredBy} te roagă să fii tutorele ${RomanianNames.genitive(offer.kid.displayName)}"

    fun waitingNote(name: String): String =
        "Până nu accepți, nu vezi nimic din zona ${RomanianNames.genitive(name)}. " +
            "Citește mai jos ce înseamnă să fii tutore."

    fun accepted(name: String): String = "Acum ești tutorele ${RomanianNames.genitive(name)}."

    const val DECLINED = "Am refuzat propunerea."

    /** „Zona lui Radu o poate porni doar Ioana.” [claimsBy] null: serverul n-a spus cine. */
    fun unclaimed(name: String, claimsBy: String?): String =
        "Zona ${RomanianNames.genitive(name)} o poate porni doar ${claimsBy ?: "cel mai vechi adult din familie"}."
}

/** O propunere primită: acordul, bifa și „Accept” sau „Refuz”. */
@Composable
internal fun GuardianOfferCard(offer: GuardianOfferOut, busy: Boolean, onAnswer: (accept: Boolean) -> Unit) {
    var agreed by remember(offer.kid.id) { mutableStateOf(false) }
    InfoCard {
        Avatar(offer.kid.displayName, offer.kid.id, size = 48.dp)
        Text(KidOfferTexts.title(offer), style = MaterialTheme.typography.titleLarge)
        SecondaryText(KidOfferTexts.waitingNote(offer.kid.displayName))
        SectionTitle("Ce înseamnă să fii tutore")
        Bullets(KidTexts.CONSENT_POINTS)
        GroupedList {
            CheckRow(
                "Am citit și sunt de acord să fiu tutorele copilului.",
                checked = agreed,
                enabled = !busy,
                onChange = { agreed = it },
            )
        }
        BigButton("Accept", enabled = agreed && !busy, onClick = { onAnswer(true) })
        SecondaryButton("Refuz", enabled = !busy, onClick = { onAnswer(false) })
    }
}

/** Minorii din familie fără tutore: cine poate porni zona lor. */
@Composable
internal fun UnclaimedKids(unclaimed: List<PersonRef>, claimsBy: String?) {
    if (unclaimed.isEmpty()) return
    SectionTitle("Fără tutore")
    GroupedList {
        unclaimed.forEachIndexed { index, person ->
            if (index > 0) RowDivider()
            ListRow(
                title = person.displayName,
                detail = KidOfferTexts.unclaimed(person.displayName, claimsBy),
                leading = { Avatar(person.displayName, person.id) },
            )
        }
    }
}
