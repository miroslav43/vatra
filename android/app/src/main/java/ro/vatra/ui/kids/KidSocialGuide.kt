package ro.vatra.ui.kids

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import ro.vatra.R
import ro.vatra.ui.theme.Bullets
import ro.vatra.ui.theme.Expandable
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.VatraScreen

private const val TAG = "VatraKids"

/** O pagină oficială a rețelei. [search]: ce caută părintele singur, dacă telefonul nu o poate deschide. */
private class OfficialPage(val button: String, val url: String, val search: String)

/**
 * Textele ghidului. Doar ce scria pe paginile oficiale în decembrie 2026, fiecare pe pagina deschisă de butonul de sub
 * el sau pe blogul Meta (about.fb.com). Meniurile acestor aplicații se schimbă des: la o actualizare se recitesc
 * paginile, nu se corectează din memorie.
 */
private object SocialTexts {

    const val INTRO =
        "Vatra nu vede ce face copilul în aceste aplicații, în afară de mesajele periculoase, dacă ai pornit " +
            "verificarea lor. Nici nu le poate schimba setările. Ele au însă propriile protecții pentru copii. Faceți " +
            "pașii împreună, cu ambele telefoane la îndemână."

    val INSTAGRAM_AUTOMATIC = listOf(
        "Între 13 și 17 ani, Instagram pune singur copilul pe un cont de adolescent. E așa în toate țările unde merge " +
            "Instagram, iar pe Facebook și Messenger la fel.",
        "Sub 16 ani contul e privat: doar cine e acceptat vede ce publică.",
        "Îi pot scrie doar cei pe care îi urmărește sau cu care are deja legătura.",
        "Noaptea, între 22:00 și 07:00, notificările tac. După 60 de minute pe zi, aplicația îi spune să se oprească.",
        "Sub 16 ani, ca să slăbească aceste protecții, are nevoie de acordul tău.",
    )

    val INSTAGRAM_STEPS = listOf(
        "Verificați data nașterii din contul copilului. Cu o vârstă mai mare, protecțiile pot lipsi.",
        "Actualizați Instagram pe ambele telefoane.",
        "Apasă „Pornește supravegherea” și trimite invitația. O singură invitație ajunge pentru Instagram, Facebook " +
            "și Messenger. O poate cere și copilul.",
        "Copilul o acceptă pe telefonul lui. Fără acordul lui nu pornește.",
        "Alege apoi cât poate sta pe zi și când să se oprească noaptea.",
    )

    const val INSTAGRAM_LIMITS =
        "Vei vedea cât timp stă și cu cine vorbește, nu și ce scrie în mesaje. Un singur părinte poate supraveghea un " +
            "cont. Copilul poate opri supravegherea oricând, iar tu afli imediat."

    val WHATSAPP_STEPS = listOf(
        "Pe telefonul copilului: Setări, Confidențialitate, Grupuri. Alegeți „Contactele mele”. La început, oricine are " +
            "numărul îl poate adăuga într-un grup.",
        "Tot la Confidențialitate, la Apeluri, opriți sunetul pentru apelanții necunoscuți. Apelul rămâne în listă, dar " +
            "telefonul nu sună.",
        "Arată-i cum blochează și cum raportează pe cineva. Un necunoscut care are numărul îi poate scrie în continuare.",
    )

    const val WHATSAPP_AGE =
        "Vârsta minimă e 13 ani. Sub 13 ani există un cont administrat de părinte: îi scriu și îl sună doar contactele " +
            "salvate, iar în grupuri îl adaugi doar tu. WhatsApp îl pornește treptat, deci poate să nu fie încă la voi."

    val TIKTOK_AUTOMATIC = listOf(
        "Vârsta minimă e 13 ani. Sub 18 ani contul e privat la început, iar limita e de 60 de minute pe zi.",
        "Sub 16 ani nu există mesaje directe.",
        "Notificările tac de la 21:00 sub 16 ani și de la 22:00 la 16–17 ani.",
    )

    val TIKTOK_STEPS = listOf(
        "Ai nevoie și tu de un cont TikTok.",
        "Pe ambele telefoane: Profil, meniul de sus, „Setări și confidențialitate”, „Asociere de familie”.",
        "Alege „Părinte” pe telefonul tău și „Adolescent” pe al copilului, apoi legați conturile.",
        "Pune o limită pe zi. Când trece de ea, copilul îți cere un cod ca să continue.",
    )

    val ROBLOX_AUTOMATIC = listOf(
        "Între 5 și 8 ani, discuțiile cu alți jucători sunt oprite. Le poți porni doar tu.",
        "Între 9 și 15 ani se deschid treptat. Nimeni nu poate discuta până nu își verifică vârsta.",
        "Pragurile de vârstă pot fi altele în unele țări.",
    )

    val ROBLOX_STEPS = listOf(
        "În contul copilului: Setări, apoi controlul parental („Parental Controls”) și „Add parent”. Scrie adresa ta " +
            "de email.",
        "Deschide mesajul primit, fă-ți cont și confirmă că ești adult, cu un act de identitate sau cu un card.",
        "Până la 13 ani poți pune limite de timp și de bani. Până la 16 ani poți schimba discuțiile și poți opri jocuri.",
    )

    val LIMITS = listOf(
        "Sub 13 ani, copilul nu are voie cu un cont propriu pe Instagram, TikTok sau WhatsApp.",
        "În România, pentru datele unui copil sub 16 ani e nevoie de acordul părintelui, atunci când aplicația se " +
            "bazează pe acord. Așa scrie Autoritatea pentru protecția datelor, după articolul 8 din GDPR.",
        "Protecțiile depind de vârsta scrisă în cont și nu prind totul. Un al doilea cont, făcut pe ascuns, nu le are.",
        "Cel mai mult ajută să știe că poate veni la tine fără ceartă, orice i-ar scrie cineva.",
    )
}

/**
 * „Instagram, Facebook și celelalte”: ce protecții au chiar rețelele și ce poate porni un părinte din România. Vatra nu
 * oprește singură rețelele sociale (WP-K2, regula 5), deci aici stă ce se poate face în locul opririi.
 */
@Composable
internal fun KidSocialGuide(onBack: () -> Unit) {
    VatraScreen(title = "Instagram, Facebook și celelalte", onBack = onBack) {
        Text(SocialTexts.INTRO, style = MaterialTheme.typography.bodyLarge)

        SectionTitle("Instagram și Facebook")
        InfoCard {
            Text("Ce e pornit de la început", style = MaterialTheme.typography.titleLarge)
            Bullets(SocialTexts.INSTAGRAM_AUTOMATIC)
            OpenPage(
                OfficialPage(
                    "Vezi contul de adolescent",
                    "https://familycenter.meta.com/our-products/instagram/",
                    "Meta Family Center Instagram",
                ),
            )
        }
        InfoCard {
            Text("Ce pornești tu", style = MaterialTheme.typography.titleLarge)
            Bullets(SocialTexts.INSTAGRAM_STEPS)
            SecondaryText(SocialTexts.INSTAGRAM_LIMITS)
            OpenPage(
                OfficialPage(
                    "Pornește supravegherea",
                    "https://familycenter.meta.com/supervision/",
                    "Meta Family Center supervision",
                ),
            )
        }

        SectionTitle("Celelalte aplicații")
        Expandable("WhatsApp") { WhatsAppGuide() }
        Expandable("TikTok") { TikTokGuide() }
        Expandable("Roblox") { RobloxGuide() }

        SectionTitle("Bine de știut")
        InfoCard { Bullets(SocialTexts.LIMITS) }
        SectionNote(
            "Verificat pe paginile oficiale în decembrie 2026. Meniurile se pot schimba, iar unele pagini sunt în engleză.",
        )
    }
}

@Composable
private fun WhatsAppGuide() {
    Bullets(SocialTexts.WHATSAPP_STEPS)
    SecondaryText(SocialTexts.WHATSAPP_AGE)
    OpenPage(
        OfficialPage(
            "Cine îl poate adăuga în grupuri",
            "https://faq.whatsapp.com/3427481087292150/",
            "WhatsApp confidențialitate grupuri",
        ),
    )
    OpenPage(
        OfficialPage(
            "Contul administrat de părinte",
            "https://faq.whatsapp.com/899820539143195/",
            "WhatsApp cont administrat de părinte",
        ),
    )
}

@Composable
private fun TikTokGuide() {
    Bullets(SocialTexts.TIKTOK_AUTOMATIC)
    Text("Ce pornești tu", style = MaterialTheme.typography.titleMedium)
    Bullets(SocialTexts.TIKTOK_STEPS)
    OpenPage(
        OfficialPage(
            "Ghidul TikTok pentru părinți",
            "https://www.tiktok.com/safety/ro-RO/tools-and-guides/guardians-guide",
            "TikTok Asociere de familie",
        ),
    )
}

@Composable
private fun RobloxGuide() {
    Bullets(SocialTexts.ROBLOX_AUTOMATIC)
    Text("Ce pornești tu", style = MaterialTheme.typography.titleMedium)
    Bullets(SocialTexts.ROBLOX_STEPS)
    OpenPage(
        OfficialPage("Controlul parental Roblox", "https://about.roblox.com/parental-controls", "Roblox parental controls"),
    )
}

/** Butonul spre pagina oficială. Eroarea apare sub el, nu sus, unde părintele n-ar mai vedea-o. */
@Composable
private fun OpenPage(page: OfficialPage) {
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    SecondaryButton(page.button, icon = R.drawable.ic_globe, onClick = { failed = !openPage(context, page.url) })
    if (failed) MessageBox("Telefonul nu poate deschide pagina. Caută pe internet „${page.search}”.", MessageKind.ERROR)
}

/** @return false dacă telefonul nu are un browser. */
private fun openPage(context: Context, url: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    true
} catch (e: ActivityNotFoundException) {
    Log.w(TAG, "Nicio aplicație pentru ACTION_VIEW (${e.javaClass.simpleName})")
    false
}
