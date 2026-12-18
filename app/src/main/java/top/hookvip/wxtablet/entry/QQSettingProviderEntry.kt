package top.hookvip.wxtablet.entry

import android.content.Context
import android.content.Intent
import com.highcapable.yukihookapi.hook.log.YLog
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import top.hookvip.wxtablet.BuildConfig
import top.hookvip.wxtablet.config.ModuleConfig
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 往 QQ 自己的「设置」页里真插一条分组条目（不是浮层）。
 *
 * QQ 9.x 的设置页由 `com.tencent.mobileqq.setting.main.*SettingConfigProvider` 生成，
 * 它们都继承 `com.tencent.mobileqq.setting.processor.SettingConfigProvider`，其中有一个
 * `List xxx(Context)` 方法返回整页的分组列表。思路：
 *
 *  1. hook 这个 `(Context) -> List` 方法，在返回结果里插一个自己的分组；
 *  2. 分组里的子条目用「设置页里已有条目」的同一个类反射构造，不依赖 QQ 内部类名；
 *  3. 点击回调是 `kotlin.jvm.functions.Function0`，用动态代理塞进去，invoke 时拉起模块设置页。
 *
 * 全程反射 + 多组候选构造参数，任一环节对不上只是「入口不出现」，不会让设置页崩。
 * 真机上如果 provider 路线没成功，[QQSettingsEntry] 的悬浮按钮会兜底（见 QQTabletHooker）。
 */
object QQSettingProviderEntry {

    private const val TAG = "QQEntry"
    private const val ITEM_TITLE = "模块设置"
    private const val GROUP_TITLE = "模块"

    /** 设置页每渲染一次都会重新取列表，这里只防重复安装 hook。 */
    private val installed = AtomicBoolean(false)

    @Volatile
    var injectedOk = false
        private set

    /** 已 hook 的 Method，避免同一个实现被重复挂（构造 + loadClass 两条路会撞）。 */
    private val hookedMethods = java.util.Collections.synchronizedSet(HashSet<Method>())

    fun install(loader: ClassLoader) {
        if (!ModuleConfig.qqSettingsEntryEnabled) {
            YLog.warn("$TAG: settings entry disabled in module settings")
            return
        }
        if (!installed.compareAndSet(false, true)) return

        // 1) 已知类名先试（老版本能直接命中）
        val known = listOf(
            "com.tencent.mobileqq.setting.main.NewSettingConfigProvider",
            "com.tencent.mobileqq.setting.main.MainSettingConfigProvider"
        )
        var bound = 0
        for (name in known) {
            val cls = runCatching { Class.forName(name, false, loader) }.getOrNull() ?: continue
            bound += hookProviderClass(cls, loader)
        }

        // 2) 基类 -f(Context)- 是抽象方法，没有方法体，直接 hook 会抛
        //    "is abstract: it has no body to hook"。改成动态找**具体实现类**：
        //    a. hook 基类构造器：任何子类被 new 出来时拿到它的真实 class；
        //    b. hook ClassLoader.loadClass：子类被加载那一刻就挂上，赶在实例构造之前。
        val base = runCatching {
            Class.forName("com.tencent.mobileqq.setting.processor.SettingConfigProvider", false, loader)
        }.getOrNull()
        if (base == null) {
            YLog.warn("$TAG: base SettingConfigProvider not found, provider hook bound=$bound")
            return
        }
        runCatching {
            XposedBridge.hookAllConstructors(base, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val instance = param.thisObject ?: return
                    runCatching { hookProviderClass(instance.javaClass, loader) }
                        .onFailure { YLog.warn("$TAG: hook constructed provider failed: $it") }
                }
            })
            YLog.warn("$TAG: base constructor hook installed")
        }.onFailure { YLog.warn("$TAG: base constructor hook failed: $it") }

        runCatching {
            XposedBridge.hookAllMethods(ClassLoader::class.java, "loadClass", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val name = param.args.getOrNull(0) as? String ?: return
                    // 全量类加载都会走这里，先用名字粗筛再判继承，避免拖慢 QQ 启动
                    if (!name.contains("setting", ignoreCase = true)) return
                    val cls = param.result as? Class<*> ?: return
                    if (cls == base) return
                    runCatching {
                        if (base.isAssignableFrom(cls)) hookProviderClass(cls, loader)
                    }
                }
            })
            YLog.warn("$TAG: classloader hook installed")
        }.onFailure { YLog.warn("$TAG: classloader hook failed: $it") }

        YLog.warn("$TAG: provider hook bound=$bound (dynamic discovery armed)")
    }

    /**
     * 给一个「具体」的配置提供者挂 `List xxx(Context)`。
     * 用 cls.methods 而不是 declaredMethods：具体实现常常在中间基类里，
     * 由子类继承下来，declaredMethods 看不到。
     */
    private fun hookProviderClass(cls: Class<*>, loader: ClassLoader): Int {
        if (cls.isInterface) return 0
        var count = 0
        for (method in cls.methods) {
            if (!List::class.java.isAssignableFrom(method.returnType)) continue
            if (!acceptsContext(method)) continue
            if (java.lang.reflect.Modifier.isAbstract(method.modifiers)) continue
            if (!hookedMethods.add(method)) continue
            runCatching {
                method.isAccessible = true
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        runCatching { inject(param, loader) }
                            .onFailure { YLog.warn("$TAG: inject failed: $it") }
                    }
                })
                count++
                YLog.warn("$TAG: hooked concrete ${method.declaringClass.simpleName}.${method.name}(${method.parameterTypes.joinToString { it.simpleName }}) -> List")
            }.onFailure { YLog.warn("$TAG: hook ${cls.simpleName}.${method.name} failed: $it") }
        }
        if (count > 0) YLog.warn("$TAG: provider ${cls.name} hooked $count method(s)")
        return count
    }

    /** 支持 `(Context)` 以及高版本上出现的 `(Context, boolean/int)`。 */
    private fun acceptsContext(method: Method): Boolean {
        val params = method.parameterTypes
        if (params.isEmpty() || params.size > 2) return false
        if (!Context::class.java.isAssignableFrom(params[0])) return false
        if (params.size == 2) {
            val second = params[1]
            if (second != Boolean::class.javaPrimitiveType && second != Int::class.javaPrimitiveType) return false
        }
        return true
    }

    // ------------------------------------------------------------------ 注入
    private fun inject(param: XC_MethodHook.MethodHookParam, loader: ClassLoader) {
        if (!ModuleConfig.qqSettingsEntryEnabled) return
        val context = param.args.getOrNull(0) as? Context ?: return
        val original = param.result as? List<*> ?: return
        if (original.isEmpty()) return
        @Suppress("UNCHECKED_CAST")
        val groups = original as List<Any?>
        if (alreadyInjected(groups)) {
            injectedOk = true
            return
        }
        val item = buildItem(groups, context, loader) ?: run {
            YLog.warn("$TAG: no usable item class, floating fallback stays available")
            return
        }
        val group = buildGroup(groups, item) ?: run {
            YLog.warn("$TAG: no usable group class, floating fallback stays available")
            return
        }
        val out = ArrayList(groups)
        out.add(if (out.size > 1) 1 else out.size, group)
        param.result = out
        injectedOk = true
        YLog.warn("$TAG: settings entry injected, groups ${groups.size} -> ${out.size}")
    }

    /** 已经插过就不再插：扫描各分组的子条目标题。 */
    private fun alreadyInjected(groups: List<Any?>): Boolean {
        for (group in groups) {
            val children = childrenOf(group) ?: continue
            for (child in children) {
                if (stringFields(child).any { it == ITEM_TITLE }) return true
            }
        }
        return false
    }

    // ------------------------------------------------------------------ 构造条目
    /**
     * 从已有分组里挑一个子条目当样本，按它的 class 构造「模块设置」条目。
     * 构造参数不写死顺序：按构造器签名逐个参数按类型喂值（Context / String / Int /
     * Function0 / List），换 QQ 版本改了参数顺序也还能中。
     */
    private fun buildItem(groups: List<Any?>, context: Context, loader: ClassLoader): Any? {
        val samples = ArrayList<Any>()
        val seenClasses = HashSet<Class<*>>()
        for (group in groups) {
            val children = childrenOf(group) ?: continue
            for (child in children) {
                child ?: continue
                if (child is CharSequence || child is Number) continue
                if (seenClasses.add(child.javaClass)) samples.add(child)
                if (samples.size >= 8) break
            }
            if (samples.size >= 8) break
        }
        if (samples.isEmpty()) {
            YLog.warn("$TAG: no sample child found, groupClasses=${groups.take(4).map { it?.javaClass?.name }}")
            return null
        }
        val proxy = clickProxy(loader, context)
        for (sample in samples) {
            val cls = sample.javaClass
            val icon = iconRes(context, sample)
            val item = instantiate(cls, context, 10, ITEM_TITLE, icon, proxy, null)
            if (item == null) {
                YLog.warn("$TAG: construct item ${cls.simpleName} failed, ctors=${ctorSummary(cls)}")
                continue
            }
            val setter = findClickSetter(cls)
            if (setter == null) {
                YLog.warn("$TAG: ${cls.simpleName} no Function0 setter, methods=${methodSummary(cls)}")
                continue
            }
            val r = runCatching { setter.invoke(item, proxy) }
            if (r.isFailure) {
                YLog.warn("$TAG: set click on ${cls.simpleName} failed: ${r.exceptionOrNull()}")
                continue
            }
            YLog.warn("$TAG: item built from ${cls.simpleName}, clickSetter=${setter.declaringClass.simpleName}.${setter.name}(${setter.parameterTypes[0].simpleName})")
            return item
        }
        return null
    }

    private fun buildGroup(groups: List<Any?>, item: Any): Any? {
        val groupCls = groups.firstOrNull { it != null && childrenOf(it) != null }?.javaClass
            ?: groups.firstOrNull { it != null }?.javaClass
            ?: return null
        val children = ArrayList<Any?>()
        children.add(item)
        val group = instantiate(groupCls, null, 0, GROUP_TITLE, 0, null, children)
        if (group == null) {
            YLog.warn("$TAG: construct group ${groupCls.simpleName} failed, ctors=${ctorSummary(groupCls)}")
            return null
        }
        YLog.warn("$TAG: group built from ${groupCls.simpleName}")
        return group
    }

    /**
     * 按构造器签名逐参喂值：
     *  - `Context` / Activity → context
     *  - `String` → 第一个给 title，后面的给 ""
     *  - `int` / `Integer` → 第一个给 order，第二个给 icon
     *  - `boolean` → false
     *  - `Function0` → 点击代理
     *  - `List` / `Collection` → list
     *  - 其它引用类型 → null，基本类型 → 0
     * Kotlin 默认参数生成的 synthetic 构造器跳过。
     */
    private fun instantiate(
        cls: Class<*>, context: Context?, order: Int, title: String, icon: Int, proxy: Any?, list: List<Any?>?
    ): Any? {
        for (ctor in cls.declaredConstructors.sortedBy { it.parameterCount }) {
            if (ctor.isSynthetic) continue
            val types = ctor.parameterTypes
            val args = arrayOfNulls<Any?>(types.size)
            var strIdx = 0
            var intIdx = 0
            for (i in types.indices) {
                val t = types[i]
                when {
                    context != null && Context::class.java.isAssignableFrom(t) -> args[i] = context
                    t == String::class.java || t == CharSequence::class.java -> {
                        args[i] = if (strIdx == 0) title else ""
                        strIdx++
                    }
                    t == Int::class.javaPrimitiveType || t == Integer::class.java -> {
                        args[i] = if (intIdx == 0) order else icon
                        intIdx++
                    }
                    t == Boolean::class.javaPrimitiveType || t == java.lang.Boolean::class.java -> args[i] = false
                    proxy != null && t.name == "kotlin.jvm.functions.Function0" -> args[i] = proxy
                    list != null && (List::class.java.isAssignableFrom(t) || Collection::class.java.isAssignableFrom(t)) -> args[i] = list
                    t == Long::class.javaPrimitiveType -> args[i] = 0L
                    t == Short::class.javaPrimitiveType -> args[i] = 0.toShort()
                    t == Byte::class.javaPrimitiveType -> args[i] = 0.toByte()
                    t == Float::class.javaPrimitiveType -> args[i] = 0f
                    t == Double::class.javaPrimitiveType -> args[i] = 0.0
                    t == Char::class.javaPrimitiveType -> args[i] = '\u0000'
                    else -> args[i] = null
                }
            }
            val r = runCatching {
                ctor.isAccessible = true
                ctor.newInstance(*args)
            }
            if (r.isSuccess && r.getOrNull() != null) return r.getOrNull()
            val err = r.exceptionOrNull()
            if (err != null) YLog.warn("$TAG: ${cls.simpleName} ctor(${sig(ctor)}) failed: ${err.cause ?: err}")
        }
        return null
    }

    private fun sig(m: java.lang.reflect.Executable): String =
        (m as? Method)?.let { mm -> mm.parameterTypes.joinToString(",") { it.simpleName } + " -> " + mm.returnType.simpleName }
            ?: m.parameterTypes.joinToString(",") { it.simpleName }

    private fun ctorSummary(cls: Class<*>): List<String> =
        cls.declaredConstructors.map { c -> c.parameterTypes.joinToString(",") { it.simpleName } }

    private fun methodSummary(cls: Class<*>): List<String> {
        val out = ArrayList<String>()
        var c: Class<*>? = cls
        while (c != null && c != Any::class.java) {
            for (m in c.declaredMethods) {
                if (m.parameterCount == 1) out.add(m.name + "(" + m.parameterTypes[0].simpleName + ")")
            }
            c = c.superclass
        }
        return out
    }

    private fun iconRes(context: Context, sample: Any): Int {
        // 优先复用这个条目自带的图标资源 id，保证风格一致
        for (value in intFields(sample)) {
            if (value <= 0) continue
            val ok = runCatching {
                context.resources.getResourceTypeName(value) == "drawable"
            }.getOrDefault(false)
            if (ok) return value
        }
        for (name in listOf("qui_delete_light_selector", "qui_settings", "setting")) {
            val id = runCatching {
                context.resources.getIdentifier(name, "drawable", "com.tencent.mobileqq")
            }.getOrDefault(0)
            if (id != 0) return id
        }
        return 0
    }

    // ------------------------------------------------------------------ 点击回调
    private fun findClickSetter(cls: Class<*>): Method? {
        var c: Class<*>? = cls
        val cands = ArrayList<Method>()
        while (c != null && c != Any::class.java) {
            for (m in c.declaredMethods) {
                if (m.parameterCount != 1) continue
                val p = m.parameterTypes[0]
                if (!p.isInterface) continue
                val n = p.name
                if (n == "kotlin.jvm.functions.Function0" || n == "kotlin.jvm.functions.Function1" || n.endsWith("OnClickListener")) {
                    m.isAccessible = true
                    cands.add(m)
                }
            }
            c = c.superclass
        }
        if (cands.isEmpty()) return null
        // 类里可能有多个 Function0 setter，名字里带 click 的最可能是点击回调
        return cands.firstOrNull { it.name.contains("click", ignoreCase = true) } ?: cands.first()
    }

    private fun clickProxy(loader: ClassLoader, context: Context): Any {
        val ifaces = ArrayList<Class<*>>()
        runCatching { ifaces.add(Class.forName("kotlin.jvm.functions.Function0", false, loader)) }
        ifaces.add(android.view.View.OnClickListener::class.java)
        val unit = runCatching {
            Class.forName("kotlin.Unit", false, loader).getField("INSTANCE").get(null)
        }.getOrNull()
        return Proxy.newProxyInstance(loader, ifaces.toTypedArray(), InvocationHandler { _, method, _ ->
            when (method.name) {
                "invoke", "onClick" -> {
                    YLog.warn("$TAG: settings entry clicked -> open settings")
                    runCatching { top.hookvip.wxtablet.ui.SettingsLauncher.open(context) }
                        .onFailure { YLog.warn("$TAG: open settings failed: $it") }
                    unit
                }
                "toString" -> "WeChatTabletEntry"
                "hashCode" -> System.identityHashCode(this)
                "equals" -> false
                else -> unit
            }
        })
    }

    // ------------------------------------------------------------------ 反射工具
    private fun newInstance(cls: Class<*>, vararg args: Any?): Any? {
        for (ctor in cls.declaredConstructors) {
            if (ctor.parameterCount != args.size) continue
            runCatching {
                ctor.isAccessible = true
                return ctor.newInstance(*args)
            }
        }
        return null
    }

    /** 分组条目里装子条目的 List / Collection / 数组字段（按运行时类型判断，不只看声明类型）。 */
    private fun childrenOf(item: Any?): List<Any?>? {
        item ?: return null
        if (item is Collection<*> || item.javaClass.isArray) return null
        var c: Class<*>? = item.javaClass
        while (c != null && c != Any::class.java) {
            for (field in c.declaredFields) {
                val value = runCatching {
                    field.isAccessible = true
                    field.get(item)
                }.getOrNull() ?: continue
                val list: List<Any?> = when {
                    value is List<*> -> if (value.isEmpty()) continue else value
                    value is Collection<*> -> if (value.isEmpty()) continue else ArrayList(value)
                    value.javaClass.isArray && java.lang.reflect.Array.getLength(value) > 0 -> {
                        val n = java.lang.reflect.Array.getLength(value)
                        val l = ArrayList<Any?>()
                        for (i in 0 until n) l.add(java.lang.reflect.Array.get(value, i))
                        l
                    }
                    else -> continue
                }
                @Suppress("UNCHECKED_CAST")
                return list as List<Any?>
            }
            c = c.superclass
        }
        return null
    }

    private fun stringFields(item: Any?): List<String> {
        item ?: return emptyList()
        val out = ArrayList<String>()
        var c: Class<*>? = item.javaClass
        while (c != null) {
            for (field in c.declaredFields) {
                if (field.type != String::class.java) continue
                val value = runCatching {
                    field.isAccessible = true
                    field.get(item) as? String
                }.getOrNull() ?: continue
                out.add(value)
            }
            c = c.superclass
        }
        return out
    }

    private fun intFields(item: Any): List<Int> {
        val out = ArrayList<Int>()
        var c: Class<*>? = item.javaClass
        while (c != null) {
            for (field in c.declaredFields) {
                if (field.type != Int::class.javaPrimitiveType) continue
                val value = runCatching {
                    field.isAccessible = true
                    field.getInt(item)
                }.getOrNull() ?: continue
                out.add(value)
            }
            c = c.superclass
        }
        return out
    }
}