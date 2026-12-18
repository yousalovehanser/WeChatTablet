package top.hookvip.wxtablet.entry

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.highcapable.yukihookapi.hook.log.YLog
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import top.hookvip.wxtablet.BuildConfig
import top.hookvip.wxtablet.config.ModuleConfig
import java.util.Collections
import java.util.WeakHashMap

/**
 * 在 QQ 自己的「设置」页插入一个「WeChatTablet 模块设置」入口，点开跳模块的设置页。
 *
 * 为什么用浮层而不是直接往列表里插一行：
 *  QQ 9.x 的设置页是 RecyclerView + 各家自定义 Adapter，适配器类型与 ViewHolder 构造参数
 *  每个版本都在变；直接包一层 Adapter 需要同时劫持 onCreateViewHolder / onBindViewHolder /
 *  getItemViewType，任一处签名对不上就是设置页崩溃。所以这里只在设置页的 Content 上加一个
 *  自己的按钮，既不碰 QQ 的 Adapter，也不改它的列表，QQ 改版最多是"入口不出现"，不会崩。
 *
 * 识别方式（任一命中即认为当前是设置页）：
 *  1. Activity 类名包含 "setting"（排除 SettingMe 这类"我的"页）；
 *  2. 页面里存在文本恰好为「设置」的标题 TextView。
 */
object QQSettingsEntry {

    private const val TAG = "QQEntry"

    private val attached = Collections.synchronizedMap(WeakHashMap<View, Boolean>())
    @Volatile
    private var hooked = false

    fun install() {
        if (hooked) return
        hooked = true
        runCatching {
            XposedBridge.hookAllMethods(Activity::class.java, "onResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (activity.packageName != "com.tencent.mobileqq") return
                    if (!ModuleConfig.qqSettingsEntryEnabled) return
                    runCatching { onActivityResumed(activity) }
                        .onFailure { YLog.warn("$TAG: resume handler failed: $it") }
                }
            })
            YLog.warn("$TAG: Activity.onResume hook installed")
        }.onFailure { YLog.warn("$TAG: hook failed: $it") }
    }

    private fun onActivityResumed(activity: Activity) {
        val className = activity.javaClass.name
        if (!looksLikeSettings(activity, className)) return
        val decor = activity.window?.decorView as? ViewGroup ?: return
        decor.post { runCatching { attach(activity, decor) }.onFailure { YLog.warn("$TAG: attach failed: $it") } }
    }

    private fun looksLikeSettings(activity: Activity, className: String): Boolean {
        val lower = className.lowercase()
        if (lower.contains("setting") && !lower.contains("settingme")) return true
        return hasSettingsTitle(activity)
    }

    /**
     * 页面里是否存在文本恰好为「设置」的标题（QQ 的标题栏不是 ActionBar，只能看 View 树）。
     * 用节点上限兜住开销：每个 Activity resume 只扫一次，最多 300 个节点。
     */
    private fun hasSettingsTitle(activity: Activity): Boolean = runCatching {
        val decor = activity.window?.decorView as? ViewGroup ?: return false
        var budget = 300
        var found = false
        fun walk(view: View, depth: Int) {
            if (found || budget <= 0 || depth > 10) return
            budget--
            if (view is TextView && view.visibility == View.VISIBLE) {
                val text = view.text?.toString()?.trim()
                if (text == "设置" || text == "QQ设置") found = true
            }
            if (!found && view is ViewGroup) {
                for (i in 0 until view.childCount) walk(view.getChildAt(i), depth + 1)
            }
        }
        walk(decor, 0)
        found
    }.getOrDefault(false)

    private fun attach(activity: Activity, decor: ViewGroup) {
        // provider 注入成功时不用浮层，避免设置页里出现两个入口
        if (QQSettingProviderEntry.injectedOk) return
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (attached[content] == true) return
        // 已经加过就直接复用
        if (content.findViewWithTag<View>("wxtablet_entry") != null) {
            attached[content] = true
            return
        }
        val button = buildEntry(activity)
        val lp: ViewGroup.LayoutParams = if (content is FrameLayout) {
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.END or Gravity.BOTTOM
                rightMargin = dp(activity, 16)
                bottomMargin = dp(activity, 96)
            }
        } else {
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        content.addView(button, lp)
        attached[content] = true
        YLog.warn("$TAG: entry added on ${activity.javaClass.simpleName}")
    }

    private fun buildEntry(activity: Activity): View {
        val tag = TextView(activity).apply {
            this.tag = "wxtablet_entry"
            text = "⚙ 模块设置"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(dp(activity, 14), dp(activity, 9), dp(activity, 14), dp(activity, 9))
            background = GradientDrawable().apply {
                cornerRadius = dp(activity, 22).toFloat()
                setColor(Color.parseColor("#3A76F0"))
            }
            elevation = dp(activity, 6).toFloat()
            setOnClickListener { openSettings(activity) }
        }
        // 未接入无障碍描述不影响使用，但便于定位问题
        tag.contentDescription = "WeChatTablet 模块设置"
        return tag
    }

    private fun openSettings(activity: Activity) {
        runCatching { top.hookvip.wxtablet.ui.SettingsLauncher.open(activity) }
            .onFailure { YLog.warn("$TAG: open settings failed: $it") }
    }

    private fun dp(activity: Activity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()
}