package ro.vatra.ui.theme

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Ecran provizoriu pentru stub-urile din WP-00b: titlul ecranului și WP-ul care îl implementează. */
@Composable
fun StubScreen(title: String, owner: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(VatraDimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text("În lucru ($owner)", style = MaterialTheme.typography.bodyLarge)
    }
}
