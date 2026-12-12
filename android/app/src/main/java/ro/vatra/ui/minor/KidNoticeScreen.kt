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
import ro.vatra.core.KidNotice
import ro.vatra.shield.KidZone
import ro.vatra.shield.KidZoneInfo
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraScreen

/** Textele scurte ale zonei copilului pe telefonul lui. Informarea întreagă, comună cu televizorul: [KidNotice]. */
internal object KidZoneTexts {

    /** Sub starea scutului, pe ecranul principal. null = zona nu e pornită: textul de dinainte. */
    fun home(zone: KidZoneInfo?): String = when {
        zone == null -> "Familia vede doar dacă scutul e pornit, nu ce site-uri deschizi."
        !zone.noticeSeen ->
            "Până citești ce vede tutorele și apeși „Am înțeles”, de pe telefonul acesta familia vede doar dacă " +
                "scutul e pornit."
        else ->
            "Tutorele tău vede ce aplicații ai aici și câte minute le folosești, ce site-uri a blocat scutul și ce vezi " +
                "pe televizor și în browserul cu Vatra. Site-urile care se deschid normal pe telefon nu se văd."
    }

    /** Pe ecranul „Am blocat acest site”. */
    fun block(zone: KidZoneInfo?): String = when {
        zone == null -> "Familia nu află ce site ai încercat să deschizi; vede doar că scutul e pornit."
        !zone.noticeSeen -> "Cât nu ai citit ce vede tutorele, de pe telefonul acesta se vede doar că scutul e pornit."
        else ->
            "Tutorele tău poate vedea că scutul a blocat acest site. Se întâmplă și din greșeală; dacă vrei, " +
                "povestește-i tu."
    }
}

/** Ce se vede, ce nu se vede, cât se ține și cine vede, pe treapta copilului. */
@Composable
internal fun KidNoticeContent(tier: Int) {
    KidNotice.sections(tier).forEach { NoticeCard(it.title, it.lines) }
}

@Composable
private fun NoticeCard(title: String, lines: List<String>) {
    InfoCard {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Bullets(lines)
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
            "Tutorele tău a pornit zona copilului sau i-a schimbat treapta, ori s-a schimbat ce poate vedea. De pe " +
                "telefonul acesta nu trimitem nimic în plus despre tine până nu citești asta.",
            style = MaterialTheme.typography.bodyLarge,
        )
        KidNoticeContent(zone.tier)
        Text(
            "Dacă ceva nu ți se pare în regulă, spune-i tutorelui. Poate schimba regulile oricând.",
            style = MaterialTheme.typography.bodyLarge,
        )
        error?.let { MessageBox(it, MessageKind.ERROR) }
        if (zone.needsUpdate) {
            // Serverul cere un text mai nou decât cel de mai sus: aici nu e nimic de confirmat.
            MessageBox("${KidNotice.UPDATE_FIRST}. Textul de aici e vechi.", MessageKind.INFO)
        } else BigButton(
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
