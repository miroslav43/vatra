package ro.vatra.ui.family

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ro.vatra.R
import ro.vatra.core.Session
import ro.vatra.core.model.ConsentOut
import ro.vatra.core.model.MAX_HELPERS
import ro.vatra.core.model.MemberOut
import ro.vatra.core.model.MyFamilyResponse
import ro.vatra.core.model.PersonRef
import ro.vatra.ui.availability.helperTimeNote
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.EmptyState
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.PhoneDialog
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult

/**
 * „Oamenii mei de sprijin”: alegi din familie (fără tine), ordinea = cine e anunțat primul, salvezi cu
 * `PUT /me/helpers` (apoi lista locală din Session se actualizează). Pentru fiecare om salvat:
 * comutatorul acordului (`POST`/`PUT /me/consents`) și numărul de telefon, ținut doar pe telefon.
 * Se pune în coloana unui ecran (VatraScreen); [onOpenConsents] duce la „Ce se trimite despre mine”.
 * Cu [onDone] (pasul din onboarding): „Mai departe” apare doar după salvare, ca alegerile să nu se piardă.
 * [guardianNames]: tutorii copilului, arătați primii în lista de alegere. [explicitSkip] (la un copil): pasul nu se
 * sare din greșeală; copilul salvează sau apasă clar „Nu vreau acum”, după o explicație.
 * Un copil fără telefon nu poate fi om de sprijin: nu apare în listă.
 */
@Composable
fun HelpersEditor(
    onOpenConsents: (() -> Unit)? = null,
    onDone: (() -> Unit)? = null,
    guardianNames: List<String> = emptyList(),
    explicitSkip: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    var me by remember { mutableStateOf<MemberOut?>(null) }
    var family by remember { mutableStateOf<MyFamilyResponse?>(null) }
    var consents by remember { mutableStateOf<List<ConsentOut>>(emptyList()) }
    var saved by remember { mutableStateOf<List<PersonRef>>(emptyList()) }
    var chosen by remember { mutableStateOf<List<PersonRef>>(emptyList()) }
    var phones by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var busyFor by remember { mutableStateOf<String?>(null) }
    var askPhone by remember { mutableStateOf<PersonRef?>(null) }
    var confirmRemoved by remember { mutableStateOf<List<PersonRef>>(emptyList()) }
    var confirmSkip by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        me = Session.member()
        when (val result = loadFamily()) {
            is UiResult.Ok -> {
                family = result.value
                saved = result.value.helpers
                chosen = result.value.helpers
            }
            is UiResult.Error -> error = result.message
        }
        when (val result = loadConsents()) {
            is UiResult.Ok -> consents = result.value
            is UiResult.Error -> error = error ?: result.message
        }
    }
    LaunchedEffect(chosen) { phones = chosen.associate { person -> person.id to Session.phone(person.id) } }

    val save: () -> Unit = {
        scope.launch {
            saving = true
            when (val result = saveHelpers(chosen)) {
                is UiResult.Ok -> {
                    saved = result.value
                    chosen = result.value
                    error = null
                    notice = if (result.value.isEmpty()) "Am salvat. Nu ai ales pe nimeni." else "Am salvat."
                    (loadConsents() as? UiResult.Ok)?.let { consents = it.value }
                }
                is UiResult.Error -> error = result.message
            }
            saving = false
        }
    }
    val changeConsent: (PersonRef, Boolean) -> Unit = { person, autoSend ->
        scope.launch {
            busyFor = person.id
            when (val result = setAutoSend(activeHelpGrant(consents, person.id), person.id, autoSend)) {
                is UiResult.Ok -> {
                    consents = withConsent(consents, result.value)
                    error = null
                }
                is UiResult.Error -> error = result.message
            }
            busyFor = null
        }
    }

    val changeSummary: (PersonRef, Boolean) -> Unit = { person, on ->
        scope.launch {
            busyFor = person.id
            when (val result = setSummary(activeSummaryGrant(consents, person.id), person.id, on)) {
                is UiResult.Ok -> {
                    result.value?.let { updated -> consents = withConsent(consents, updated) }
                    error = null
                }
                is UiResult.Error -> error = result.message
            }
            busyFor = null
        }
    }

    val currentFamily = family
    if (currentFamily == null) {
        val loadError = error
        if (loadError == null) {
            LoadingBlock()
        } else {
            MessageBox(loadError, MessageKind.ERROR)
            onDone?.let { SecondaryButton(text = "Mai departe", onClick = it) }
        }
        return
    }
    Text(
        "„Ajutor acum” îi anunță pe toți deodată. O cerere de ajutor ajunge întâi la primul din listă; dacă nu " +
            "răspunde, la următorul.",
        style = MaterialTheme.typography.bodyLarge,
    )
    error?.let { MessageBox(it, MessageKind.ERROR) }
    notice?.let { MessageBox(it, MessageKind.SUCCESS) }
    if (chosen.isEmpty()) EmptyState(R.drawable.ic_favorite, "Încă nu ai ales pe nimeni", "Alege pe cine să anunțăm când ai nevoie de ajutor.")
    chosen.forEachIndexed { index, person ->
        HelperCard(
            person = person,
            position = index + 1,
            count = chosen.size,
            saved = saved.any { it.id == person.id },
            grant = activeHelpGrant(consents, person.id),
            phone = phones[person.id],
            busy = busyFor == person.id || saving,
            actions = HelperCardActions(
                onMove = { delta -> chosen = moved(chosen, index, delta); notice = null },
                onRemove = { chosen = chosen.filterNot { it.id == person.id }; notice = null },
                onAutoSend = { value -> changeConsent(person, value) },
                onAllowManual = { changeConsent(person, false) },
                onPhone = { askPhone = person },
                // principiul 6: despre un minor nu pleacă rezumate
                onSummary = if (me?.isMinor == true) null else { on -> changeSummary(person, on) },
            ),
            timeNote = currentFamily.helperTimes.firstOrNull { it.id == person.id }?.let { helperTimeNote(it) },
            summary = activeSummaryGrant(consents, person.id),
        )
    }
    CandidateList(
        currentFamily,
        myId = me?.id,
        chosen = chosen,
        guardianNames = guardianNames,
        onAdd = { person -> chosen = chosen + person; notice = null },
    )
    val dirty = chosen.map { it.id } != saved.map { it.id }
    when {
        saving -> LoadingBlock("Salvez…")
        explicitSkip && onDone != null -> {
            if (dirty) {
                BigButton(text = "Salvează", onClick = {
                    val removed = saved.filter { old -> chosen.none { it.id == old.id } }
                    if (removed.isEmpty()) save() else confirmRemoved = removed
                })
            } else if (saved.isNotEmpty()) {
                BigButton(text = "Mai departe", onClick = onDone)
            }
            if (saved.isEmpty() || dirty) SecondaryButton(text = "Nu vreau acum", onClick = { confirmSkip = true })
        }
        dirty -> {
            BigButton(text = "Salvează", onClick = {
                val removed = saved.filter { old -> chosen.none { it.id == old.id } }
                if (removed.isEmpty()) save() else confirmRemoved = removed
            })
            onDone?.let { SmallLink("Sar peste acest pas", onClick = it) }
        }
        onDone != null -> BigButton(text = if (saved.isEmpty()) "Mai târziu" else "Mai departe", onClick = onDone)
    }
    onOpenConsents?.let { SmallLink("Ce se trimite despre mine", onClick = it) }

    askPhone?.let { person ->
        PhoneDialog(
            personName = person.displayName,
            memberId = person.id,
            onDismiss = { askPhone = null },
            onSaved = { phone ->
                phones = phones + (person.id to phone)
                askPhone = null
            },
        )
    }
    if (confirmSkip) {
        ConfirmDialog(
            title = "Fără oameni de sprijin?",
            text = "„Ajutor acum” îți va arăta doar numerele 116 111 și 112. Poți alege oameni oricând, din Setări.",
            confirm = "Da, nu vreau acum",
            onConfirm = { onDone?.invoke() },
            onDismiss = { confirmSkip = false },
        )
    }
    if (confirmRemoved.isNotEmpty()) {
        RemovalDialog(
            removed = confirmRemoved,
            onConfirm = { confirmRemoved = emptyList(); save() },
            onDismiss = { confirmRemoved = emptyList() },
        )
    }
}

/**
 * Membrii familiei care se pot adăuga (fără mine, fără cei aleși deja, fără un copil fără telefon), cât e loc în
 * listă. Tutorii copilului, după nume, sunt primii.
 */
@Composable
private fun CandidateList(
    family: MyFamilyResponse,
    myId: String?,
    chosen: List<PersonRef>,
    guardianNames: List<String>,
    onAdd: (PersonRef) -> Unit,
) {
    val candidates = family.members
        .filter { member -> member.id != myId && member.hasPhone && chosen.none { it.id == member.id } }
        .sortedBy { member -> if (member.displayName in guardianNames) 0 else 1 }
        .map { PersonRef(id = it.id, displayName = it.displayName) }
    when {
        family.members.size <= 1 -> SectionNote("Deocamdată ești singur în familie. Când intră și alții, îi poți alege aici.")
        chosen.size >= MAX_HELPERS -> SectionNote("Poți alege cel mult $MAX_HELPERS oameni de sprijin.")
        candidates.isNotEmpty() -> {
            SectionTitle("Adaugă din familie")
            GroupedList {
                candidates.forEachIndexed { index, person ->
                    if (index > 0) RowDivider()
                    ListRow(
                        title = person.displayName,
                        detail = if (person.displayName in guardianNames) "Părintele sau tutorele tău" else null,
                        onClick = { onAdd(person) },
                        leading = { Avatar(person.displayName, person.id) },
                        trailing = {
                            Icon(
                                painterResource(R.drawable.ic_add),
                                contentDescription = "Adaugă",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp),
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun RemovalDialog(removed: List<PersonRef>, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val names = joinNames(removed.map { it.displayName })
    val verb = if (removed.size == 1) "nu mai primește" else "nu mai primesc"
    ConfirmDialog(
        title = "Scoți din listă?",
        text = "$names $verb cererile tale de ajutor și nici „Ajutor acum”.",
        confirm = "Da, salvează",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        destructive = true,
    )
}

/** „Andrei”, „Andrei și Ioana”, „Andrei, Ioana și Mihai”. */
private fun joinNames(names: List<String>): String = when (names.size) {
    0 -> ""
    1 -> names.first()
    else -> names.dropLast(1).joinToString(", ") + " și " + names.last()
}
