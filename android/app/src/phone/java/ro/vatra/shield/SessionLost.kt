package ro.vatra.shield

import android.content.Context

/** Serverul nu mai recunoaște dispozitivul (401). Pe telefon nu se șterge nimic: omul hotărăște din aplicație. */
@Suppress("UNUSED_PARAMETER")   // varianta tv are nevoie de context
internal suspend fun onSessionLost(context: Context) = Unit
