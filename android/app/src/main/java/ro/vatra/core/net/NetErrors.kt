package ro.vatra.core.net

import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException

/** Mesaje pe înțeles pentru UI, din excepțiile de rețea. Nu conțin date din cerere. */
object NetErrors {

    /** Serverul nu mai recunoaște telefonul (401). Același text îl arată ecranul de intrare, după curățare. */
    const val SESSION_LOST = "Telefonul a fost scos din cont sau din familie. Intră din nou."

    fun userMessage(error: Throwable): String = when (error) {
        is HttpException -> httpMessage(error.code())
        is IOException -> "Nu am putut ajunge la server. Verifică internetul și încearcă din nou."
        is SerializationException -> "Serverul a răspuns într-un fel pe care nu îl înțeleg. Încearcă din nou."
        is IllegalArgumentException -> "Datele introduse nu sunt corecte."
        else -> "A apărut o eroare neașteptată. Încearcă din nou."
    }

    private fun httpMessage(code: Int): String = when (code) {
        400, 422 -> "Cererea nu este corectă."
        401 -> SESSION_LOST
        403 -> "Nu ai acces la această informație."
        404 -> "Nu am găsit ce ai cerut."
        409 -> "Cererea a fost deja trimisă."
        501 -> "Funcția nu este gata încă pe server."
        in 500..599 -> "Serverul are o problemă. Încearcă din nou peste puțin timp."
        else -> "Serverul a răspuns cu eroarea $code."
    }
}
