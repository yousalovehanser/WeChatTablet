package top.hookvip.wxtablet.ui

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.view.ViewGroup
import com.highcapable.yukihookapi.hook.log.YLog
import top.hookvip.wxtablet.BuildConfig
import top.hookvip.wxtablet.config.ModuleConfig

/**
 * 统一的「打开模块设置」入口，兼容两种部署方式：
 *
 *  1. 模块作为独立 App 安装（LSPosed、或 LSPatch 本地模式另外装了模块）→ 直接拉起 [SettingsActivity]；
 *  2. LSPatch 集成模式：模块被塞进 QQ 的 APK，`top.hookvip.wxtablet.qq` 根本没装，
 *     startActivity 必然 ActivityNotFoundException → 退化为在宿主进程里弹 [Dialog]，
 *     配置直接写宿主自己的 SharedPreferences（hook 同进程同 UID 直读）。
 */
object SettingsLauncher {

    private const val TAG = "QQEntry"

    fun open(context: Context) {
        // 跑在宿主（QQ/微信）进程里：LSPatch 集成模式，或 LSPosed 钩子进程。
        // 宿主进程读不到模块 App 的私有数据，直接在宿主里弹 Dialog，写宿主自己的配置（同进程直读）。
        if (context.packageName != BuildConfig.APPLICATION_ID) {
            runCatching { SettingsDialog.show(context) }
                .onSuccess { YLog.warn("$TAG: opened settings dialog in host process") }
                .onFailure { YLog.warn("$TAG: open settings dialog failed: $it") }
            return
        }
        // 模块自己的 App 里（独立安装：LSPosed 卡片 / 桌面图标）→ 走 Activity
        val started = runCatching {
            context.startActivity(Intent().apply {
                setClassName(BuildConfig.APPLICATION_ID, BuildConfig.APPLICATION_ID + ".ui.SettingsActivity")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        }.getOrDefault(false)
        if (started) YLog.warn("$TAG: opened module SettingsActivity")
        else runCatching { SettingsDialog.show(context) }
            .onSuccess { YLog.warn("$TAG: SettingsActivity not started, opened dialog instead") }
            .onFailure { YLog.warn("$TAG: open settings dialog failed: $it") }
    }
}

/** LSPatch 集成模式下在宿主进程内直接弹出的设置面板。 */
object SettingsDialog {

    private const val TAG = "QQEntry"

    fun show(context: Context) {
        val ctx = unwrapActivity(context) ?: context
        val prefs = ModuleConfig.hostPreferences(ctx)
        // 关键：控件必须用「套了框架浅色主题的 Context」去建，而不是 QQ 的 Activity Context。
        // QQ 的主题把 switchStyle 改成了它自己那种「开启/关闭」小字样式，直接用宿主 Context
        // 建出来的 Switch 就是 QQ 风格（截图里那个挤在右边的小字）。qfun 是自己用 Compose 画，
        // 我们用 ContextThemeWrapper 把框架 DeviceDefault.Light 主题套上，效果等价。
        val themed = android.view.ContextThemeWrapper(ctx, android.R.style.Theme_DeviceDefault_Light)
        val ui = SettingsUi(themed, prefs, dark = false) { ModuleConfig.load(force = true) }
        val dialog = Dialog(themed, android.R.style.Theme_DeviceDefault_Light)
        dialog.setTitle("WeChatTablet 设置")
        dialog.setContentView(ui.build(), ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        dialog.setOnDismissListener {
            ui.saveQuietly()
            ModuleConfig.load(force = true)
        }
        dialog.show()
        val dm = ctx.resources.displayMetrics
        dialog.window?.setLayout((dm.widthPixels * 0.94).toInt(), (dm.heightPixels * 0.85).toInt())
        YLog.warn("$TAG: settings dialog shown in host process (${ctx.javaClass.simpleName})")
    }

    private fun unwrapActivity(context: Context): Activity? {
        var c: Context? = context
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }
}