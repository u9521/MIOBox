package u9521.mioBox.hook.components.systemui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.view.ViewStub
import android.widget.TextView
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.ReadOnlySignal
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

/**
 * Controls Quick Settings / Control Center header carrier text and search button visibility
 * with bidirectional live hot-reload. When [Config.showSearch] is false, the search button is
 * forcefully hidden regardless of whether a search app is installed.
 */
object QsHeaderShowControl : FeaturePlugin<QsHeaderShowControl.Config> {
    data class Config(
        val showCarrier: Boolean,
        val showSearch: Boolean,
    )

    override val id: String = "QsHeaderShowControl"

    override val configSpec: ConfigSpec<Config> = object : ConfigSpec<Config> {
        override fun project(snapshot: ConfigSnapshot): Config = Config(
            showCarrier = snapshot[Keys.SystemUI.qsShowCarrier],
            showSearch = snapshot[Keys.SystemUI.qsShowSearch],
        )

        override fun needsRemount(oldConfig: Config, newConfig: Config): Boolean = false
    }

    // Always mount so showSearch == false enforces hiding even when a search app is installed.
    override fun isEnabled(config: Config): Boolean = true

    private const val PKG_SYSTEMUI = "com.android.systemui"
    private const val CLS_CC_HEADER_VIEW = "com.zte.controlcenter.widget.CCHeaderView"
    private const val CLS_CC_HEADER_CONTROLLER = "com.zte.controlcenter.widget.CCHeaderViewController"
    private const val CLS_CARRIER_TEXT_MANAGER = "com.android.keyguard.CarrierTextManager"
    private const val CLS_CARRIER_TEXT_CALLBACK = "com.android.keyguard.CarrierTextManager\$CarrierTextCallback"

    private val REFRESH_TOKEN = Any()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val generation = AtomicInteger(0)
    private val stateLock = Any()
    private val trackLock = Any()
    private val refsCache = WeakHashMap<ClassLoader, HeaderRefs>()
    private val trackedHeaders = Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    @Volatile
    private var latestConfig: Config? = null

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<Config>) {
        val cl = ctx.classLoader
        val refs = refsFor(cl)
        var mountDisposed = false
        val mountGen = synchronized(stateLock) {
            latestConfig = config.value
            generation.incrementAndGet()
        }

        // Registered before hooks so EffectScope LIFO unhooks everything before restoring stock state.
        ctx.onDispose {
            synchronized(stateLock) {
                mountDisposed = true
                latestConfig = null
                val restoreGen = generation.incrementAndGet()
                scheduleRefresh(cl, refs, restoreGen, isRestore = true)
            }
        }

        installHooks(ctx, cl, refs)
        scheduleRefresh(cl, refs, mountGen, isRestore = false)

        val subscription = config.observe { next ->
            synchronized(stateLock) {
                if (mountDisposed) return@observe
                latestConfig = next
                val updateGen = generation.incrementAndGet()
                scheduleRefresh(cl, refs, updateGen, isRestore = false)
            }
        }
        ctx.onDispose {
            synchronized(stateLock) {
                mountDisposed = true
                latestConfig = null
            }
            subscription.dispose()
        }
    }

    private fun installHooks(ctx: FeatureContext, cl: ClassLoader, refs: HeaderRefs) {
        HookHelpers.method(cl, CLS_CC_HEADER_VIEW, "shouldQsCarrierVisible")?.let { m ->
            ctx.hook(m).intercept { chain ->
                if (latestConfig?.showCarrier == true) true else chain.proceed()
            }
        } ?: HookLog.w(id, "method_missing target=$CLS_CC_HEADER_VIEW#shouldQsCarrierVisible")

        HookHelpers.method(cl, CLS_CC_HEADER_VIEW, "showSearchButton")?.let { m ->
            ctx.hook(m).intercept { chain ->
                when (latestConfig?.showSearch) {
                    true -> true
                    false -> false
                    null -> chain.proceed()
                }
            }
        } ?: HookLog.w(id, "method_missing target=$CLS_CC_HEADER_VIEW#showSearchButton")

        HookHelpers.method(cl, CLS_CC_HEADER_VIEW, "setViewType", Integer.TYPE)?.let { m ->
            ctx.hook(m).intercept { chain ->
                val res = chain.proceed()
                val header = chain.thisObject as? View
                if (header != null) {
                    trackHeader(header)
                    if (latestConfig != null) {
                        runCatching { refreshSearchButton(header, refs) }
                            .onFailure { HookLog.w(id, "set_view_type_refresh_failed", it) }
                    }
                }
                res
            }
        } ?: HookLog.w(id, "method_missing target=$CLS_CC_HEADER_VIEW#setViewType")

        HookHelpers.method(cl, CLS_CC_HEADER_VIEW, "onFinishInflate")?.let { m ->
            ctx.hook(m).intercept { chain ->
                val res = chain.proceed()
                val header = chain.thisObject as? View
                if (header != null) {
                    trackHeader(header)
                    if (latestConfig != null) {
                        runCatching { refreshSearchButton(header, refs) }
                            .onFailure { HookLog.w(id, "inflate_refresh_failed", it) }
                    }
                }
                res
            }
        } ?: HookLog.w(id, "method_missing target=$CLS_CC_HEADER_VIEW#onFinishInflate")
    }

    private fun scheduleRefresh(
        cl: ClassLoader,
        refs: HeaderRefs,
        expectedGen: Int,
        isRestore: Boolean,
    ) {
        mainHandler.removeCallbacksAndMessages(REFRESH_TOKEN)
        val msg = Message.obtain(mainHandler) {
            if (generation.get() != expectedGen) return@obtain
            if (!isRestore && latestConfig == null) return@obtain
            refreshAllHeaders(cl, refs)
        }
        msg.obj = REFRESH_TOKEN
        mainHandler.sendMessage(msg)
    }

    private fun refreshAllHeaders(cl: ClassLoader, refs: HeaderRefs) {
        scanWindowRoots(id, cl, setOf(CLS_CC_HEADER_VIEW)) { _, view ->
            trackHeader(view)
        }
        val headers = synchronized(trackLock) { trackedHeaders.toList() }
        for (header in headers) {
            runCatching { refreshHeader(header, refs) }
                .onFailure { HookLog.w(id, "refresh_header_failed", it) }
        }
    }

    private fun refreshHeader(header: View, refs: HeaderRefs) {
        refreshSearchButton(header, refs)
        refreshCarrierText(header, refs)
        header.requestLayout()
        header.invalidate()
    }

    private fun refreshSearchButton(header: View, refs: HeaderRefs) {
        refs.updateVisibilitiesMethod?.let { m ->
            runCatching { m.invoke(header) }
                .onFailure { HookLog.w(id, "update_visibilities_failed", it) }
        }

        val searchButton = refs.searchButtonField?.let { f ->
            runCatching { f.get(header) as? View }
                .onFailure { HookLog.w(id, "read_search_button_failed", it) }
                .getOrNull()
        }
        if (searchButton != null) {
            @Suppress("UseKtx")
            if (searchButton.visibility == View.VISIBLE) {
                searchButton.setOnClickListener(header as? View.OnClickListener)
            } else {
                searchButton.setOnClickListener(null)
            }
        }
    }

    private fun refreshCarrierText(header: View, refs: HeaderRefs) {
        val shouldShow = refs.shouldQsCarrierVisibleMethod?.let { m ->
            runCatching { m.invoke(header) as? Boolean }
                .onFailure { HookLog.w(id, "query_carrier_visible_failed", it) }
                .getOrNull()
        } ?: return

        var carrierText = refs.carrierTextField?.let { f ->
            runCatching { f.get(header) as? TextView }
                .onFailure { HookLog.w(id, "read_carrier_text_failed", it) }
                .getOrNull()
        }
        val controller = refs.controllerField?.let { f ->
            runCatching { f.get(header) }
                .onFailure { HookLog.w(id, "read_controller_failed", it) }
                .getOrNull()
        }

        if (shouldShow) {
            if (carrierText == null) {
                carrierText = inflateCarrierText(header, refs)
            }
            carrierText?.visibility = View.VISIBLE
            refs.updateHeaderResourcesMethod?.let { m ->
                runCatching { m.invoke(header) }
                    .onFailure { HookLog.w(id, "update_header_resources_failed", it) }
            }
            if (header.isAttachedToWindow && controller != null) {
                updateCarrierListening(controller, refs, startListening = true)
            }
        } else if (carrierText != null && carrierText.visibility != View.GONE) {
            carrierText.visibility = View.GONE
            if (controller != null) {
                updateCarrierListening(controller, refs, startListening = false)
            }
            refs.updateHeaderResourcesMethod?.let { m ->
                runCatching { m.invoke(header) }
                    .onFailure { HookLog.w(id, "update_header_resources_failed", it) }
            }
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun inflateCarrierText(header: View, refs: HeaderRefs): TextView? {
        val stubId = header.resources.getIdentifier("qs_carrier_stub", "id", PKG_SYSTEMUI)
        if (stubId != 0) {
            val stub = header.findViewById<View>(stubId) as? ViewStub
            if (stub != null) {
                val inflated = runCatching { stub.inflate() as? TextView }
                    .onFailure { HookLog.w(id, "inflate_carrier_stub_failed", it) }
                    .getOrNull()
                if (inflated != null) {
                    writeCarrierTextField(header, refs, inflated)
                    return inflated
                }
                HookLog.w(id, "carrier_stub_inflated_non_textview")
                return null
            }
        } else {
            HookLog.w(id, "resource_missing id=$PKG_SYSTEMUI:id/qs_carrier_stub")
        }

        val textId = header.resources.getIdentifier("header_carrier_text", "id", PKG_SYSTEMUI)
        val existing = if (textId != 0) header.findViewById<View>(textId) as? TextView else null
        if (existing != null) {
            writeCarrierTextField(header, refs, existing)
            return existing
        }

        HookLog.w(id, "carrier_stub_not_found")
        return null
    }

    private fun writeCarrierTextField(header: View, refs: HeaderRefs, carrierText: TextView) {
        refs.carrierTextField?.let { f ->
            runCatching { f.set(header, carrierText) }
                .onFailure { HookLog.w(id, "write_carrier_text_failed", it) }
        }
    }

    private fun updateCarrierListening(controller: Any, refs: HeaderRefs, startListening: Boolean) {
        val carrierTextManager = refs.ctrlCarrierTextManagerField?.let { f ->
            runCatching { f.get(controller) }
                .onFailure { HookLog.w(id, "read_carrier_text_manager_failed", it) }
                .getOrNull()
        } ?: return

        if (startListening) {
            val callback = refs.ctrlCarrierTextCallbackField?.let { f ->
                runCatching { f.get(controller) }
                    .onFailure { HookLog.w(id, "read_carrier_text_callback_failed", it) }
                    .getOrNull()
            } ?: return

            refs.ctmSetListeningMethod?.let { m ->
                runCatching { m.invoke(carrierTextManager, callback) }
                    .onFailure { HookLog.w(id, "carrier_set_listening_failed", it) }
            }

            val bgExecutor = refs.ctmBgExecutorField?.let { f ->
                runCatching { f.get(carrierTextManager) as? Executor }
                    .onFailure { HookLog.w(id, "read_carrier_bg_executor_failed", it) }
                    .getOrNull()
            }
            val updateMethod = refs.ctmUpdateCarrierTextMethod
            if (bgExecutor != null && updateMethod != null) {
                runCatching {
                    bgExecutor.execute {
                        runCatching { updateMethod.invoke(carrierTextManager) }
                            .onFailure { HookLog.w(id, "carrier_update_text_failed", it) }
                    }
                }.onFailure { HookLog.w(id, "schedule_carrier_update_failed", it) }
            }
        } else {
            refs.ctmSetListeningMethod?.let { m ->
                val nullCallback: Any? = null
                runCatching { m.invoke(carrierTextManager, nullCallback) }
                    .onFailure { HookLog.w(id, "carrier_stop_listening_failed", it) }
            }
        }
    }

    private fun trackHeader(header: View) {
        synchronized(trackLock) {
            trackedHeaders.add(header)
        }
    }

    private fun refsFor(cl: ClassLoader): HeaderRefs =
        synchronized(refsCache) {
            refsCache.getOrPut(cl) { HeaderRefs(cl) }
        }

    private class HeaderRefs(cl: ClassLoader) {
        val headerCls: Class<*>? = resolveClass(cl, CLS_CC_HEADER_VIEW)
        val controllerCls: Class<*>? = resolveClass(cl, CLS_CC_HEADER_CONTROLLER)
        val carrierTextManagerCls: Class<*>? = resolveClass(cl, CLS_CARRIER_TEXT_MANAGER)
        val carrierTextCallbackCls: Class<*>? = resolveClass(cl, CLS_CARRIER_TEXT_CALLBACK)

        val carrierTextField: Field? = findFieldOptional(headerCls, "carrierText", "mCarrierText")
        val searchButtonField: Field? = findField(headerCls, "mSearchButton")
        val controllerField: Field? = findField(headerCls, "mController")

        val shouldQsCarrierVisibleMethod: Method? = findMethod(headerCls, "shouldQsCarrierVisible")
        val updateVisibilitiesMethod: Method? = findMethod(headerCls, "updateVisibilities")
        val updateHeaderResourcesMethod: Method? = findMethod(headerCls, "updateHeaderResources")

        val ctrlCarrierTextManagerField: Field? = findField(controllerCls, "carrierTextManager")
        val ctrlCarrierTextCallbackField: Field? = findField(controllerCls, "mCarrierTextCallback")

        val ctmBgExecutorField: Field? = findField(carrierTextManagerCls, "mBgExecutor")
        val ctmSetListeningMethod: Method? = carrierTextCallbackCls?.let { cbCls ->
            findMethod(carrierTextManagerCls, "setListening", cbCls)
        }
        val ctmUpdateCarrierTextMethod: Method? = findMethod(carrierTextManagerCls, "updateCarrierText")
    }

    private fun resolveClass(cl: ClassLoader, name: String): Class<*>? =
        HookHelpers.clazz(cl, name).also {
            if (it == null) HookLog.w(id, "class_missing name=$name")
        }

    private fun findFieldOptional(startCls: Class<*>?, vararg names: String): Field? {
        val cls = startCls ?: return null
        for (name in names) {
            var cur: Class<*>? = cls
            while (cur != null && cur != Any::class.java) {
                runCatching {
                    return cur.getDeclaredField(name).apply { isAccessible = true }
                }
                cur = cur.superclass
            }
        }
        HookLog.w(id, "field_missing target=${cls.name}#${names.firstOrNull()}")
        return null
    }

    private fun findField(startCls: Class<*>?, name: String): Field? {
        val cls = startCls ?: return null
        var cur: Class<*>? = cls
        while (cur != null && cur != Any::class.java) {
            runCatching {
                return cur.getDeclaredField(name).apply { isAccessible = true }
            }
            cur = cur.superclass
        }
        HookLog.w(id, "field_missing target=${cls.name}#$name")
        return null
    }

    private fun findMethod(startCls: Class<*>?, name: String, vararg params: Class<*>): Method? {
        val cls = startCls ?: return null
        var cur: Class<*>? = cls
        while (cur != null && cur != Any::class.java) {
            runCatching {
                return cur.getDeclaredMethod(name, *params).apply { isAccessible = true }
            }
            cur = cur.superclass
        }
        HookLog.w(id, "method_missing target=${cls.name}#$name")
        return null
    }
}
