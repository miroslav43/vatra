package ro.vatra.ui.helper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.core.model.MemberOut
import ro.vatra.core.model.Role
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.MenuRow
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens

/** Ce pot face pentru un om din familie: îl sun, îi schimb numărul, îi propun un plan, zona copilului. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonSheet(
    member: MemberOut,
    detail: String,
    onDismiss: () -> Unit,
    onCall: (() -> Unit)?,
    onChangePhone: () -> Unit,
    onProposePlan: () -> Unit,
    onKidZone: (() -> Unit)?,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = VatraColors.Canvas) {
        PersonSheetContent(member, detail, onCall, onChangePhone, onProposePlan, onKidZone)
    }
}

@Composable
fun PersonSheetContent(
    member: MemberOut,
    detail: String,
    onCall: (() -> Unit)?,
    onChangePhone: () -> Unit,
    onProposePlan: () -> Unit,
    onKidZone: (() -> Unit)?,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = VatraDimens.ScreenPadding).padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(member.displayName, member.id, size = 72.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(member.displayName, style = MaterialTheme.typography.headlineSmall)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // onCall null: copilul nu e pe niciun telefon, deci nu are cum să fie sunat.
        if (onCall != null) {
            BigButton(RomanianNames.callNow(member.displayName), onClick = onCall, icon = R.drawable.ic_call_fill)
        }
        val kidZone = member.role == Role.MINOR && onKidZone != null
        GroupedList {
            if (kidZone && onKidZone != null) {
                MenuRow("Zona copilului", R.drawable.ic_face, onKidZone, detail = "Televizor, browser, cereri de voie")
            }
            // Cu cine nu poți vorbi (un copil fără telefon), nu faci planuri și nu-i salvezi numărul.
            if (member.hasPhone) {
                if (kidZone) RowDivider()
                MenuRow("Propune un plan", R.drawable.ic_event, onProposePlan)
                RowDivider()
                MenuRow(
                    "Schimbă numărul de telefon",
                    R.drawable.ic_call,
                    onChangePhone,
                    detail = "Rămâne doar pe telefonul tău",
                )
            }
        }
    }
}
