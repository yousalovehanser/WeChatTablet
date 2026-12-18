package top.hookvip.wxtablet.ui

import android.app.Activity
import android.os.Bundle
import top.hookvip.wxtablet.config.ModuleConfig

/**
 * 模块独立安装时的设置页（LSPosed 卡片上的“打开”、桌面图标、或 LSPatch 本地模式装了模块 App）。
 * 界面本体在 [SettingsUi]；LSPatch 集成模式下宿主进程里弹的是 [SettingsDialog]。
 */
class SettingsActivity : Activity() {

    private var ui: SettingsUi? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "WeChatTablet 设置"
        val panel = SettingsUi(this, ModuleConfig.preferences(this), dark = false)
        ui = panel
        setContentView(panel.build())
    }

    override fun onPause() {
        ui?.saveQuietly()
        super.onPause()
    }
}