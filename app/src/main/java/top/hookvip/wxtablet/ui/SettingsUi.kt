package top.hookvip.wxtablet.ui

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import top.hookvip.wxtablet.BuildConfig
import top.hookvip.wxtablet.config.ModuleConfig
import java.security.SecureRandom

/**
 * 模块设置界面本体。只用系统控件、不引 appcompat/material。
 *
 * 两种承载方式共用这一份 UI：
 *  - [SettingsActivity]：模块作为独立 App 安装时（LSPosed / LSPatch 本地模式装了模块）从 Activity 打开；
 *  - [SettingsDialog]：LSPatch 集成模式下模块没有独立安装，直接在宿主（QQ）进程里弹 Dialog。
 *
 * 读写都落到构造时传入的 prefs：独立安装 = 模块自己的 SharedPreferences（LSPosed 会同步给目标进程）；
 * 集成模式 = 宿主自己的 SharedPreferences（hook 同进程直读）。
 */
class SettingsUi(
    private val context: Context,
    private val prefs: SharedPreferences,
    dark: Boolean = false,
    private val onSaved: (() -> Unit)? = null
) {

    private val dark: Boolean = dark

    private val supportsTablet = BuildConfig.FLAVOR != "nopad"
    private val supportsWeChat = !BuildConfig.APPLICATION_ID.endsWith(".qq") && supportsTablet
    private val supportsQq = BuildConfig.APPLICATION_ID != "top.hookvip.wxtablet"

    private lateinit var root: LinearLayout

    private var guidField: EditText? = null
    private var androidIdField: EditText? = null
    private var macField: EditText? = null
    private var qimeiField: EditText? = null
    private var userIdField: EditText? = null
    private var packageField: EditText? = null
    private var logLimitField: EditText? = null
    private var ownUserIdField: EditText? = null
    private var ownGuidField: EditText? = null
    private var ownAndroidIdField: EditText? = null
    private var ownMacField: EditText? = null
    private var ownQimeiField: EditText? = null

    private val random = SecureRandom()

    // ------------------------------------------------------------------ UI 构建
    private fun bg(): Int = if (dark) Color.parseColor("#1E1E1E") else Color.WHITE
    private fun fg(): Int = if (dark) Color.parseColor("#EEEEEE") else Color.parseColor("#111111")

    fun build(): View {
        val scroll = ScrollView(context)
        scroll.setBackgroundColor(bg())
        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg())
            setPadding(dp(20), dp(16), dp(20), dp(28))
        }
        scroll.addView(root)

        root.addView(header())

        if (supportsWeChat) {
            section("微信")
            switchRow(
                ModuleConfig.KEY_WECHAT_TABLET, ModuleConfig.DEF_WECHAT_TABLET,
                "强制平板模式",
                "登录页显示「同时在手机和平板上使用」；对 Tinker 热修复后依然生效。"
            )
        }

        if (supportsQq) {
            section("QQ")
            if (supportsTablet) {
                switchRow(
                    ModuleConfig.KEY_STRIP_TABLET, ModuleConfig.DEF_STRIP_TABLET,
                    "去掉平板模式",
                    "一键不做平板伪装（微信/QQ 都按手机客户端走），设备指纹替换、风控对抗、设置入口照常生效。" +
                        " 开了它下面的「QQ 平板模式」就不起作用；等于只想用其它功能、不想让 QQ 变平板时打开。"
                )
                switchRow(
                    ModuleConfig.KEY_QQ_TABLET, ModuleConfig.DEF_QQ_TABLET,
                    "QQ 平板模式",
                    "伪装成平板客户端（界面 + :MSF 认证双路径），手机端不会被顶号。只想去掉平板伪装时，把这一项关掉即可（风控/指纹/入口仍生效）。"
                )
            }
            switchRow(
                ModuleConfig.KEY_QQ_SETTINGS_ENTRY, ModuleConfig.DEF_QQ_SETTINGS_ENTRY,
                "在 QQ 设置页显示模块入口",
                "往 QQ 的「设置」页里插一条「模块设置」条目，点开直接进本页（与 QQ 自己的设置项同列）。"
                    + " 若你的 QQ 版本结构对不上，会自动退化成右下角悬浮按钮。"
            )
            switchRow(
                ModuleConfig.KEY_QQ_SHIELD, ModuleConfig.DEF_QQ_SHIELD,
                "QQ 设备风险对抗层",
                "拦截风控上报、抹平 root/hook/调试痕迹（包列表、文件、maps、系统属性、命令探针）。" +
                    "关掉后 QQ 会重新看到这些检测结果。"
            )
        }

        if (supportsQq) {
            section("本机设备指纹（修改自己设备）")
            switchRow(
                ModuleConfig.KEY_OWN_SPOOF_ENABLED, ModuleConfig.DEF_OWN_SPOOF_ENABLED,
                "修改本机设备指纹",
                "把自己这台设备（主 QQ，默认 user 0）的 guid / android_id / MAC / Qimei 换掉，让服务端认成一台新设备。" +
                    "同样只在内存里改写、不落盘；改完要强制停止 QQ（含 :MSF）重开。与分身指纹互相独立、可同时开。"
            )
            ownUserIdField = editRow(
                ModuleConfig.KEY_OWN_SPOOF_USER_ID, ModuleConfig.DEF_OWN_SPOOF_USER_ID.toString(),
                "生效的用户 ID", "主用户（机主）是 0；只有极少数定制系统主用户不是 0。", numeric = true
            )
            ownGuidField = editRow(
                ModuleConfig.KEY_OWN_SPOOF_GUID, ModuleConfig.DEF_OWN_SPOOF_GUID,
                "GUID（32 位十六进制）", null, mono = true
            )
            ownAndroidIdField = editRow(
                ModuleConfig.KEY_OWN_SPOOF_ANDROID_ID, ModuleConfig.DEF_OWN_SPOOF_ANDROID_ID,
                "android_id（16 位十六进制）", null, mono = true
            )
            ownMacField = editRow(
                ModuleConfig.KEY_OWN_SPOOF_MAC, ModuleConfig.DEF_OWN_SPOOF_MAC,
                "MAC 地址", null, mono = true
            )
            ownQimeiField = editRow(
                ModuleConfig.KEY_OWN_SPOOF_QIMEI, ModuleConfig.DEF_OWN_SPOOF_QIMEI,
                "Qimei（Qimei16 / Qimei36 同值）", null, mono = true
            )
            buttonRow("随机生成一套指纹", "恢复默认指纹", onPrimary = {
                ownGuidField?.setText(randomHex(32))
                ownAndroidIdField?.setText(randomHex(16))
                ownMacField?.setText(randomMac())
                ownQimeiField?.setText(randomHex(40))
                saveQuietly()
            }, onSecondary = {
                ownGuidField?.setText(ModuleConfig.DEF_OWN_SPOOF_GUID)
                ownAndroidIdField?.setText(ModuleConfig.DEF_OWN_SPOOF_ANDROID_ID)
                ownMacField?.setText(ModuleConfig.DEF_OWN_SPOOF_MAC)
                ownQimeiField?.setText(ModuleConfig.DEF_OWN_SPOOF_QIMEI)
                ownUserIdField?.setText(ModuleConfig.DEF_OWN_SPOOF_USER_ID.toString())
                saveQuietly()
            })
        }

        if (supportsQq) {
            section("分身设备指纹")
            switchRow(
                ModuleConfig.KEY_IDENTITY_SPOOF, ModuleConfig.DEF_IDENTITY_SPOOF,
                "替换分身设备指纹",
                "只对分身（XSpace，默认 user 999）生效，把 guid / android_id / MAC / Qimei 换成一套固定新值。" +
                    "主 QQ 与其它应用不受影响，全程只在内存里改写、不落盘。"
            )
            userIdField = editRow(
                ModuleConfig.KEY_SPOOF_USER_ID, ModuleConfig.DEF_SPOOF_USER_ID.toString(),
                "生效的用户 ID", "小米/红米 XSpace 分身是 999；其它分身框架请填实际 userId。", numeric = true
            )
            guidField = editRow(
                ModuleConfig.KEY_SPOOF_GUID, ModuleConfig.DEF_SPOOF_GUID,
                "GUID（32 位十六进制）", null, mono = true
            )
            androidIdField = editRow(
                ModuleConfig.KEY_SPOOF_ANDROID_ID, ModuleConfig.DEF_SPOOF_ANDROID_ID,
                "android_id（16 位十六进制）", null, mono = true
            )
            macField = editRow(
                ModuleConfig.KEY_SPOOF_MAC, ModuleConfig.DEF_SPOOF_MAC,
                "MAC 地址", null, mono = true
            )
            qimeiField = editRow(
                ModuleConfig.KEY_SPOOF_QIMEI, ModuleConfig.DEF_SPOOF_QIMEI,
                "Qimei（Qimei16 / Qimei36 同值）", null, mono = true
            )
            buttonRow("随机生成一套指纹", "恢复默认指纹", onPrimary = {
                guidField?.setText(randomHex(32))
                androidIdField?.setText(randomHex(16))
                macField?.setText(randomMac())
                qimeiField?.setText(randomHex(40))
                saveQuietly()
            }, onSecondary = {
                guidField?.setText(ModuleConfig.DEF_SPOOF_GUID)
                androidIdField?.setText(ModuleConfig.DEF_SPOOF_ANDROID_ID)
                macField?.setText(ModuleConfig.DEF_SPOOF_MAC)
                qimeiField?.setText(ModuleConfig.DEF_SPOOF_QIMEI)
                userIdField?.setText(ModuleConfig.DEF_SPOOF_USER_ID.toString())
                saveQuietly()
            })
        }

        section("高级")
        packageField = editRow(
            ModuleConfig.KEY_HIDDEN_PACKAGES, ModuleConfig.DEF_HIDDEN_PACKAGES,
            "额外隐藏的包名", "逗号或换行分隔。内置已覆盖 Magisk / KernelSU / APatch / LSPosed / 改机工具与模块自身。",
            multiline = true
        )
        logLimitField = editRow(
            ModuleConfig.KEY_LOG_LIMIT, ModuleConfig.DEF_LOG_LIMIT.toString(),
            "日志条数上限", "LSPosed 日志里 QQShield 的诊断输出上限，排查完建议调回 400。", numeric = true
        )

        root.addView(button("保存设置") { save(showToast = true) })

        root.addView(note(
            "改动写入后，需要强制停止微信 / QQ（含 :MSF 进程）再打开才生效。\n" +
                "RISK_COMMANDS / KEEP_COMMANDS 故意不开放编辑：误拦 wtlogin.device_lock 会让登录卡在「身份验证失败 (w21)」。\n" +
                "配置通过 LSPosed 的 xposedsharedprefs 传递；LSPatch 集成模式下直接存在宿主自己的配置里（同进程直读）。"
        ))
        return scroll
    }

    private fun header(): TextView = TextView(context).apply {
        text = "WeChatTablet ${BuildConfig.VERSION_NAME}\n${BuildConfig.APPLICATION_ID}"
        textSize = 12f
        setTextColor(muted())
        setPadding(0, 0, 0, dp(8))
    }

    private fun section(title: String): TextView = TextView(context).apply {
        text = title
        textSize = 15f
        setTextColor(fg())
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(20), 0, dp(6))
        root.addView(this)
    }

    private fun note(text: String): TextView = TextView(context).apply {
        this.text = text
        textSize = 12f
        setTextColor(muted())
        setPadding(0, dp(18), 0, 0)
        setLineSpacing(dp(3).toFloat(), 1f)
    }

    private fun muted(): Int = if (dark) Color.parseColor("#9E9E9E") else Color.parseColor("#757575")

    private fun switchRow(key: String, def: Boolean, title: String, desc: String?) {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val label = TextView(context).apply {
            text = title
            textSize = 15f
            setTextColor(fg())
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val sw = Switch(context).apply {
            isChecked = prefs.getBoolean(key, def)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(key, checked).apply()
                toast("已保存：$title = ${if (checked) "开" else "关"}")
            }
        }
        line.addView(label)
        line.addView(sw)
        box.addView(line)
        if (!desc.isNullOrEmpty()) box.addView(descView(desc))
        root.addView(box)
    }

    private fun descView(text: String): TextView = TextView(context).apply {
        this.text = text
        textSize = 12f
        setTextColor(muted())
        setPadding(0, dp(4), 0, 0)
        setLineSpacing(dp(2).toFloat(), 1f)
    }

    private fun editRow(
        key: String,
        def: String,
        title: String,
        desc: String?,
        numeric: Boolean = false,
        mono: Boolean = false,
        multiline: Boolean = false
    ): EditText {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        box.addView(TextView(context).apply { text = title; textSize = 14f; setTextColor(fg()) })
        val field = EditText(context).apply {
            setText(prefs.getString(key, def) ?: def)
            setTextColor(fg())
            setHintTextColor(muted())
            textSize = if (mono) 13f else 14f
            if (mono) typeface = Typeface.MONOSPACE
            inputType = when {
                numeric -> InputType.TYPE_CLASS_NUMBER
                multiline -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            }
            if (multiline) {
                minLines = 2
                setSingleLine(false)
            }
            setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) saveQuietly() }
        }
        box.addView(field)
        if (!desc.isNullOrEmpty()) box.addView(descView(desc))
        root.addView(box)
        return field
    }

    private fun buttonRow(primary: String, secondary: String, onPrimary: () -> Unit, onSecondary: () -> Unit) {
        val line = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
        }
        line.addView(smallButton(primary, onPrimary))
        line.addView(smallButton(secondary, onSecondary))
        root.addView(line)
    }

    private fun smallButton(text: String, onClick: () -> Unit): Button = Button(context).apply {
        this.text = text
        textSize = 13f
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }

    private fun button(text: String, onClick: () -> Unit): Button = Button(context).apply {
        this.text = text
        textSize = 15f
        setOnClickListener { onClick() }
        setPadding(0, dp(12), 0, 0)
        gravity = Gravity.CENTER
    }

    // ------------------------------------------------------------------ 存取
    fun saveQuietly() = save(showToast = false)

    fun save(showToast: Boolean) {
        val edit = prefs.edit()
        guidField?.let { val v = it.text.toString().trim().lowercase(); if (validHex(v, 32)) edit.putString(ModuleConfig.KEY_SPOOF_GUID, v) }
        androidIdField?.let { val v = it.text.toString().trim().lowercase(); if (validHex(v, 16)) edit.putString(ModuleConfig.KEY_SPOOF_ANDROID_ID, v) }
        macField?.let { val v = it.text.toString().trim().lowercase(); if (Regex("^([0-9a-f]{2}:){5}[0-9a-f]{2}$").matches(v)) edit.putString(ModuleConfig.KEY_SPOOF_MAC, v) }
        qimeiField?.let { val v = it.text.toString().trim().lowercase(); if (validHex(v, v.length) && v.length >= 16) edit.putString(ModuleConfig.KEY_SPOOF_QIMEI, v) }
        userIdField?.let { val v = it.text.toString().trim().toIntOrNull(); if (v != null && v >= 0) edit.putString(ModuleConfig.KEY_SPOOF_USER_ID, v.toString()) }
        packageField?.let { edit.putString(ModuleConfig.KEY_HIDDEN_PACKAGES, it.text.toString().trim()) }
        logLimitField?.let {
            val v = it.text.toString().trim().toIntOrNull()
            edit.putString(ModuleConfig.KEY_LOG_LIMIT, (v ?: ModuleConfig.DEF_LOG_LIMIT).coerceIn(0, 100000).toString())
        }
        ownUserIdField?.let { val v = it.text.toString().trim().toIntOrNull(); if (v != null && v >= 0) edit.putString(ModuleConfig.KEY_OWN_SPOOF_USER_ID, v.toString()) }
        ownGuidField?.let { val v = it.text.toString().trim().lowercase(); if (validHex(v, 32)) edit.putString(ModuleConfig.KEY_OWN_SPOOF_GUID, v) }
        ownAndroidIdField?.let { val v = it.text.toString().trim().lowercase(); if (validHex(v, 16)) edit.putString(ModuleConfig.KEY_OWN_SPOOF_ANDROID_ID, v) }
        ownMacField?.let { val v = it.text.toString().trim().lowercase(); if (Regex("^([0-9a-f]{2}:){5}[0-9a-f]{2}$").matches(v)) edit.putString(ModuleConfig.KEY_OWN_SPOOF_MAC, v) }
        ownQimeiField?.let { val v = it.text.toString().trim().lowercase(); if (validHex(v, v.length) && v.length >= 16) edit.putString(ModuleConfig.KEY_OWN_SPOOF_QIMEI, v) }
        edit.apply()
        onSaved?.invoke()
        if (showToast) toast("已保存，强制停止目标应用后生效")
    }

    private fun validHex(v: String, len: Int): Boolean =
        v.length == len && v.all { it.isDigit() || it in 'a'..'f' }

    private fun randomHex(len: Int): String {
        val chars = "0123456789abcdef"
        val sb = StringBuilder(len)
        repeat(len) { sb.append(chars[random.nextInt(16)]) }
        return sb.toString()
    }

    private fun randomMac(): String = (0 until 6).joinToString(":") {
        val byte = random.nextInt(256)
        String.format("%02x", byte)
    }

    private fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}