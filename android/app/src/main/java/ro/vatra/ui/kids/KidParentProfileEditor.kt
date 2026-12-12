package ro.vatra.ui.kids

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import ro.vatra.core.model.Avoid
import ro.vatra.core.model.KidProfilesOut
import ro.vatra.core.model.ParentProfile
import ro.vatra.core.model.Trait
import ro.vatra.core.net.Net
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.ConfirmDialog
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.VatraField
import ro.vatra.ui.theme.VatraScreen

private val AGES = 2..17
private const val AGE_DIGITS = 2
private const val TEXT_MAX_LENGTH = 500
private const val NOTES_MAX_LENGTH = 1000

/** Ce a scris părintele până acum, păstrat la rotire. null: nu scrie acum. */
internal val ParentDraftSaver = Saver<ParentProfile?, String>(
    save = { draft -> draft?.let { Net.json.encodeToString(ParentProfile.serializer(), it) } },
    restore = { Net.json.decodeFromString(ParentProfile.serializer(), it) },
)

/**
 * Formularul „Ce știi tu”. Ciorna stă la cel care îl deschide: o eroare de rețea sau o rotire nu pierde textul, iar
 * ieșirea întreabă întâi dacă s-a schimbat ceva față de [saved].
 */
@Composable
internal fun ParentProfileEditor(
    kidId: String,
    saved: ParentProfile?,
    draft: ParentProfile,
    onDraft: (ParentProfile) -> Unit,
    onSaved: (KidProfilesOut) -> Unit,
    onLeave: () -> Unit,
) {
    val actions = rememberKidActions()
    var confirmLeave by remember { mutableStateOf(false) }
    // Cât se salvează, ecranul așteaptă răspunsul: altfel n-ar mai ști nimeni dacă a ajuns.
    val leave: () -> Unit = {
        when {
            actions.busy -> Unit
            draft != (saved ?: ParentProfile()) -> confirmLeave = true
            else -> onLeave()
        }
    }
    BackHandler(onBack = leave)
    if (confirmLeave) {
        ConfirmDialog(
            title = "Ieși fără să salvezi?",
            text = "Ce ai schimbat acum se pierde.",
            confirm = "Ieși",
            onConfirm = onLeave,
            onDismiss = { confirmLeave = false },
            destructive = true,
        )
    }

    VatraScreen(title = "Ce știi tu", onBack = leave) {
        SectionNote("Completezi doar ce vrei. ${KidAgentTexts.KID_KNOWS}")
        ProfileFields(draft, enabled = !actions.busy, onDraft = onDraft)
        actions.error?.let { MessageBox(it, MessageKind.ERROR) }
        val missing = missing(draft)
        BigButton(
            text = if (actions.busy) "Se salvează…" else missing ?: "Salvează profilul",
            enabled = !actions.busy && missing == null,
            onClick = {
                actions.run(null, {
                    kidCall("profilul scris de părinte") { saveParentProfile(kidId, draft.trimmed()) }
                }, onSaved)
            },
        )
        if (actions.busy) {
            SectionNote("Poate dura jumătate de minut: Vatra compară ce ai scris cu ce vede ea.")
        } else {
            SmallLink("Renunț", onClick = leave)
        }
    }
}

@Composable
private fun ProfileFields(draft: ParentProfile, enabled: Boolean, onDraft: (ParentProfile) -> Unit) {
    VatraField(
        value = draft.age?.toString().orEmpty(),
        onValueChange = { typed -> onDraft(draft.copy(age = typed.filter { it in '0'..'9' }.take(AGE_DIGITS).toIntOrNull())) },
        label = "Vârsta",
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
    LongField("Ce îi place", draft.likes, enabled) { onDraft(draft.copy(likes = it)) }
    LongField("Ce vrei să încurajezi", draft.encourage, enabled) { onDraft(draft.copy(encourage = it)) }

    SectionTitle("Ce să evite")
    GroupedList {
        Avoid.entries.forEachIndexed { index, avoid ->
            if (index > 0) RowDivider(inset = false)
            CheckRow(avoid.label, checked = avoid in draft.avoid, enabled = enabled) { checked ->
                onDraft(draft.copy(avoid = Avoid.entries.filter { if (it == avoid) checked else it in draft.avoid }))
            }
        }
    }
    LongField("Ce să mai evite", draft.avoidMore, enabled) { onDraft(draft.copy(avoidMore = it)) }
    LongField("Ce îl sperie sau îl supără", draft.sensitive, enabled) { onDraft(draft.copy(sensitive = it)) }

    SectionTitle("Trăsături")
    GroupedList {
        Trait.entries.forEachIndexed { index, trait ->
            if (index > 0) RowDivider(inset = false)
            NoteRow {
                TraitPicker(trait, draft.traits[trait], enabled) { level ->
                    onDraft(draft.copy(traits = if (level == null) draft.traits - trait else draft.traits + (trait to level)))
                }
            }
        }
    }
    SectionNote("Alege doar ce știi sigur. ${KidAgentTexts.NOT_GRADES}")
    LongField("Altceva de știut", draft.notes, enabled, NOTES_MAX_LENGTH) { onDraft(draft.copy(notes = it)) }
}

@Composable
private fun LongField(label: String, value: String, enabled: Boolean, max: Int = TEXT_MAX_LENGTH, onChange: (String) -> Unit) {
    VatraField(
        value = value,
        onValueChange = { onChange(it.take(max)) },
        label = label,
        enabled = enabled,
        minLines = 2,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
    if (value.length >= max) SectionNote("Ai ajuns la limita de $max de caractere.")
}

/** Ce oprește salvarea, scris chiar pe buton; null când se poate salva. */
private fun missing(draft: ParentProfile): String? = when {
    draft.age != null && draft.age !in AGES -> "Vârsta: între ${AGES.first} și ${AGES.last} ani"
    draft.trimmed() == ParentProfile() -> "Completează măcar un câmp"
    else -> null
}

private fun ParentProfile.trimmed() = copy(
    likes = likes.trim(),
    encourage = encourage.trim(),
    avoidMore = avoidMore.trim(),
    sensitive = sensitive.trim(),
    notes = notes.trim(),
)
