package top.hookvip.wxtablet

import com.highcapable.yukihookapi.annotation.xposed.InjectYukiHookWithXposed
import com.highcapable.yukihookapi.hook.factory.configs
import com.highcapable.yukihookapi.hook.factory.encase
import com.highcapable.yukihookapi.hook.log.YLog
import com.highcapable.yukihookapi.hook.xposed.proxy.IYukiHookXposedInit
import top.hookvip.wxtablet.config.ModuleConfig
import top.hookvip.wxtablet.entry.QQTabletHooker
import top.hookvip.wxtablet.entry.TabletHooker

@InjectYukiHookWithXposed
class HookEntry : IYukiHookXposedInit {

    override fun onInit() = configs {
        debugLog {
            tag = "WeChatTablet"
            isEnable = true
        }
        isDebug = BuildConfig.DEBUG
    }

    override fun onHook() = encase {
        // 设置页写入的配置在这里读一次；读不到就用 1.0.5 的默认值。
        ModuleConfig.load()

        // QQ authentication runs in a separate :MSF process. Each injected process
        // needs its own hooker instance; restricting initialization to the first
        // application process silently leaves MSF with no tablet identity hook.
        val tabletBuild = BuildConfig.FLAVOR != "nopad"
        val tabletWanted = !ModuleConfig.stripTabletMode
        when (packageName) {
            "com.tencent.mm" -> if (isFirstApplication) {
                if (tabletBuild && tabletWanted && ModuleConfig.wechatTabletEnabled) loadHooker(TabletHooker)
                else YLog.warn("WeChatTablet: tablet hook skipped (nopadBuild=$tabletBuild, strip=${ModuleConfig.stripTabletMode}, enabled=${ModuleConfig.wechatTabletEnabled})")
            }
            // QQ authentication runs in a separate :MSF process, so load the QQ
            // hooker in every matching process, including the login service.
            "com.tencent.mobileqq" -> {
                val wantTablet = tabletBuild && tabletWanted && ModuleConfig.qqTabletEnabled
                if (wantTablet || ModuleConfig.qqShieldEnabled || ModuleConfig.identitySpoofEnabled || ModuleConfig.ownSpoofEnabled) loadHooker(QQTabletHooker)
                else YLog.warn("QQTablet: disabled by settings")
            }
        }
    }
}
