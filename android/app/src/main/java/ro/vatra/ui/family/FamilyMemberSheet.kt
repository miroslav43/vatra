package ro.vatra.ui.family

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
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.MenuRow
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens

/**
 * Ce poate face un adult pentru alt om din familie (nu pentru un copil: pe el îl administrează tutorele, din „Copiii
 * mei”). [onMakeAdult] e null dacă omul e deja adult.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemberSheet(member: MemberOut, onDismiss: () -> Unit, onMakeAdult: (() -> Unit)?, onRemove: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = VatraColors.Canvas) {
        MemberSheetContent(member, onMakeAdult, onRemove)
    }
}

@Composable
fun MemberSheetContent(member: MemberOut, onMakeAdult: (() -> Unit)?, onRemove: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = VatraDimens.ScreenPadding).padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(member.displayName, member.id, size = 72.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(member.displayName, style = MaterialTheme.typography.headlineSmall)
            Text(
                roleLabel(member.role),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        GroupedList {
            if (onMakeAdult != null) {
                MenuRow(
                    "Dă-i rolul de adult",
                    R.drawable.ic_person_add,
                    onMakeAdult,
                    detail = "Poate invita oameni și poate fi tutorele unui copil",
                )
                RowDivider()
            }
            MenuRow("Scoate din familie", R.drawable.ic_close, onRemove, tint = VatraColors.Danger)
        }
        SectionNote(
            "Poți scoate doar un om care n-a mai folosit Vatra de 7 zile: un telefon pierdut sau un profil dublat.",
        )
    }
}
