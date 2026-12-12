package ro.vatra.capturi

import android.app.Application
import androidx.compose.runtime.Composable
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import ro.vatra.R
import ro.vatra.app.Routes
import ro.vatra.app.onboarding.CreateFamilyStep
import ro.vatra.app.onboarding.ProtectionPage
import ro.vatra.core.model.DnsTokenCreated
import ro.vatra.core.model.DnsTokenStatus
import ro.vatra.core.model.InviteOut
import ro.vatra.core.model.KidProfilesOut
import ro.vatra.core.model.KidsResponse
import ro.vatra.core.model.MyProfileResponse
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.PlanKind
import ro.vatra.core.model.Risk
import ro.vatra.core.model.Role
import ro.vatra.sensors.call.AlertAction
import ro.vatra.sensors.call.CallAlert
import ro.vatra.sensors.call.CallAlertScreen
import ro.vatra.ui.availability.AvailabilityContent
import ro.vatra.ui.availability.AvailabilityForm
import ro.vatra.ui.connection.ProposalCard
import ro.vatra.ui.consents.ConsentsContent
import ro.vatra.ui.consents.OnDeviceCheckCard
import ro.vatra.ui.dns.FamilyDnsContent
import ro.vatra.ui.family.FamilyContent
import ro.vatra.ui.family.HelperCard
import ro.vatra.ui.family.HelperCardActions
import ro.vatra.ui.family.InviteCodeCard
import ro.vatra.ui.journal.JournalContent
import ro.vatra.ui.kids.ApprovalList
import ro.vatra.ui.kids.KidAccountContent
import ro.vatra.ui.kids.KidDevicesView
import ro.vatra.ui.kids.KidHistoryContent
import ro.vatra.ui.kids.KidHomeContent
import ro.vatra.ui.kids.KidProfileActions
import ro.vatra.ui.kids.KidProfileViewContent
import ro.vatra.ui.kids.KidNoticeView
import ro.vatra.ui.kids.KidSettingsContent
import ro.vatra.ui.kids.SetupAccountStep
import ro.vatra.ui.kids.SetupConsentStep
import ro.vatra.ui.kids.SetupDoneStep
import ro.vatra.ui.kids.SetupInstallStep
import ro.vatra.ui.kids.SetupPhoneStep
import ro.vatra.ui.kids.SetupPinStep
import ro.vatra.ui.kids.SetupTierStep
import ro.vatra.ui.kids.KidsContent
import ro.vatra.ui.kids.ProfilePart
import ro.vatra.ui.kids.rememberKidActions
import ro.vatra.ui.minor.KidAboutContent
import ro.vatra.ui.minor.KidNoticeScreen
import ro.vatra.ui.minor.MinorHomeActions
import ro.vatra.ui.minor.MinorHomeContent
import ro.vatra.ui.minor.MinorHomeState
import ro.vatra.ui.plans.KindChoice
import ro.vatra.ui.plans.PartnerChoice
import ro.vatra.ui.plans.PlanActions
import ro.vatra.ui.plans.PlansContent
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.VatraScreen

/**
 * Restul ecranelor: copiii, familia, pornirea, planurile, confidențialitatea, jurnalul, orele de liniște,
 * laptopul și avertizarea din apel. Doar desene, ca în [Capturi].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w393dp-h852dp-xhdpi")
class CapturiRestul {

    /** Ecran înalt, ca să se vadă tot conținutul, nu doar ce încape pe telefon. */
    private fun long(name: String, role: Role, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("w393dp-h1900dp-xhdpi")
        shot(name, role, content = content)
    }

    // ---------------------------------------------------------------- „Copiii mei”
    @Test fun copii() = shot("copii-1-lista", Role.ADULT, Routes.kids) {
        val response = KidsResponse(listOf(Pop.kidFull, Pop.kidNew), listOf(PersonRef("m-tudor", "Tudor")))
        KidsContent(response, true, null, null, {}, {}, rememberKidActions(), { _, _ -> })
    }
    @Test fun copiiPropuneri() = long("copii-1-lista-propuneri", Role.ADULT) {
        val response = KidsResponse(listOf(Pop.kidAlone), emptyList(), Pop.unclaimed, "Elena", Pop.offers)
        KidsContent(response, true, null, null, {}, {}, rememberKidActions(), { _, _ -> })
    }
    @Test fun copiiGol() = shot("copii-1-lista-goala", Role.ADULT, Routes.kids) {
        val response = KidsResponse(emptyList(), listOf(PersonRef("m-andrei", "Andrei")))
        KidsContent(response, true, null, null, {}, {}, rememberKidActions(), { _, _ -> })
    }
    @Test fun copil() = long("copii-2-pagina", Role.ADULT) {
        KidHomeContent(Pop.kidFull, Pop.requests, Pop.alerts, null, rememberKidActions(), {}, {})
    }
    @Test fun copilAvertizari() = long("copii-2-pagina-avertizari", Role.ADULT) {
        KidHomeContent(Pop.kidAlone, emptyList(), emptyList(), null, rememberKidActions(), {}, {})
    }
    @Test fun copilLiniste() = shot("copii-2-pagina-liniste", Role.ADULT) {
        KidHomeContent(Pop.kidCalm, emptyList(), emptyList(), null, rememberKidActions(), {}, {})
    }
    @Test fun istoric() = shot("copii-3-istoric", Role.ADULT) {
        KidHistoryContent("Andrei", Pop.history, null, rememberKidActions(), {}, {}, {})
    }
    @Test fun profil() = long("copii-4-profil", Role.ADULT) {
        KidProfileViewContent(
            "Andrei", KidProfilesOut(ai = Pop.profile), ProfilePart.AI, error = null, saved = false, approved = emptySet(),
            state = rememberKidActions(), onBack = {}, actions = KidProfileActions({}, {}, {}, {}),
        )
    }
    @Test fun dispozitive() = shot("copii-5-dispozitive", Role.ADULT) { KidDevicesView(Pop.kidFull, {}, {}) }
    @Test fun aprobate() = shot("copii-6-aprobate", Role.ADULT) {
        VatraScreen(title = "Aprobat și blocat", onBack = {}) {
            ApprovalList("Aprobate", "Încă nu ai aprobat nimic.", Pop.approvals, false) {}
            ApprovalList("Blocate", "Nimic blocat de tine.", emptyList(), false) {}
        }
    }
    @Test fun setariCopil() = long("copii-7-setari", Role.ADULT) {
        KidSettingsContent(Pop.kidSet, Pop.ioana.id, listOf(PersonRef("m-mihai", "Mihai")), rememberKidActions(), { _, _ -> }, {}, {})
    }
    @Test fun cont() = long("copii-9-cont-nou", Role.ADULT) {
        KidAccountContent(Pop.kidNew, rememberKidActions(), { _, _, _, _ -> }, {})
    }
    @Test fun contSchimbare() = long("copii-9-cont-parola", Role.ADULT) {
        KidAccountContent(Pop.kidSet, rememberKidActions(), { _, _, _, _ -> }, {})
    }
    @Test fun informareaCopilului() = long("copii-10-informarea", Role.ADULT) { KidNoticeView(Pop.kidFull, {}) }

    // „Adaugă copil”, pas cu pas
    @Test fun zonaNoua() = long("copii-8-zona-noua", Role.ADULT) { SetupConsentStep("Adaugă un copil", {}, {}) }
    @Test fun zonaNouaTreapta() = long("copii-8-zona-noua-treapta", Role.ADULT) {
        SetupTierStep("Cine e copilul?", true, rememberKidActions(), { _, _ -> }, {})
    }
    @Test fun zonaNouaPin() = shot("copii-8-zona-noua-pin", Role.ADULT) {
        SetupPinStep("Andrei", rememberKidActions(), {}, {}, {})
    }
    @Test fun zonaNouaTelefon() = shot("copii-8-zona-noua-telefon", Role.ADULT) { SetupPhoneStep("Andrei", {}, {}, {}) }
    @Test fun zonaNouaCont() = long("copii-8-zona-noua-cont", Role.ADULT) {
        SetupAccountStep("Andrei", rememberKidActions(), { _, _ -> }, {}, {})
    }
    @Test fun zonaNouaInstalare() = shot("copii-8-zona-noua-instalare", Role.ADULT) {
        SetupInstallStep("Andrei", "andrei.pop", {})
    }
    @Test fun zonaNouaGata() = shot("copii-8-zona-noua-gata", Role.ADULT) { SetupDoneStep("Andrei", {}) }

    // ---------------------------------------------------------------- copilul
    @Test fun despreMine() = long("copil-5-despre-mine", Role.MINOR) {
        KidAboutContent(
            MyProfileResponse(3, listOf("Vatra ține 30 de zile ce vezi pe televizor și în browser."), Pop.profile),
            null, {}, {}, guardians = listOf("Ioana", "Elena"),
        )
    }
    @Test fun faraSprijin() = long("copil-7-fara-oameni-de-sprijin", Role.MINOR) {
        val state = MinorHomeState("Andrei", running = true, blockedToday = 3, zone = Pop.zone, noHelpers = true)
        MinorHomeContent(state, MinorHomeActions({}, {}, {}, {}, {}, {}, {}))
    }
    @Test fun informare() = long("copil-6-informare", Role.MINOR) { KidNoticeScreen(Pop.zone.copy(noticeSeen = false), {}, {}) }

    // ---------------------------------------------------------------- familia
    @Test fun familia() = shot("familie-1-membri", Role.ADULT, Routes.family) { FamilyContent(Pop.family, Pop.ioana, null, null, {}) }
    @Test fun invitatie() = shot("familie-2-cod", Role.ADULT) {
        VatraScreen(title = "Familia mea", onBack = {}) { InviteCodeCard(InviteOut("ABCDE12345", Role.ELDER, "Maria")) {} }
    }
    @Test fun sprijin() = shot("familie-3-oameni-de-sprijin", Role.ELDER) {
        VatraScreen(title = "Oamenii mei de sprijin", onBack = {}) {
            val actions = HelperCardActions({}, {}, {}, {}, {}, {})
            HelperCard(PersonRef("m-andrei", "Andrei"), 1, 2, true, Pop.helpGrant, "0722123456", false, actions)
            HelperCard(PersonRef("m-ioana", "Ioana"), 2, 2, true, null, null, false, actions)
        }
    }

    // ---------------------------------------------------------------- pornirea
    @Test fun familieNoua() = shot("pornire-3-familie-noua", Role.ADULT) { CreateFamilyStep({}, {}) }
    @Test fun protectie() = shot("pornire-4-protectia", Role.ELDER) {
        ProtectionPage(1, R.drawable.ic_shield, "Recunoaște apelurile", "Vatra vede doar că suni sau ești sunat de un număr necunoscut.") {
            BigButton("Pornește", onClick = {})
        }
    }

    // ---------------------------------------------------------------- planurile
    @Test fun planuri() = long("planuri-1-lista", Role.ADULT) {
        PlansContent(Pop.plans, null, null, false, null, {}, PlanActions({ _, _ -> }, {}, {}, {}, {}))
    }
    @Test fun planuriGol() = shot("planuri-1-lista-goala", Role.ADULT, Routes.plans) {
        PlansContent(emptyList(), null, null, false, null, {}, PlanActions({ _, _ -> }, {}, {}, {}, {}))
    }
    @Test fun planNou() = shot("planuri-2-propune", Role.ADULT) {
        VatraScreen(title = "Propune un plan", onBack = {}) {
            PartnerChoice(listOf(Pop.maria, Pop.andrei), Pop.maria) {}
            KindChoice(listOf(PlanKind.CALL_BEFORE_PAYING, PlanKind.WEEKLY_CALL, PlanKind.CHECK_TOGETHER), "Maria", PlanKind.WEEKLY_CALL) {}
        }
    }

    // ---------------------------------------------------------------- confidențialitate, jurnal, liniște, laptop
    @Test fun confidentialitate() = long("setari-1-confidentialitate", Role.ELDER) {
        ConsentsContent(Pop.consents, null, null, false, {}, { _, _ -> }, {}, {}) { OnDeviceCheckCard() }
    }
    @Test fun confidentialitateTextMare() = shot("setari-1-confidentialitate-text-200", Role.ELDER, fontScale = 2f) {
        ConsentsContent(Pop.consents, null, null, false, {}, { _, _ -> }, {}, {}) { OnDeviceCheckCard() }
    }
    @Test fun jurnal() = shot("setari-2-jurnal", Role.ADULT) { JournalContent(Pop.journal, false, null, false, null, {}, {}) }
    @Test fun jurnalBunica() = shot("setari-2-jurnal-bunica", Role.ELDER) { JournalContent(Pop.journal, false, null, false, null, {}, {}) }
    @Test fun liniste() = shot("setari-3-ore-de-liniste", Role.ADULT) {
        AvailabilityContent(AvailabilityForm("Europe/Bucharest", quiet = true), null, "Europe/Bucharest", null, null, false, {}, {}, {}, {})
    }
    @Test fun laptop() = shot("setari-4-laptop", Role.MINOR) {
        FamilyDnsContent(true, DnsTokenStatus(false), null, false, null, {}, {}, {}, {}, {})
    }
    @Test fun laptopAdresa() = long("setari-4-laptop-adresa", Role.MINOR) {
        FamilyDnsContent(true, DnsTokenStatus(true), DnsTokenCreated("https://exemplu.ro/dns-query/adresa-ta", "2026-12-12T10:00:00Z"), false, null, {}, {}, {}, {}, {})
    }

    // ---------------------------------------------------------------- semnalele și apelul
    @Test fun semnale() = shot("parinte-6-hai-sa-vorbim", Role.ADULT) { VatraScreen(title = "Bună, Ioana") { ProposalCard(Pop.proposal) {} } }
    @Test fun apel() = shot("apel-1-avertizare", Role.ELDER) {
        CallAlertScreen(
            CallAlert(
                Risk.HIGH, "Pare o înșelătorie. Închide apelul.", "Banca nu cere niciodată mutarea banilor într-un „cont sigur”.",
                "Cere ajutorul lui Andrei", AlertAction.ASK_HELP, showCorrection = true,
            ),
            {}, {}, {},
        )
    }
}
