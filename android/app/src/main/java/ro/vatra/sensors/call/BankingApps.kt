package ro.vatra.sensors.call

/**
 * Lista locală de aplicații bancare și de plăți folosite în România. Dacă una dintre ele vine în prim-plan
 * în timpul unui apel, telefonul trimite doar `{"type":"app_foreground","category":"banking"}`:
 * numele pachetului nu pleacă de pe telefon.
 *
 * Pachetele au fost luate din pagini publice de statistici despre aplicațiile din Google Play (Similarweb,
 * AppGoblin), consultate pe 12.12.2026, nu direct din magazin; cele marcate „neconfirmat” se verifică pe
 * telefonul de demo cu `adb shell pm list packages | grep -i <bancă>`. Prefixele acoperă și aplicațiile
 * secundare ale aceleiași bănci (de exemplu, aplicația pentru firme).
 */
internal object BankingApps {

    private val PACKAGES = setOf(
        "ro.btrl.pay",                               // Banca Transilvania, BT Pay (neconfirmat)
        "ro.bcr.georgego",                           // BCR, George România
        "ro.ing.mobile.banking.android.activity",    // ING Bank România, ING HomeBank
        "ro.raiffeisen.smartmobile",                 // Raiffeisen Bank, Smart Mobile
        "hr.asseco.android.jimba.cecro",             // CEC Bank, CEC Bank Mobile Banking
        "brd.bankingapp.android",                    // BRD, MyBRD Mobile / YOU BRD (de confirmat care)
        "hr.asseco.android.jimba.mUCI.ro",           // UniCredit Bank România, Mobile Banking
        "com.revolut.revolut",                       // Revolut
        "com.paypal.android.p2pmobile",              // PayPal
        "com.transferwise.android",                  // Wise
    )

    private val PREFIXES = listOf(
        "ro.btrl.",          // Banca Transilvania (BT Pay, BT Go)
        "ro.bcr.",           // BCR
        "ro.ing.",           // ING
        "ro.raiffeisen.",    // Raiffeisen
        "ro.brd.",           // BRD (neconfirmat)
        "com.revolut.",      // Revolut
    )

    fun isBanking(packageName: String): Boolean =
        packageName in PACKAGES || PREFIXES.any { packageName.startsWith(it) }
}
