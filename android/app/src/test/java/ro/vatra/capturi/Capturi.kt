package ro.vatra.capturi

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ro.vatra.app.BottomBar
import ro.vatra.app.LocalTabRoutes
import ro.vatra.app.Routes
import ro.vatra.app.onboarding.AccountForm
import ro.vatra.app.onboarding.AccountFormContent
import ro.vatra.app.onboarding.InviteCodeStep
import ro.vatra.app.onboarding.KidsAskContent
import ro.vatra.app.onboarding.LoginContent
import ro.vatra.app.onboarding.LoginForm
import ro.vatra.app.onboarding.RecoverContent
import ro.vatra.app.onboarding.RecoverForm
import ro.vatra.app.onboarding.RecoveryCodeContent
import ro.vatra.app.onboarding.WelcomeStep
import ro.vatra.app.tabsFor
import ro.vatra.core.model.InviteItem
import ro.vatra.core.model.LoginKind
import ro.vatra.core.model.MyDeviceOut
import ro.vatra.core.model.Pattern
import ro.vatra.core.model.Risk
import ro.vatra.core.model.Role
import ro.vatra.core.model.SignalType
import ro.vatra.core.model.Urgency
import ro.vatra.core.net.NetErrors
import ro.vatra.sensors.share.CheckOrigin
import ro.vatra.sensors.share.CheckOutcome
import ro.vatra.sensors.share.CheckResultScreen
import ro.vatra.sensors.share.HelpState
import ro.vatra.ui.check.CheckMessageContent
import ro.vatra.ui.elder.ElderHomeActions
import ro.vatra.ui.elder.ElderHomeContent
import ro.vatra.ui.elder.ElderHomeState
import ro.vatra.ui.elder.HelpNowContent
import ro.vatra.ui.elder.HelpStage
import ro.vatra.ui.family.FamilyActions
import ro.vatra.ui.family.FamilyContent
import ro.vatra.ui.family.MemberSheetContent
import ro.vatra.ui.helper.ParentHomeActions
import ro.vatra.ui.helper.ParentHomeContent
import ro.vatra.ui.helper.ParentHomeState
import ro.vatra.ui.helper.PersonSheetContent
import ro.vatra.ui.helper.RequestContent
import ro.vatra.ui.kids.KidsWaiting
import ro.vatra.ui.minor.AppealState
import ro.vatra.ui.minor.BlockContent
import ro.vatra.ui.minor.MinorHomeActions
import ro.vatra.ui.minor.MinorHomeContent
import ro.vatra.ui.minor.MinorHomeState
import ro.vatra.ui.settings.AccountActions
import ro.vatra.ui.settings.AccountContent
import ro.vatra.ui.settings.AccountState
import ro.vatra.ui.settings.DevicesContent
import ro.vatra.ui.settings.SettingsContent
import ro.vatra.ui.settings.SettingsProfile
import ro.vatra.ui.theme.VatraScreen
import ro.vatra.ui.theme.VatraTheme

/**
 * Capturi ale ecranelor, cu datele Familiei Pop. Nu verifică nimic: doar desenează în app/build/capturi.
 * ./gradlew :app:testPhoneDebugUnitTest
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w393dp-h852dp-xhdpi")
class Capturi {

    // ---------------------------------------------------------------- părintele
    private val parentActions = ParentHomeActions({}, {}, {}, {}, {}, {})
    private val quiet = ParentHomeState(Pop.ioana.id, "Ioana", listOf(Pop.shield), Pop.family)

    @Test fun parinteLiniste() = shot("parinte-1-acasa", Role.ADULT, Routes.helperInbox) { ParentHomeContent(quiet, parentActions) }

    @Test fun parinteCerere() = shot("parinte-2-cerere-deschisa", Role.ADULT, Routes.helperInbox) {
        ParentHomeContent(quiet.copy(inbox = listOf(Pop.fraudRequest, Pop.shield)), parentActions) { KidsWaiting(listOf(Pop.kid), onOpen = {}) }
    }

    // Runda 3: propoziția de peste foc, pe nume lung și urgent, și pe două cereri.
    @Test fun parinteUrgentNumeLung() = shot("parinte-6-urgent-nume-lung", Role.ADULT, Routes.helperInbox) {
        val urgent = Pop.fraudRequest.copy(subjectName = "Maria-Magdalena", urgency = Urgency.HIGH, kind = SignalType.HELP_NOW)
        ParentHomeContent(quiet.copy(inbox = listOf(urgent, Pop.shield)), parentActions)
    }

    @Test fun parinteDouaCereri() = shot("parinte-7-doua-cereri", Role.ADULT, Routes.helperInbox) {
        val second = Pop.fraudRequest.copy(incidentId = "inc-2", subjectName = "Ion")
        ParentHomeContent(quiet.copy(inbox = listOf(Pop.fraudRequest, second, Pop.shield)), parentActions)
    }

    @Test fun parintePersoana() = shot("parinte-3-persoana", Role.ADULT) {
        Box(Modifier.fillMaxSize()) { PersonSheetContent(Pop.andrei, "Scutul e pornit", {}, {}, {}, {}) }
    }

    @Test fun parinteDetaliu() = shot("parinte-4-cererea", Role.ADULT) { RequestContent(Pop.incident, null, null, {}, {}, {}) }

    @Test fun parinteSetari() = shot("parinte-5-setari", Role.ADULT, Routes.settings) {
        SettingsContent(SettingsProfile(Pop.ioana.id, "Ioana", "Familia Pop"), false, null, {}, {})
    }

    // ---------------------------------------------------------------- copilul
    private val minorActions = MinorHomeActions({}, {}, {}, {}, {}, {})

    @Test fun copilPornit() = shot("copil-1-scut-pornit", Role.MINOR, Routes.minorHome) {
        MinorHomeContent(MinorHomeState("Andrei", running = true, blockedToday = 3, zone = Pop.zone, helpsSomeone = true), minorActions)
    }

    @Test fun copilOprit() = shot("copil-2-scut-oprit", Role.MINOR, Routes.minorHome) {
        MinorHomeContent(MinorHomeState("Andrei", running = false), minorActions)
    }

    @Test fun copilBlocat() = shot("copil-3-site-blocat", Role.MINOR) {
        BlockContent("pariuri-demo.ro", "gambling", Pop.zone, true, AppealState.Idle, {}, {})
    }

    @Test fun copilSetari() = shot("copil-4-setari", Role.MINOR, Routes.settings) {
        SettingsContent(SettingsProfile(Pop.andrei.id, "Andrei", "Familia Pop"), true, null, {}, {})
    }

    // ---------------------------------------------------------------- bunica
    private val elderActions = ElderHomeActions({}, {}, {}, {}, {}, {}, {}, {})

    @Test fun bunicaAcasa() = shot("bunica-1-acasa", Role.ELDER) { ElderHomeContent(ElderHomeState("Maria"), elderActions) }
    @Test fun bunicaAcasaTextMare() = shot("bunica-1-acasa-text-200", Role.ELDER, fontScale = 2f) { ElderHomeContent(ElderHomeState("Maria"), elderActions) }
    @Test fun bunicaAcasaText150() = shot("bunica-1-acasa-text-150", Role.ELDER, fontScale = 1.5f) { ElderHomeContent(ElderHomeState("Maria"), elderActions) }
    @Test fun bunicaAsculta() = shot("bunica-2-asculta", Role.ELDER) {
        ElderHomeContent(ElderHomeState("Maria", listening = true, protectionReady = false), elderActions)
    }

    @Test fun bunicaAjutor() = shot("bunica-3-ajutor-acum", Role.ELDER) {
        HelpNowContent(Pop.contacts, {}, HelpStage.RECEIVED, "Andrei", false, null, {}, {}, {})
    }

    @Test fun bunicaSuna() = shot("bunica-4-suna-pe-cineva", Role.ELDER) {
        HelpNowContent(Pop.contacts, {}, null, null, false, null, {}, null, {})
    }

    @Test fun bunicaSetari() = shot("bunica-5-setari", Role.ELDER) {
        SettingsContent(SettingsProfile(Pop.maria.id, "Maria", "Familia Pop"), false, {}, {}, {})
    }

    // ---------------------------------------------------------------- verificarea și pornirea
    private val fraud = CheckOutcome(
        Risk.HIGH,
        listOf(Pattern.CHANGED_NUMBER, Pattern.URGENT_MONEY),
        "Pare o înșelătorie. Nu trimite bani.",
        "Cineva spune că e nepotul tău și cere bani repede. Sună-l pe numărul pe care îl știi.",
        CheckOrigin.SERVER,
    )

    @Test fun rezultatRisc() = shot("verificare-2-risc-bunica", Role.ELDER) { CheckResultScreen(fraud, "Andrei", HelpState.Idle, {}, {}, {}) }
    @Test fun rezultatRiscAdult() = shot("verificare-2-risc-parinte", Role.ADULT) { CheckResultScreen(fraud, "Andrei", HelpState.Idle, {}, {}, {}) }
    @Test fun rezultatBun() = shot("verificare-3-in-regula", Role.ADULT) {
        CheckResultScreen(CheckOutcome(Risk.NONE, emptyList(), "", "Mesajul arată ca o confirmare obișnuită.", CheckOrigin.PHONE_FALLBACK), "Andrei", HelpState.Idle, {}, {}, {})
    }

    @Test fun verificaMesaj() = shot("verificare-1-mesaj", Role.ADULT) { CheckMessageContent("", null, {}, {}, {}, {}, {}) }
    @Test fun bunVenit() = shot("pornire-1-bun-venit", Role.ADULT) { WelcomeStep({}, {}, {}) }
    @Test fun cod() = shot("pornire-2-cod", Role.ADULT) { InviteCodeStep({}, {}) }
    @Test fun sesiunePierduta() = shot("pornire-5-sesiune-pierduta", Role.ADULT) {
        WelcomeStep({}, {}, {}, notice = NetErrors.SESSION_LOST)
    }

    // ---------------------------------------------------------------- conturile (date inventate)
    private val code = "K7M4-QX2P-9TWD-H3NB"
    private val intro = "Dacă îți pierzi telefonul sau uiți parola, cu acest cod îți faci altă parolă și intri în cont."

    @Test fun amCont() = shot("cont-1-am-cont", Role.ADULT) {
        LoginContent(LoginForm("ioana.pop", "parola-mea-1"), null, {}, {}, {}, {}, {}, {})
    }

    @Test fun amContEroare() = shot("cont-1-am-cont-eroare", Role.ADULT) {
        val form = LoginForm("ioana.pop", "parola-mea-1", shown = true, error = "Numele sau parola nu sunt bune.")
        LoginContent(form, null, {}, {}, {}, {}, {}, {})
    }

    @Test fun parolaUitata() = shot("cont-2-parola-uitata", Role.ADULT) {
        val form = RecoverForm("ioana.pop", code, "parola-noua-2", "parola-noua-2", logoutOthers = true)
        RecoverContent(form, {}, {}, {}, {}, {}, {}, {}, {})
    }

    @Test fun faTiCont() = shot("cont-3-fa-ti-cont", Role.ADULT) {
        VatraScreen(title = "Fă-ți cont") {
            AccountFormContent(AccountForm("ioana.pop", "parola-mea-1", "parola-mea-1"), {}, {}, {}, {}, {})
        }
    }

    @Test fun codRecuperare() = shot("cont-4-cod-recuperare", Role.ADULT) {
        RecoveryCodeContent(
            code = code, intro = intro, noted = false, notice = null,
            onNoted = {}, onCopy = {}, onShare = {}, onDone = {},
        )
    }

    @Test fun codRecuperareNotat() = shot("cont-4-cod-recuperare-notat", Role.ADULT) {
        RecoveryCodeContent(
            code = code, intro = intro, noted = true, notice = "Am copiat codul.",
            onNoted = {}, onCopy = {}, onShare = {}, onDone = {},
        )
    }

    @Test fun aiCopii() = shot("cont-5-ai-copii", Role.ADULT) { KidsAskContent(emptyList(), {}, {}) }
    @Test fun aiCopiiUnul() = shot("cont-5-ai-copii-adaugat", Role.ADULT) { KidsAskContent(listOf("Andrei"), {}, {}) }

    private val accountActions = AccountActions({}, {}, {}, {}, {}, {})

    @Test fun contulMeu() = shot("cont-6-contul-meu", Role.ADULT) {
        AccountContent(AccountState.Mine("ioana.pop"), null, accountActions) {}
    }

    @Test fun contulMeuFaraCont() = shot("cont-6-contul-meu-fara-cont", Role.ELDER) {
        AccountContent(AccountState.None, null, accountActions) {
            AccountFormContent(AccountForm("maria.pop", "parola-mea-1", "parola-mea-1"), {}, {}, {}, {}, {})
        }
    }

    @Test fun contulCopilului() = shot("cont-7-contul-copilului", Role.MINOR) {
        AccountContent(AccountState.Managed("andrei.pop"), null, accountActions) {}
    }

    @Test fun dispozitive() = shot("cont-8-unde-sunt-conectat", Role.ADULT) {
        DevicesContent(
            listOf(
                MyDeviceOut("d-1", LoginKind.PHONE, "Samsung SM-A546B", true, null, "2026-12-01T10:00:00Z"),
                MyDeviceOut("d-2", LoginKind.PHONE, "Xiaomi 12", false, "2026-12-10T08:30:00Z", "2026-11-02T18:00:00Z"),
                MyDeviceOut("d-3", LoginKind.WEB, "Chrome pe Windows", false, null, "2026-11-20T09:00:00Z"),
            ),
            null, {}, {},
        )
    }

    @Test fun setariFaraCont() = shot("cont-9-setari-fara-cont", Role.ADULT, Routes.settings) {
        SettingsContent(SettingsProfile(Pop.ioana.id, "Ioana", "Familia Pop"), false, null, {}, {}, needsAccount = true)
    }

    // ---------------------------------------------------------------- familia mea: invitații, numele și rolul meu
    private val invites = listOf(
        InviteItem("BUNIC23456", Role.ELDER, "Bunicul Ion", "2026-12-20T10:00:00Z"),
        InviteItem("ELENA56789", Role.ADULT, "Elena", null),
    )

    @Test fun familiaInvitatii() = shot("familie-4-invitatii-si-eu", Role.ADULT, Routes.family) {
        FamilyContent(Pop.family, Pop.ioana, null, null, {}, invites = invites, actions = FamilyActions())
    }

    @Test fun familiaMembru() = shot("familie-5-membru", Role.ADULT) {
        Box(Modifier.fillMaxSize()) { MemberSheetContent(Pop.maria, {}, {}) }
    }
}

/** Desenează un ecran în build/capturi/<nume>.png, cu tema rolului și, dacă e cazul, cu meniul de jos. */
internal fun shot(name: String, role: Role, tab: String? = null, fontScale: Float = 1f, content: @Composable () -> Unit) =
    captureRoboImage("build/capturi/$name.png") {
        val tabs = tabsFor(role, kidsAvailable = true)
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(density.density, fontScale),
            LocalTabRoutes provides tabs.map { it.route }.toSet(),
        ) {
            VatraTheme(role) {
                Surface(Modifier.fillMaxSize()) {
                    Column {
                        Box(Modifier.weight(1f)) { content() }
                        if (tab != null) BottomBar(tabs, tab, onSelect = {})
                    }
                }
            }
        }
    }
