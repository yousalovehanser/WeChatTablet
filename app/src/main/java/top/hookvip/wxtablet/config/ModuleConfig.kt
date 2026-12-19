package top.hookvip.wxtablet.config

import android.content.Context
import android.content.SharedPreferences
import de.robv.android.xposed.XSharedPreferences
import top.hookvip.wxtablet.BuildConfig
import java.io.File

/**
 * 模块配置（设置页 <-> 宿主进程之间的唯一数据源）。
 *
 * 设置页跑在模块自己的进程里，hook 跑在微信 / QQ 进程里，两边不是同一个 UID，
 * 普通 SharedPreferences 读不到。这里用 LSPosed 的 xposedsharedprefs：
 * manifest 里 `xposedsharedprefs=true` 后，模块的 SharedPreferences 会落到
 * `/data/misc/<模块包名>/shared_prefs/`，目标进程可以用 XSharedPreferences 读到。
 *
 * 读不到时（传统 Xposed、文件被清理、用户从未打开过设置页）一律回落到默认值，
 * 默认值与 1.0.5 里写死的常量完全一致，所以老用户升级后行为不变。
 */
object ModuleConfig {

    const val PREFS_NAME = "wxtablet_conf"

    // ---------------------------------------------------------------- key
    const val KEY_WECHAT_TABLET = "wechat_tablet_enabled"
    const val KEY_QQ_TABLET = "qq_tablet_enabled"
    const val KEY_QQ_SHIELD = "qq_shield_enabled"
    const val KEY_IDENTITY_SPOOF = "identity_spoof_enabled"
    const val KEY_SPOOF_USER_ID = "spoof_user_id"
    const val KEY_SPOOF_GUID = "spoof_guid_hex"
    const val KEY_SPOOF_ANDROID_ID = "spoof_android_id"
    const val KEY_SPOOF_MAC = "spoof_mac"
    const val KEY_SPOOF_QIMEI = "spoof_qimei"
    const val KEY_HIDDEN_PACKAGES = "extra_hidden_packages"
    const val KEY_LOG_LIMIT = "log_limit"
    const val KEY_QQ_SETTINGS_ENTRY = "qq_settings_entry"
    const val KEY_STRIP_TABLET = "strip_tablet_mode"
    const val KEY_OWN_SPOOF_ENABLED = "own_spoof_enabled"
    const val KEY_OWN_SPOOF_USER_ID = "own_spoof_user_id"
    const val KEY_OWN_SPOOF_GUID = "own_spoof_guid_hex"
    const val KEY_OWN_SPOOF_ANDROID_ID = "own_spoof_android_id"
    const val KEY_OWN_SPOOF_MAC = "own_spoof_mac"
    const val KEY_OWN_SPOOF_QIMEI = "own_spoof_qimei"

    // ------------------------------------------------------------ 默认值（= 1.0.5 写死的行为）
    const val DEF_WECHAT_TABLET = true
    const val DEF_QQ_TABLET = true
    const val DEF_QQ_SHIELD = true
    const val DEF_IDENTITY_SPOOF = true
    const val DEF_SPOOF_USER_ID = 999
    const val DEF_SPOOF_GUID = "3f7c1d2ab9e84506ac1e7b93d5f20c48"
    const val DEF_SPOOF_ANDROID_ID = "a94c1f7e03b8d265"
    const val DEF_SPOOF_MAC = "0a:1b:2c:3d:4e:5f"
    const val DEF_SPOOF_QIMEI = "6c1f9a45d8e3720b4a5c96f18d3e70b2a9f4"
    const val DEF_HIDDEN_PACKAGES = ""
    const val DEF_LOG_LIMIT = 400
    const val DEF_QQ_SETTINGS_ENTRY = true
    // 本机（自己设备，默认主 QQ user 0）设备指纹替换：默认关闭，值与分身默认值区分开
    const val DEF_STRIP_TABLET = false
    const val DEF_OWN_SPOOF_ENABLED = false
    const val DEF_OWN_SPOOF_USER_ID = 0
    const val DEF_OWN_SPOOF_GUID = "8d4e6f1a2b3c4d5e6f7a8b9c0d1e2f3a"
    const val DEF_OWN_SPOOF_ANDROID_ID = "b3d5f7a90c1e2f46"
    const val DEF_OWN_SPOOF_MAC = "12:34:56:78:9a:bc"
    const val DEF_OWN_SPOOF_QIMEI = "7d2e4f6a8b0c1d3e5f7a9b1c2d4e6f8a0b2c4d6e"

    // ------------------------------------------------------------ 宿主进程里实际使用的值
    @Volatile var wechatTabletEnabled: Boolean = DEF_WECHAT_TABLET
    @Volatile var qqTabletEnabled: Boolean = DEF_QQ_TABLET
    @Volatile var qqShieldEnabled: Boolean = DEF_QQ_SHIELD
    @Volatile var identitySpoofEnabled: Boolean = DEF_IDENTITY_SPOOF
    @Volatile var spoofUserId: Int = DEF_SPOOF_USER_ID
    @Volatile var spoofGuidHex: String = DEF_SPOOF_GUID
    @Volatile var spoofAndroidId: String = DEF_SPOOF_ANDROID_ID
    @Volatile var spoofMac: String = DEF_SPOOF_MAC
    @Volatile var spoofQimei: String = DEF_SPOOF_QIMEI
    @Volatile var extraHiddenPackages: List<String> = emptyList()
    @Volatile var logLimit: Int = DEF_LOG_LIMIT
    @Volatile var qqSettingsEntryEnabled: Boolean = DEF_QQ_SETTINGS_ENTRY
    @Volatile var stripTabletMode: Boolean = DEF_STRIP_TABLET
    @Volatile var ownSpoofEnabled: Boolean = DEF_OWN_SPOOF_ENABLED
    @Volatile var ownSpoofUserId: Int = DEF_OWN_SPOOF_USER_ID
    @Volatile var ownSpoofGuidHex: String = DEF_OWN_SPOOF_GUID
    @Volatile var ownSpoofAndroidId: String = DEF_OWN_SPOOF_ANDROID_ID
    @Volatile var ownSpoofMac: String = DEF_OWN_SPOOF_MAC
    @Volatile var ownSpoofQimei: String = DEF_OWN_SPOOF_QIMEI

    @Volatile private var loaded = false

    /** 设置页用（模块独立安装 / LSPosed）：模块自己进程里的普通 SharedPreferences。 */
    fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * LSPatch 集成模式：模块被塞进宿主（QQ/微信）的 APK 里跑在宿主进程，
     * 宿主读不到“模块 App”的私有数据，也没有 /data/misc 那一套。
     * 所以配置直接存宿主自己的 SharedPreferences（同名文件），hook 也在同一进程里读。
     */
    fun hostPreferences(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun currentHostContext(): Context? {
        // ActivityThread.currentApplication()（普通 app 进程内可直接拿到 Application）
        runCatching {
            val at = Class.forName("android.app.ActivityThread")
            val thread = at.getMethod("currentActivityThread").invoke(null)
            val app = at.getMethod("getApplication").invoke(thread) as? Context
            if (app != null) return app
        }
        // Xposed 的 AndroidAppHelper
        runCatching {
            val helper = Class.forName("android.app.AndroidAppHelper")
            val app = helper.getMethod("currentApplication").invoke(null) as? Context
            if (app != null) return app
        }
        return null
    }

    @Volatile private var retryArmed = false

    /**
     * hook 入口调用；每个注入进程只读一次。
     * 如果此刻宿主 Context 还没建好（LSPatch 集成模式下 onHook 可能早于 Application 创建）导致读不到，
     * 就挂一个 Application.attach 的钩子，等宿主的 Application 一 attach 立刻重读一次。
     */
    fun load(force: Boolean = false) {
        if (loaded && !force) return
        loaded = true
        val raw = runCatching { readHostPrefs() }.getOrNull()
        if (raw.isNullOrEmpty()) {
            armAttachReload()
            return
        }
        applyValues(raw)
    }

    private fun armAttachReload() {
        if (retryArmed) return
        retryArmed = true
        runCatching {
            de.robv.android.xposed.XposedBridge.hookAllMethods(
                android.app.Application::class.java, "attach",
                object : de.robv.android.xposed.XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val ctx = param.thisObject as? android.content.Context ?: return
                        val all = runCatching {
                            ctx.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE).all
                        }.getOrNull()
                        if (!all.isNullOrEmpty()) applyValues(all)
                        else load(force = true)
                    }
                })
        }
    }

    private fun applyValues(values: Map<String, *>) {
        wechatTabletEnabled = values.bool(KEY_WECHAT_TABLET, DEF_WECHAT_TABLET)
        qqTabletEnabled = values.bool(KEY_QQ_TABLET, DEF_QQ_TABLET)
        qqShieldEnabled = values.bool(KEY_QQ_SHIELD, DEF_QQ_SHIELD)
        identitySpoofEnabled = values.bool(KEY_IDENTITY_SPOOF, DEF_IDENTITY_SPOOF)
        spoofUserId = values.int(KEY_SPOOF_USER_ID, DEF_SPOOF_USER_ID)
        spoofGuidHex = values.str(KEY_SPOOF_GUID, DEF_SPOOF_GUID).validGuidOr(DEF_SPOOF_GUID)
        spoofAndroidId = values.str(KEY_SPOOF_ANDROID_ID, DEF_SPOOF_ANDROID_ID).validHexOr(DEF_SPOOF_ANDROID_ID, 16)
        spoofMac = values.str(KEY_SPOOF_MAC, DEF_SPOOF_MAC).validMacOr(DEF_SPOOF_MAC)
        spoofQimei = values.str(KEY_SPOOF_QIMEI, DEF_SPOOF_QIMEI).validQimeiOr(DEF_SPOOF_QIMEI)
        extraHiddenPackages = values.str(KEY_HIDDEN_PACKAGES, DEF_HIDDEN_PACKAGES)
            .split(',', '\n', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        logLimit = values.int(KEY_LOG_LIMIT, DEF_LOG_LIMIT).coerceIn(0, 100000)
        qqSettingsEntryEnabled = values.bool(KEY_QQ_SETTINGS_ENTRY, DEF_QQ_SETTINGS_ENTRY)
        stripTabletMode = values.bool(KEY_STRIP_TABLET, DEF_STRIP_TABLET)
        ownSpoofEnabled = values.bool(KEY_OWN_SPOOF_ENABLED, DEF_OWN_SPOOF_ENABLED)
        ownSpoofUserId = values.int(KEY_OWN_SPOOF_USER_ID, DEF_OWN_SPOOF_USER_ID).coerceAtLeast(0)
        ownSpoofGuidHex = values.str(KEY_OWN_SPOOF_GUID, DEF_OWN_SPOOF_GUID).validGuidOr(DEF_OWN_SPOOF_GUID)
        ownSpoofAndroidId = values.str(KEY_OWN_SPOOF_ANDROID_ID, DEF_OWN_SPOOF_ANDROID_ID).validHexOr(DEF_OWN_SPOOF_ANDROID_ID, 16)
        ownSpoofMac = values.str(KEY_OWN_SPOOF_MAC, DEF_OWN_SPOOF_MAC).validMacOr(DEF_OWN_SPOOF_MAC)
        ownSpoofQimei = values.str(KEY_OWN_SPOOF_QIMEI, DEF_OWN_SPOOF_QIMEI).validQimeiOr(DEF_OWN_SPOOF_QIMEI)
    }

    // ------------------------------------------------------------ 读取实现
    private fun readHostPrefs(): Map<String, *> {
        // 0) LSPatch 集成模式：配置存在宿主自己的 SharedPreferences 里
        runCatching {
            val app = currentHostContext() ?: return@runCatching
            val all = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).all
            if (!all.isNullOrEmpty()) return all
        }
        // 1) LSPosed 远程偏好（推荐路径）
        runCatching {
            val x = XSharedPreferences(BuildConfig.APPLICATION_ID, PREFS_NAME)
            x.reload()
            val all = x.all
            if (!all.isNullOrEmpty()) return all
        }
        // 2) 直接读 xml（部分老版 LSPosed 不 hook 模块进程，但文件仍可读）
        runCatching {
            val xml = File("/data/misc/${BuildConfig.APPLICATION_ID}/shared_prefs/$PREFS_NAME.xml")
            if (xml.exists() && xml.canRead()) return parseSimpleXml(xml.readText())
        }
        return emptyMap<String, Any>()
    }

    /** 极简 prefs xml 解析：只需要 <boolean>/<string>/<int> 三种节点。 */
    private fun parseSimpleXml(text: String): Map<String, Any> {
        val out = HashMap<String, Any>()
        val node = Regex("<(boolean|string|int|long)\\s+name=\"([^\"]+)\"[^>]*>([^<]*)</")
        node.findAll(text).forEach { m ->
            out[m.groupValues[2]] = m.groupValues[3]
        }
        return out
    }

    private fun Map<String, *>.str(key: String, def: String): String = when (val v = this[key]) {
        is String -> v.takeIf { it.isNotBlank() } ?: def
        is Number -> v.toString()
        else -> def
    }

    private fun Map<String, *>.int(key: String, def: Int): Int = when (val v = this[key]) {
        is Number -> v.toInt()
        is String -> v.trim().toIntOrNull() ?: def
        else -> def
    }

    private fun Map<String, *>.bool(key: String, def: Boolean): Boolean = when (val v = this[key]) {
        is Boolean -> v
        is String -> when (v.trim().lowercase()) {
            "true", "1", "yes" -> true
            "false", "0", "no" -> false
            else -> def
        }
        else -> def
    }

    private fun String.validHexOr(def: String, len: Int): String =
        if (length == len && all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) lowercase() else def

    private fun String.validGuidOr(def: String): String = validHexOr(def, 32)

    private fun String.validMacOr(def: String): String =
        if (Regex("^([0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}$").matches(this)) lowercase() else def

    private fun String.validQimeiOr(def: String): String =
        if (length >= 16 && all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) lowercase() else def
}