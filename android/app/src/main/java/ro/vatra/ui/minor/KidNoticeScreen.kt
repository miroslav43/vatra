package ro.vatra.ui.minor

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import ro.vatra.shield.KidZone
import ro.vatra.shield.KidZoneInfo
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraScreen

/**
 * Textele zonei copilului pe telefonul lui. Spun exact ce vede tutorele (docs/plans/WP-K0-copii.md): când se
 * schimbă ce se colectează, se schimbă și aici, cu un NOTICE_VERSION nou pe server.
 */
internal object KidZoneTexts {

    const val HELP_IS_PRIVATE =
        "Căutările în care ceri ajutor, de exemplu Telefonul Copilului (116 111) sau ce poți face când cineva îți " +
            "face rău acasă. Nu le păstrăm și nu le spunem nimănui."

    /** Sub starea scutului, pe ecranul principal. null = zona nu e pornită: textul de dinainte. */
    fun home(zone: KidZoneInfo?): String = when {
        zone == null -> "Familia vede doar dacă scutul e pornit, nu ce site-uri deschizi."
        !zone.noticeSeen ->
            "Până citești ce vede tutorele și apeși „Am înțeles”, familia vede doar dacă scutul e pornit."
        else ->
            "Tutorele tău vede ce site-uri a blocat scutul aici și ce vezi pe televizor și în browserul cu Vatra. " +
                "Site-urile care se deschid normal pe telefon nu se văd."
    }

    /** Pe ecranul „Am blocat acest site”. */
    fun block(zone: KidZoneInfo?): String = when {
        zone == null -> "Familia nu află ce site ai încercat să deschizi; vede doar că scutul e pornit."
        !zone.noticeSeen -> "Cât nu ai citit ce vede tutorele, familia vede doar că scutul e pornit."
        else ->
            "Tutorele tău poate vedea că scutul a blocat acest site. Se întâmplă și din greșeală; dacă vrei, " +
                "povestește-i tu."
    }

    fun seen(tier: Int): List<String> = when (tier) {
        1 -> listOf(
            "Ce video-uri vezi pe televizor și pe calculator și câte minute.",
            "Ce site-uri deschizi în browserul cu Vatra.",
            "Ce site-uri a blocat scutul pe telefon.",
            "Un rezumat pe săptămână, făcut din acestea.",
        )
        else -> listOf(
            "Video-urile YouTube pornite pe televizor și în browserul cu Vatra și câte minute te uiți.",
            "Ce cauți acolo și ce site-uri deschizi în browserul cu Vatra.",
            "Site-urile blocate de scut pe telefonul acesta.",
            if (tier >= 3) {
                "Un profil pe săptămână, făcut din acestea de un program. Îl vezi și tu, la fel, și poți răspunde."
            } else {
                "Un rezumat pe săptămână, făcut din acestea de un program."
            },
        )
    }

    fun notSeen(tier: Int): List<String> = listOf(
        if (tier == 1) "Mesajele și apelurile tale." else "Mesajele, apelurile și site-urile care se deschid normal pe telefon.",
        HELP_IS_PRIVATE,
    )
}

/** Ce se vede, ce nu se vede, cât se ține și cine vede, pe treapta copilului. */
@Composable
internal fun KidNoticeContent(tier: Int) {
    NoticeCard("Ce vede tutorele tău", KidZoneTexts.seen(tier))
    NoticeCard("Ce nu vede", KidZoneTexts.notSeen(tier))
    NoticeCard(
        "Dacă pari în pericol",
        listOf(
            "Îți arătăm imediat unde găsești ajutor.",
            "Tutorele află despre ce fel de pericol e vorba și când, nu și ce ai scris.",
        ),
    )
    NoticeCard(
        "Cât se ține și cine vede",
        listOf(
            "30 de zile, apoi se șterge singur.",
            "Văd doar tutorii tăi: părintele sau adultul care răspunde de tine în Vatra. Ceilalți din familie nu văd.",
        ),
    )
}

@Composable
private fun NoticeCard(title: String, lines: List<String>) {
    InfoCard {
        Text(title, style = MaterialTheme.typography.titleLarge)
        lines.forEach { Text("• $it", style = MaterialTheme.typography.bodyLarge) }
    }
}

/**
 * Informarea copilului, înainte ca telefonul să trimită ceva în plus. „Am înțeles” → `POST /me/kid/notice`.
 * Se poate amâna, iar „Ajutor acum” rămâne la îndemână: informarea nu blochează niciodată ajutorul.
 */
@Composable
internal fun KidNoticeScreen(zone: KidZoneInfo, onLater: () -> Unit, onHelp: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    VatraScreen(title = "Ceva nou, spus pe față") {
        Text(
            "Tutorele tău a pornit zona copilului. Nu trimitem nimic în plus despre tine până nu citești asta.",
            style = MaterialTheme.typography.bodyLarge,
        )
        KidNoticeContent(zone.tier)
        Text(
            "Dacă ceva nu ți se pare în regulă, spune-i tutorelui. Poate schimba regulile oricând.",
            style = MaterialTheme.typography.bodyLarge,
        )
        error?.let { MessageBox(it, MessageKind.ERROR) }
        BigButton(
            text = if (sending) "Se trimite…" else "Am înțeles",
            enabled = !sending,
            onClick = {
                sending = true
                error = null
                scope.launch {
                    // La reușită, KidZone se schimbă, iar ecranul principal ia singur locul informării.
                    when (val result = KidZone.confirmNotice(context, zone)) {
                        is UiResult.Ok -> Unit
                        is UiResult.Error -> error = result.message
                    }
                    sending = false
                }
            },
        )
        SecondaryButton("Ajutor acum", onClick = onHelp)
        SmallLink("Citesc mai târziu", onClick = onLater)
    }
}
