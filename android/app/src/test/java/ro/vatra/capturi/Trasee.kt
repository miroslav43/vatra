package ro.vatra.capturi

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import ro.vatra.app.MainActivity
import ro.vatra.core.Session
import ro.vatra.core.model.AcceptResponse
import ro.vatra.core.model.FamilyOut
import ro.vatra.core.model.MemberOut
import ro.vatra.core.model.PersonRef
import ro.vatra.sensors.share.ShareActivity

/** Aplicația adevărată (MainActivity, navigarea, sesiunea), fără server: pornește și se poate umbla prin ea. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xhdpi")
class Trasee {

    @get:Rule val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    private fun start(member: MemberOut?, helpers: List<PersonRef> = emptyList()) {
        scenario?.close()
        runBlocking {
            Session.clear()
            if (member != null) Session.save(AcceptResponse("token-de-proba", member, FamilyOut("f-pop", "Familia Pop"), helpers, emptyList()))
        }
        // Același intent ca MainActivity.cleanIntent(): altfel ActivityScenario nu mai recunoaște activitatea și așteaptă degeaba.
        val app = ApplicationProvider.getApplicationContext<Context>()
        scenario = ActivityScenario.launch(Intent(app, MainActivity::class.java))
    }

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    private fun click(text: String) = compose.onNodeWithText(text).performClick()

    /** O filă din bara de jos: titlul mare al ecranului poate avea același text („Acasă”, „Scut”). */
    private fun tab(text: String) =
        compose.onNode(hasText(text) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()

    /** În aplicație îl pornește manifestul (androidx.startup); aici nu rulează. */
    @Before fun workManager() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
    }

    @After fun close() { scenario?.close() }

    /** Toate într-un singur test: DataStore e un singleton și nu suportă o a doua pornire a aplicației în același proces. */
    @Test fun toateRolurile() {
        faraSesiune()
        parintele()
        copilul()
        bunica()
    }

    private fun faraSesiune() {
        start(null)
        waitFor("Bine ai venit în Vatra")
        compose.onNodeWithText("Am un cod de invitație").performScrollTo().performClick()
        waitFor("Codul de invitație")
        compose.onNodeWithText("Intră în familie").assertIsNotEnabled()
    }

    private fun parintele() {
        start(Pop.ioana)
        waitFor("Ce poți face")
        click("Setări"); waitFor("Confidențialitate")
        click("Jurnal"); waitFor("Înapoi")
        click("Înapoi"); waitFor("Confidențialitate")
        click("Ce se trimite despre mine"); waitFor("Ce conține fiecare semnal")
        click("Înapoi"); waitFor("Confidențialitate")
        click("Ore de liniște"); waitFor("Înapoi")
        click("Înapoi"); waitFor("Confidențialitate")
        click("Planuri"); waitFor("Planurile noastre")
        tab("Acasă"); waitFor("Ce poți face")
        compose.onNodeWithText("Verifică un mesaj").performScrollTo().performClick()
        waitFor("Alege o captură de ecran")
        compose.onNode(hasText("Lipește mesajul aici")).performTextInput("Mama, mi-am schimbat numărul, trimite bani")
        click("Verifică")
        compose.waitForIdle()
        scenario!!.onActivity { activity ->
            val intent = shadowOf(activity).nextStartedActivity
            assertEquals(ShareActivity::class.java.name, intent.component?.className)
            assertEquals(Intent.ACTION_SEND, intent.action)
            assertEquals("Mama, mi-am schimbat numărul, trimite bani", intent.getStringExtra(Intent.EXTRA_TEXT))
        }
    }

    private fun copilul() {
        start(Pop.andrei)
        waitFor("Verifică un mesaj")
        tab("Familia"); waitFor("Familia mea")
        click("Setări"); waitFor("Scutul și pe laptop")
        click("Scutul și pe laptop"); waitFor("Înapoi")
        click("Înapoi"); waitFor("Scutul și pe laptop")
        tab("Scut"); waitFor("Verifică un mesaj")
    }

    private fun bunica() {
        start(Pop.maria, listOf(PersonRef(Pop.andrei.id, "Andrei")))
        waitFor("Ajutor acum")
        // „Sună pe cineva” arată contactele, dar NU trimite nicio cerere.
        compose.onNodeWithText("Sună pe cineva").performScrollTo().performClick()
        waitFor("Trimite cererea de ajutor")
        compose.onNodeWithText("Sună la 112").assertIsDisplayed()
        click("Înapoi"); waitFor("Ajutor acum")
        // Butonul roșu o trimite.
        click("Ajutor acum"); waitFor("Sună pe cineva acum")
        waitFor("Cererea ta: În așteptare")
    }
}
