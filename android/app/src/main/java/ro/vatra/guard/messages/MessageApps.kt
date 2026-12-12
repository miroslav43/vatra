package ro.vatra.guard.messages

import android.content.Context
import android.os.SystemClock
import android.provider.Telephony

/**
 * Aplicațiile prin care cineva îi poate scrie copilului. Notificările oricărei alte aplicații nu se citesc deloc.
 *
 * Pachetele au fost căutate pe 12.12.2026 în Google Play. Cele cu o notă în paranteză nu au pagină acolo: numele lor sunt
 * din liste publice (APKMirror, Mixrank, Samsung Knox), iar cel marcat „neconfirmat” se verifică pe un telefon.
 */
internal object MessageApps {

    private val PACKAGES = setOf(
        "com.whatsapp",                         // WhatsApp
        "com.whatsapp.w4b",                     // WhatsApp Business
        "com.facebook.orca",                    // Messenger
        "com.facebook.mlite",                   // Messenger Lite (nu mai e în Play)
        "com.facebook.katana",                  // Facebook
        "com.facebook.lite",                    // Facebook Lite, cu mesajele în aceeași aplicație
        "com.instagram.android",                // Instagram
        "com.instagram.lite",                   // Instagram Lite
        "com.instagram.barcelona",              // Threads
        "com.snapchat.android",                 // Snapchat
        "com.zhiliaoapp.musically",             // TikTok
        "com.ss.android.ugc.trill",             // TikTok, varianta pentru Asia (nu e în Play din Europa)
        "com.tiktok.lite.go",                   // TikTok Lite
        "org.telegram.messenger",               // Telegram
        "org.telegram.messenger.web",           // Telegram, luat de pe site-ul lor (nu e în Play)
        "org.thunderdog.challegram",            // Telegram X
        "com.discord",                          // Discord
        "org.thoughtcrime.securesms",           // Signal
        "com.viber.voip",                       // Viber
        "com.google.android.apps.messaging",    // Mesaje Google (SMS)
        "com.samsung.android.messaging",        // Mesaje Samsung (vine cu telefonul)
        "com.android.mms",                      // Mesaje pe Xiaomi și altele (neconfirmat)
        "com.roblox.client",                    // Roblox
        "com.google.android.apps.dynamite",     // Google Chat
        "com.microsoft.teams",                  // Teams, folosit de școli
        "kik.android",                          // Kik
        "co.yellw.yellowapp",                   // Yubo
        "info.wizzapp",                         // Wizz
        "com.azarlive.android",                 // Azar
        "com.imo.android.imoim",                // imo
        "com.bereal.ft",                        // BeReal
        "jp.naver.line.android",                // LINE
        "com.tencent.mm",                       // WeChat
        "com.vkontakte.android",                // VK
        "com.twitter.android",                  // X
        "com.reddit.frontpage",                 // Reddit
    )

    private const val SMS_APP_CHECK_MS = 10 * 60 * 1000L

    private var smsApp: String? = null
    private var smsAppCheckedAt: Long? = null

    /** Chemată pe firul principal la fiecare notificare din telefon, deci fără nimic lent. */
    fun isWatched(context: Context, packageName: String): Boolean =
        packageName in PACKAGES || packageName == defaultSmsApp(context)

    /** Aplicația de SMS aleasă pe telefon; se poate schimba, deci o mai întrebăm din când în când. */
    private fun defaultSmsApp(context: Context): String? {
        val now = SystemClock.elapsedRealtime()
        val checked = smsAppCheckedAt
        if (checked == null || now - checked > SMS_APP_CHECK_MS) {
            smsApp = Telephony.Sms.getDefaultSmsPackage(context)
            smsAppCheckedAt = now
        }
        return smsApp
    }
}
