package dz.bil.syscleaner

/** Pure rules: no Android classes, so they are unit-tested on the JVM. */
object Rules {
    private val PKG = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)*$")

    /** Removing or disabling these can boot-loop or lock the phone: always blocked. */
    val critical = setOf(
        "android", "com.deepcleaner.systempro", "dz.bil.syscleaner",
        "com.android.systemui", "com.android.settings", "com.android.phone", "com.android.shell",
        "com.android.server.telecom", "com.android.providers.telephony", "com.android.providers.settings",
        "com.android.providers.media", "com.android.providers.media.module", "com.google.android.providers.media.module",
        "com.android.providers.downloads", "com.android.providers.contacts", "com.android.externalstorage",
        "com.android.packageinstaller", "com.google.android.packageinstaller",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.google.android.gms", "com.google.android.gsf", "com.android.webview", "com.google.android.webview",
        "com.android.bluetooth", "com.android.nfc", "com.android.keychain", "com.android.certinstaller",
        "com.android.inputdevices", "com.android.networkstack", "com.google.android.networkstack",
        "com.miui.securitycenter", "com.samsung.android.incallui", "com.sec.android.app.launcher",
        "com.miui.home", "com.transsion.XOSLauncher", "com.transsion.hilauncher"
    )

    private val sensitiveParts = listOf(
        "com.android.", "provider", "framework", "telephony", "systemui", "launcher",
        "inputmethod", "security", "wifi", "ims", "overlay", "com.qualcomm", "com.mediatek"
    )

    private val bloat = setOf(
        "com.facebook.katana", "com.facebook.system", "com.facebook.appmanager", "com.facebook.services",
        "com.netflix.mediaclient", "com.netflix.partner.activation", "com.linkedin.android",
        "com.google.android.apps.tachyon", "com.google.android.videos", "com.google.android.apps.magazines",
        "com.google.android.apps.youtube.music", "com.google.android.apps.subscriptions.red",
        "com.miui.analytics", "com.miui.msa.global", "com.miui.bugreport", "com.miui.yellowpage",
        "com.xiaomi.glgm", "com.xiaomi.mipicks", "com.mi.globalbrowser", "com.miui.player",
        "com.samsung.android.bixby.agent", "com.samsung.android.game.gamehome", "com.samsung.android.app.spage",
        "com.samsung.android.arzone", "com.heytap.browser", "com.heytap.market",
        "com.transsnet.store", "com.afmobi.boomplayer", "com.transsnet.phoenix", "com.talpa.share",
        "com.zhiliaoapp.musically", "com.booking", "com.amazon.mShop.android.shopping"
    )

    private val oemPrefixes = listOf(
        "com.samsung.", "com.sec.", "com.miui.", "com.xiaomi.", "com.mi.", "com.oppo.", "com.coloros.", "com.heytap.",
        "com.realme.", "com.oneplus.", "com.vivo.", "com.bbk.", "com.iqoo.", "com.huawei.", "com.hihonor.",
        "com.transsion.", "com.transsnet.", "com.talpa.", "com.infinix.", "com.tecno.", "com.itel.",
        "com.motorola.", "com.sonymobile.", "com.asus.", "com.nokia.", "com.hmdglobal."
    )

    fun validPackage(p: String) = PKG.matches(p)
    fun isGoogle(p: String) = p.startsWith("com.google.") || p == "com.android.vending" || p == "com.android.chrome"
    fun isOem(p: String) = oemPrefixes.any { p.startsWith(it) }
    fun isBloat(p: String) = p in bloat
    fun isSensitive(p: String, system: Boolean) = system && !isBloat(p) && sensitiveParts.any { it in p }

    /** pm command for an action; null if the package name is not safe to put in a shell. */
    fun command(action: Action, pkg: String, user: Int): String? = if (!validPackage(pkg)) null else when (action) {
        Action.UNINSTALL -> "pm uninstall --user $user $pkg"
        Action.DISABLE -> "pm disable-user --user $user $pkg"
        Action.ENABLE -> "pm enable --user $user $pkg"
        Action.RESTORE -> "cmd package install-existing --user $user $pkg"
    }

    /** pm can print a failure and still exit 0, so check both. */
    fun succeeded(code: Int, out: String) =
        code == 0 && !out.contains("Failure") && !out.contains("Exception") && !out.contains("Error:")
}

enum class Action { UNINSTALL, DISABLE, ENABLE, RESTORE }
