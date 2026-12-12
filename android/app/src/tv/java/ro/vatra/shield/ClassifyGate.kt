package ro.vatra.shield

import android.content.Context
import ro.vatra.tv.TvStore

/**
 * Scutul televizorului poate porni înainte ca informarea să fie citită (părintele răspunde primul). Până la „Am
 * înțeles”, niciun nume de site nu pleacă la clasificat; listele de pe televizor blochează oricum.
 */
internal fun mayClassify(context: Context): Boolean {
    val store = TvStore(context)
    return store.policy()?.let(store::noticeShown) == true
}
