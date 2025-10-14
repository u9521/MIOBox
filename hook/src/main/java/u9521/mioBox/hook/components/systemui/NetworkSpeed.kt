package u9521.mioBox.hook.components.systemui

import android.annotation.SuppressLint
import android.net.TrafficStats
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.widget.TextView
import u9521.mioBox.config.deobfuscation.DexQueries
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.ext.hookMethod
import u9521.mioBox.hook.ext.resolveClassName
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.Disposer
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.ReadOnlySignal
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.text.DecimalFormat
import java.util.WeakHashMap
import kotlin.math.log10
import kotlin.math.min

/** Status bar network speed (dual-row layout, refresh interval, and unit formatting). */
object NetworkSpeed : FeaturePlugin<NetworkSpeed.Config> {
    data class Config(
        val dualRow: Boolean,
        val refreshSpeed: Boolean,
        val sizeSp: Int,
        val lowSpeedHideKb: Int,
        val digitLen: Int,
        val hidePerSecond: Boolean,
    )

    private data class OriginalStyle(
        val textSizePx: Float,
        val unitSizePx: Float,
        val groupWidth: Int,
        val textWidth: Int,
        val unitWidth: Int,
    )

    private data class ViewState(
        var appliedDualRow: Boolean = false,
        var appliedSizeSp: Int = -1,
    )

    private data class TrafficSample(
        val upSpeed: Double,
        val downSpeed: Double,
        val hasSample: Boolean,
    )

    private data class HiddenDisplayContext(
        val policyRef: WeakReference<Any>,
        val stateRef: WeakReference<Any>,
        val updateMethod: Method,
        val fVis: Field,
    )

    private data class StateCloner(
        val copyMethod: Method?,
        val noArgCtor: Constructor<*>?,
        val outerCtor: Constructor<*>?,
        val instanceFields: List<Field>,
    )

    private data class ApplyResult(
        val targetState: Any,
        val hidByUs: Boolean,
        val rawVisible: Boolean,
    )

    override val id: String = "NetworkSpeed"
    override val dexQueries: Set<String> = setOf(DexQueries.SYSTEMUI_NETSPEED_RUNNER)
    override val configSpec: ConfigSpec<Config> = object : ConfigSpec<Config> {
        override fun project(snapshot: ConfigSnapshot): Config = Config(
            dualRow = snapshot[Keys.SystemUI.dualRowNetworkSpeed],
            refreshSpeed = snapshot[Keys.SystemUI.networkSpeedRefreshSpeed],
            sizeSp = snapshot[Keys.SystemUI.dualRowSize],
            lowSpeedHideKb = snapshot[Keys.SystemUI.lowSpeedHideKiloBytes],
            digitLen = snapshot[Keys.SystemUI.dualRowDigitLen],
            hidePerSecond = snapshot[Keys.SystemUI.speedUnitHidePerSecond],
        )

        override fun needsRemount(oldConfig: Config, newConfig: Config): Boolean = false
    }

    override fun isEnabled(config: Config): Boolean =
        config.dualRow || config.refreshSpeed || config.hidePerSecond || config.lowSpeedHideKb >= 0

    private const val MFV_CLASS = "com.zte.feature.speed.StatusBarNetSpeedMFV"
    private const val POLICY_CLASS = "com.zte.feature.speed.StatusBarNetSpeedPolicy"
    private const val STATE_CLASS = $$"com.zte.feature.speed.StatusBarNetSpeedPolicy$NetSpeedState"
    private const val CONTROLLER_CLASS = "com.zte.feature.speed.SpeedControllerImpl"

    private const val REFRESH_MS = 1000L
    private const val MIN_SAMPLE_MS = 500L
    private const val NO_WIDTH = Int.MIN_VALUE
    private val UNITS = listOf("B", "KiB", "MiB", "GiB", "TiB")

    private val viewLock = Any()
    private val originalStyles = WeakHashMap<Any, OriginalStyle>()
    private val trackedViews = WeakHashMap<Any, ViewState>()
    private var mountGeneration = 0

    @Volatile
    private var latestConfig: Config? = null

    private val sampleLock = Any()
    private var lastTotalUp = 0L
    private var lastTotalDown = 0L
    private var lastSampleTs = 0L
    private var lastUpSpeed = 0.0
    private var lastDownSpeed = 0.0

    // Process-scoped weak tracking so remounts still recognize state instances we previously hid.
    private val hiddenStates = WeakHashMap<Any, Boolean>()
    private var lastHiddenCtx: HiddenDisplayContext? = null
    private var currentlyHiddenByUs = false
    private var policyMirrorsParamVisible = false
    private var policyParamCheckDone = false
    private var lastLoggedVisible: Boolean? = null

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<Config>) {
        val cl = ctx.classLoader
        latestConfig = config.value
        val activeGen = synchronized(viewLock) {
            trackedViews.clear()
            ++mountGeneration
        }
        resetSamplingCounters()

        // Register cleanup before installing hooks so EffectScope LIFO unhooks everything first.
        ctx.onDispose {
            latestConfig = null
            synchronized(viewLock) {
                mountGeneration++
            }
            restoreAllViews()
            restoreHiddenDisplayOnDispose()
            resetSamplingCounters()
        }

        val mfvCls = HookHelpers.clazz(cl, MFV_CLASS)
        val stateCls = HookHelpers.clazz(cl, STATE_CLASS)

        HookHelpers.method(cl, MFV_CLASS, "init")?.let { m ->
            ctx.hook(m).intercept { chain ->
                val result = chain.proceed()
                recordAndSyncView(chain.thisObject, config.value, activeGen)
                result
            }
        }

        if (mfvCls != null && stateCls != null) {
            mfvCls.declaredMethods
                .filter { it.parameterTypes.size == 1 && it.parameterTypes[0] == stateCls }
                .forEach { m ->
                    ctx.hook(m).intercept { chain ->
                        val result = chain.proceed()
                        recordAndSyncView(chain.thisObject, config.value, activeGen)
                        result
                    }
                }
        }

        val fText = stateCls?.let { findFieldLogged(it, "speedText") }
        val fUnit = stateCls?.let { findFieldLogged(it, "speedUnit") }
        val fVis = stateCls?.let { findFieldLogged(it, "visible") }
        val policyCls = HookHelpers.clazz(cl, POLICY_CLASS)
        val stateCloner = stateCls?.let { buildStateCloner(it, policyCls) }
        if (stateCls != null && fText != null && fUnit != null && fVis != null) {
            HookHelpers.method(cl, POLICY_CLASS, "updateNetSpeedDisplay", stateCls)?.let { m ->
                m.isAccessible = true
                ctx.hook(m).intercept { chain ->
                    val rawState = chain.getArg(0) ?: return@intercept chain.proceed()
                    val policy = chain.thisObject
                    val cfg = config.value
                    val applyResult = runCatching {
                        val res = applyNetSpeedState(
                            rawState = rawState,
                            policy = policy,
                            updateMethod = m,
                            cfg = cfg,
                            cloner = stateCloner,
                            fText = fText,
                            fUnit = fUnit,
                            fVis = fVis,
                        )
                        ensureViewsSynced(policy, cfg, activeGen)
                        res
                    }.onFailure { HookLog.w(id, "update_display_failed", it) }.getOrNull()

                    val targetState = applyResult?.targetState ?: rawState
                    val result = if (targetState !== rawState) {
                        chain.proceed(arrayOf(targetState))
                    } else {
                        chain.proceed()
                    }
                    if (applyResult != null && applyResult.hidByUs && targetState !== rawState) {
                        detectPolicyMutation(policy, rawState, targetState, applyResult.rawVisible, fVis)
                    }
                    result
                }
            }
        }

        val controllerCls = HookHelpers.clazz(cl, CONTROLLER_CLASS)
        var mLevelField = controllerCls?.let { findFieldLogged(it, "mLevel") }
        HookHelpers.method(cl, CONTROLLER_CLASS, "updateNetSpeed")?.let { m ->
            ctx.hook(m).intercept { chain ->
                if (config.value.dualRow) {
                    val target = chain.thisObject
                    val field = mLevelField
                        ?: target?.let { findFieldLogged(it.javaClass, "mLevel") }?.also { mLevelField = it }
                    if (field != null && target != null) {
                        runCatching { field.setLong(target, 114514L) }
                            .onFailure { HookLog.w(id, "set_mlevel_failed", it) }
                    }
                    null
                } else {
                    chain.proceed()
                }
            }
        }

        val refreshLock = Any()
        var refreshDisposer: Disposer? = null
        var refreshScopeDisposed = false
        val postDelayedMethod = HookHelpers.method(
            cl,
            "android.os.Handler",
            "postDelayed",
            Runnable::class.java,
            java.lang.Long.TYPE,
        )

        fun disposeRefreshHook(markDisposed: Boolean = false) {
            val toDispose = synchronized(refreshLock) {
                if (markDisposed) refreshScopeDisposed = true
                refreshDisposer.also { refreshDisposer = null }
            }
            toDispose?.dispose()
        }

        fun syncRefreshHook(enable: Boolean) {
            if (!enable) {
                disposeRefreshHook()
                return
            }
            val pair = synchronized(refreshLock) {
                if (refreshScopeDisposed || refreshDisposer != null) return
                val method = postDelayedMethod ?: return
                val runnerClass = ctx.resolveClassName(DexQueries.SYSTEMUI_NETSPEED_RUNNER)
                if (runnerClass == null) {
                    HookLog.w(id, "netspeed_runner_unresolved")
                    return
                }
                method to runnerClass
            }
            val (method, runnerClass) = pair
            val disposer = ctx.hookMethod(method) { chain ->
                val runnable = chain.getArg(0) as? Runnable
                val delay = chain.getArg(1) as? Long
                if (delay == 0xbb8L && runnable != null && runnable.javaClass.name == runnerClass) {
                    chain.proceed(arrayOf(chain.getArg(0), REFRESH_MS))
                } else {
                    chain.proceed()
                }
            }
            val raceLost = synchronized(refreshLock) {
                if (!refreshScopeDisposed && refreshDisposer == null && config.value.refreshSpeed) {
                    refreshDisposer = disposer
                    false
                } else {
                    true
                }
            }
            if (raceLost) {
                disposer.dispose()
            }
        }

        syncRefreshHook(config.value.refreshSpeed)
        var prevConfig = config.value
        val signalSub = config.observe { next ->
            val prev = prevConfig
            prevConfig = next
            latestConfig = next
            syncRefreshHook(next.refreshSpeed)
            if (!next.dualRow && next.lowSpeedHideKb < 0) {
                resetSamplingCounters()
            }
            ensureTrackedViewsSynced(next, activeGen)
            val relaxedHide = next.lowSpeedHideKb < 0 ||
                next.lowSpeedHideKb < prev.lowSpeedHideKb ||
                next.dualRow != prev.dualRow
            if (relaxedHide) {
                triggerHiddenDisplayRefresh(activeGen)
            }
        }
        ctx.onDispose {
            signalSub.dispose()
            disposeRefreshHook(markDisposed = true)
        }
    }

    private fun applyNetSpeedState(
        rawState: Any,
        policy: Any?,
        updateMethod: Method,
        cfg: Config,
        cloner: StateCloner?,
        fText: Field,
        fUnit: Field,
        fVis: Field,
    ): ApplyResult {
        val rawVisible = fVis.getBoolean(rawState)
        val hiddenByUsBefore = synchronized(sampleLock) {
            if (rawVisible) {
                hiddenStates.remove(rawState)
                false
            } else {
                val tracked = hiddenStates.containsKey(rawState)
                val mirrored = policyMirrorsParamVisible &&
                    currentlyHiddenByUs &&
                    hasNonEmptySpeed(rawState, fText, fUnit)
                tracked || mirrored
            }
        }
        val systemWantsVisible = rawVisible || hiddenByUsBefore

        val sample = if (cfg.dualRow || cfg.lowSpeedHideKb >= 0) sampleTraffic() else null
        val hideByLowSpeed =
            !(!systemWantsVisible || cfg.lowSpeedHideKb < 0 || sample == null || !sample.hasSample) && if (cfg.dualRow) {
                sample.upSpeed / 1024.0 <= cfg.lowSpeedHideKb && sample.downSpeed / 1024.0 <= cfg.lowSpeedHideKb
            } else {
                (sample.upSpeed + sample.downSpeed) / 1024.0 <= cfg.lowSpeedHideKb
            }

        val finalVisible = systemWantsVisible && !hideByLowSpeed
        val rawUnit = fUnit.get(rawState) as? String
        val needsStripPerSec = !cfg.dualRow && cfg.hidePerSecond && rawUnit?.endsWith("/s") == true
        val willMutate = cfg.dualRow || needsStripPerSec || (finalVisible != rawVisible)

        // If rawState was previously mutated to visible=false by us and should now be visible,
        // clean rawState itself too so SystemUI retained state does not stay stuck false.
        if (hiddenByUsBefore && finalVisible) {
            fVis.setBoolean(rawState, true)
        }

        val targetState = if (willMutate) {
            cloneState(rawState, policy, cloner) ?: rawState
        } else {
            rawState
        }

        if (cfg.dualRow && sample != null) {
            fText.set(targetState, formatSpeed(sample.upSpeed, cfg.hidePerSecond, cfg.digitLen))
            fUnit.set(targetState, formatSpeed(sample.downSpeed, cfg.hidePerSecond, cfg.digitLen))
        } else if (needsStripPerSec) {
            fUnit.set(targetState, rawUnit.removeSuffix("/s"))
        }

        if (finalVisible != fVis.getBoolean(targetState)) {
            fVis.setBoolean(targetState, finalVisible)
        }

        val hidByUsNow = systemWantsVisible && hideByLowSpeed
        synchronized(sampleLock) {
            if (hidByUsNow) {
                hiddenStates[targetState] = true
                if (targetState === rawState) {
                    hiddenStates[rawState] = true
                }
                currentlyHiddenByUs = true
                if (policy != null) {
                    lastHiddenCtx = HiddenDisplayContext(
                        policyRef = WeakReference(policy),
                        stateRef = WeakReference(rawState),
                        updateMethod = updateMethod,
                        fVis = fVis,
                    )
                }
            } else {
                hiddenStates.remove(rawState)
                hiddenStates.remove(targetState)
                currentlyHiddenByUs = false
                lastHiddenCtx = null
            }
            if (lastLoggedVisible != finalVisible) {
                lastLoggedVisible = finalVisible
                HookLog.d(
                    id,
                    "display_visibility vis=$finalVisible rawVis=$rawVisible hidBefore=$hiddenByUsBefore " +
                        "hidNow=$hidByUsNow cloned=${targetState !== rawState} dual=${cfg.dualRow} " +
                        "hideKb=${cfg.lowSpeedHideKb}",
                )
            }
        }
        return ApplyResult(targetState = targetState, hidByUs = hidByUsNow, rawVisible = rawVisible)
    }

    private fun detectPolicyMutation(
        policy: Any?,
        rawState: Any,
        targetState: Any,
        rawVisibleBefore: Boolean,
        fVis: Field,
    ) {
        val rawMutated = runCatching { rawVisibleBefore && !fVis.getBoolean(rawState) }.getOrDefault(false)
        var storesHiddenState = false
        val shouldCheckPolicy = synchronized(sampleLock) { !policyParamCheckDone && policy != null }
        if (shouldCheckPolicy && policy != null) {
            storesHiddenState = policyHoldsHiddenState(policy, targetState, fVis)
            synchronized(sampleLock) { policyParamCheckDone = true }
        }
        if (rawMutated || storesHiddenState) {
            synchronized(sampleLock) {
                if (rawMutated) hiddenStates[rawState] = true
                if (!policyMirrorsParamVisible) {
                    policyMirrorsParamVisible = true
                    HookLog.d(id, "policy_mirrors_param rawMutated=$rawMutated storesHidden=$storesHiddenState")
                }
            }
        }
    }

    private fun policyHoldsHiddenState(container: Any, target: Any, fVis: Field): Boolean {
        val stateCls = target.javaClass
        var cur: Class<*>? = container.javaClass
        while (cur != null && cur != Any::class.java) {
            for (field in cur.declaredFields) {
                if (Modifier.isStatic(field.modifiers) || field.type.isPrimitive) continue
                val value = runCatching {
                    field.isAccessible = true
                    field.get(container)
                }.getOrNull() ?: continue
                if (value === target) return true
                if (stateCls.isInstance(value) && runCatching { !fVis.getBoolean(value) }.getOrDefault(false)) {
                    return true
                }
            }
            cur = cur.superclass
        }
        return false
    }

    private fun hasNonEmptySpeed(state: Any, fText: Field, fUnit: Field): Boolean {
        val text = runCatching { fText.get(state) as? String }.getOrNull()
        val unit = runCatching { fUnit.get(state) as? String }.getOrNull()
        return !text.isNullOrEmpty() || !unit.isNullOrEmpty()
    }

    private fun buildStateCloner(stateCls: Class<*>, policyCls: Class<*>?): StateCloner {
        val copyMethod = runCatching {
            stateCls.getDeclaredMethod("copy").apply { isAccessible = true }
        }.getOrNull()?.takeIf { stateCls.isAssignableFrom(it.returnType) }

        val noArgCtor = runCatching {
            stateCls.getDeclaredConstructor().apply { isAccessible = true }
        }.getOrNull()

        val outerCtor = if (noArgCtor == null && policyCls != null) {
            runCatching {
                stateCls.getDeclaredConstructor(policyCls).apply { isAccessible = true }
            }.getOrNull()
        } else {
            null
        }

        val fields = ArrayList<Field>()
        var cur: Class<*>? = stateCls
        while (cur != null && cur != Any::class.java) {
            for (f in cur.declaredFields) {
                if (!Modifier.isStatic(f.modifiers)) {
                    runCatching { f.isAccessible = true }
                    fields.add(f)
                }
            }
            cur = cur.superclass
        }
        return StateCloner(copyMethod, noArgCtor, outerCtor, fields)
    }

    private fun cloneState(state: Any, policy: Any?, cloner: StateCloner?): Any? {
        if (cloner == null) return null
        cloner.copyMethod?.let { m ->
            runCatching { m.invoke(state) }.getOrNull()?.let { return it }
        }
        val instance = when {
            cloner.noArgCtor != null -> runCatching { cloner.noArgCtor.newInstance() }.getOrNull()
            cloner.outerCtor != null && policy != null -> runCatching { cloner.outerCtor.newInstance(policy) }.getOrNull()
            else -> null
        } ?: return null
        return runCatching {
            for (f in cloner.instanceFields) {
                f.set(instance, f.get(state))
            }
            instance
        }.getOrNull()
    }

    private fun restoreHiddenDisplayOnDispose() {
        val ctx = synchronized(sampleLock) {
            val saved = if (currentlyHiddenByUs) lastHiddenCtx else null
            currentlyHiddenByUs = false
            lastHiddenCtx = null
            lastLoggedVisible = null
            saved?.stateRef?.get()?.let { hiddenStates.remove(it) }
            saved
        } ?: return
        val policy = ctx.policyRef.get() ?: return
        val state = ctx.stateRef.get() ?: return
        runCatching { ctx.fVis.setBoolean(state, true) }
        runOnMainThread {
            runCatching {
                ctx.fVis.setBoolean(state, true)
                ctx.updateMethod.invoke(policy, state)
                HookLog.d(id, "restored_hidden_display_on_dispose")
            }.onFailure { HookLog.w(id, "restore_hidden_display_failed", it) }
        }
    }

    private fun triggerHiddenDisplayRefresh(gen: Int) {
        val ctx = synchronized(sampleLock) {
            if (currentlyHiddenByUs) lastHiddenCtx else null
        } ?: return
        val policy = ctx.policyRef.get() ?: return
        val state = ctx.stateRef.get() ?: return
        runOnMainThread {
            val shouldReplay = synchronized(viewLock) { mountGeneration == gen } &&
                synchronized(sampleLock) { currentlyHiddenByUs }
            if (!shouldReplay) return@runOnMainThread
            runCatching {
                ctx.updateMethod.invoke(policy, state)
                HookLog.d(id, "replayed_hidden_display_on_config")
            }.onFailure { HookLog.w(id, "replay_hidden_display_failed", it) }
        }
    }

    private fun sampleTraffic(): TrafficSample {
        val now = SystemClock.elapsedRealtime()
        val tx = TrafficStats.getTotalTxBytes()
        val rx = TrafficStats.getTotalRxBytes()
        return synchronized(sampleLock) {
            if (lastSampleTs == 0L) {
                lastTotalUp = tx
                lastTotalDown = rx
                lastSampleTs = now
                lastUpSpeed = 0.0
                lastDownSpeed = 0.0
                return@synchronized TrafficSample(0.0, 0.0, hasSample = false)
            }
            val elapsed = now - lastSampleTs
            if (elapsed >= MIN_SAMPLE_MS) {
                val dUp = tx - lastTotalUp
                val dDown = rx - lastTotalDown
                lastUpSpeed = if (dUp > 0L) dUp * 1000.0 / elapsed.toDouble() else 0.0
                lastDownSpeed = if (dDown > 0L) dDown * 1000.0 / elapsed.toDouble() else 0.0
                lastTotalUp = tx
                lastTotalDown = rx
                lastSampleTs = now
            }
            TrafficSample(lastUpSpeed, lastDownSpeed, hasSample = true)
        }
    }

    private fun resetSamplingCounters() {
        synchronized(sampleLock) {
            lastTotalUp = 0L
            lastTotalDown = 0L
            lastSampleTs = 0L
            lastUpSpeed = 0.0
            lastDownSpeed = 0.0
        }
    }

    private fun recordAndSyncView(instance: Any?, cfg: Config, gen: Int) {
        if (instance == null) return
        val shouldSync = synchronized(viewLock) {
            if (mountGeneration != gen) return
            val state = trackedViews.getOrPut(instance) { ViewState() }
            needsStyleSync(state, cfg)
        }
        if (shouldSync) {
            runOnMainThread {
                val currentCfg = synchronized(viewLock) {
                    if (mountGeneration != gen) return@runOnMainThread
                    latestConfig
                } ?: return@runOnMainThread
                syncViewStyle(instance, currentCfg, gen)
            }
        }
    }

    private fun ensureTrackedViewsSynced(cfg: Config, gen: Int) {
        val targets = synchronized(viewLock) {
            if (mountGeneration != gen) return
            trackedViews.entries.mapNotNull { (view, state) ->
                if (needsStyleSync(state, cfg)) view else null
            }
        }
        if (targets.isEmpty()) return
        runOnMainThread {
            val currentCfg = synchronized(viewLock) {
                if (mountGeneration != gen) return@runOnMainThread
                latestConfig
            } ?: return@runOnMainThread
            targets.forEach { view -> syncViewStyle(view, currentCfg, gen) }
        }
    }

    private fun ensureViewsSynced(policyInstance: Any?, cfg: Config, gen: Int) {
        val (isEmpty, needsSync) = synchronized(viewLock) {
            if (mountGeneration != gen) return
            val empty = trackedViews.isEmpty()
            val sync = if (empty) {
                cfg.dualRow
            } else {
                trackedViews.values.any { state -> needsStyleSync(state, cfg) }
            }
            empty to sync
        }
        if (!needsSync) return
        runOnMainThread {
            val stillEmpty = synchronized(viewLock) {
                if (mountGeneration != gen) return@runOnMainThread
                trackedViews.isEmpty()
            }
            if (isEmpty && stillEmpty) {
                discoverViews(policyInstance, gen)
            }
            val (currentCfg, targets) = synchronized(viewLock) {
                if (mountGeneration != gen) return@runOnMainThread
                val activeCfg = latestConfig ?: return@runOnMainThread
                val views = trackedViews.entries.mapNotNull { (view, state) ->
                    if (needsStyleSync(state, activeCfg)) view else null
                }
                activeCfg to views
            }
            targets.forEach { view -> syncViewStyle(view, currentCfg, gen) }
        }
    }

    private fun needsStyleSync(state: ViewState, cfg: Config): Boolean =
        if (cfg.dualRow) !state.appliedDualRow || state.appliedSizeSp != cfg.sizeSp
        else state.appliedDualRow

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun discoverViews(policyInstance: Any?, gen: Int) {
        val found = ArrayList<Any>()
        if (policyInstance != null) {
            collectMfvFields(policyInstance, found)
        }
        runCatching {
            val wmgClass = Class.forName("android.view.WindowManagerGlobal")
            val instance = wmgClass.getMethod("getInstance").invoke(null)
            val roots = wmgClass.getDeclaredField("mRoots").apply { isAccessible = true }.get(instance)
                as? Iterable<*> ?: return@runCatching
            roots.forEach { root ->
                val view = HookHelpers.getField(root, "mView") as? View ?: return@forEach
                collectMfvViews(view, found)
            }
        }.onFailure { HookLog.w(id, "discover_views_failed", it) }

        if (found.isEmpty()) return
        synchronized(viewLock) {
            if (mountGeneration != gen) return
            found.forEach { view -> trackedViews.getOrPut(view) { ViewState() } }
        }
    }

    private fun collectMfvFields(instance: Any, out: MutableList<Any>) {
        var cur: Class<*>? = instance.javaClass
        while (cur != null && cur != Any::class.java) {
            for (field in cur.declaredFields) {
                runCatching {
                    field.isAccessible = true
                    val value = field.get(instance)
                    if (value != null && value.javaClass.name == MFV_CLASS) {
                        out.add(value)
                    }
                }
            }
            cur = cur.superclass
        }
    }

    private fun collectMfvViews(view: View, out: MutableList<Any>) {
        if (view.javaClass.name == MFV_CLASS) {
            out.add(view)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                collectMfvViews(view.getChildAt(i), out)
            }
        }
    }

    private fun syncViewStyle(instance: Any, cfg: Config, gen: Int) {
        runCatching {
            val group = getFieldInHierarchy(instance, "mSpeedViewGroup") as? ViewGroup ?: return
            val text = getFieldInHierarchy(instance, "mSpeedText") as? TextView ?: return
            val unit = getFieldInHierarchy(instance, "mSpeedUnit") as? TextView ?: return

            val pair = synchronized(viewLock) {
                if (mountGeneration != gen) return
                val original = originalStyles.getOrPut(instance) {
                    OriginalStyle(
                        textSizePx = text.textSize,
                        unitSizePx = unit.textSize,
                        groupWidth = group.layoutParams?.width ?: NO_WIDTH,
                        textWidth = text.layoutParams?.width ?: NO_WIDTH,
                        unitWidth = unit.layoutParams?.width ?: NO_WIDTH,
                    )
                }
                val state = trackedViews.getOrPut(instance) { ViewState() }
                original to state
            }
            val (original, state) = pair

            if (cfg.dualRow) {
                val shouldApply = synchronized(viewLock) {
                    mountGeneration == gen && (!state.appliedDualRow || state.appliedSizeSp != cfg.sizeSp)
                }
                if (shouldApply) {
                    setLayoutWidth(group, LayoutParams.WRAP_CONTENT)
                    setLayoutWidth(text, LayoutParams.WRAP_CONTENT)
                    setLayoutWidth(unit, LayoutParams.WRAP_CONTENT)
                    text.setTextSize(TypedValue.COMPLEX_UNIT_SP, cfg.sizeSp.toFloat())
                    unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, cfg.sizeSp.toFloat())
                    val superseded = synchronized(viewLock) {
                        if (mountGeneration != gen) {
                            true
                        } else {
                            state.appliedDualRow = true
                            state.appliedSizeSp = cfg.sizeSp
                            false
                        }
                    }
                    if (superseded) {
                        restoreView(instance, original, state)
                    }
                }
            } else {
                val wasApplied = synchronized(viewLock) { state.appliedDualRow }
                if (wasApplied) {
                    restoreView(instance, original, state)
                }
            }
        }.onFailure { HookLog.w(id, "sync_view_style_failed", it) }
    }

    private fun restoreAllViews() {
        val snapshot = synchronized(viewLock) {
            val items = trackedViews.entries.mapNotNull { (view, state) ->
                val original = originalStyles[view]
                if (state.appliedDualRow && original != null) Triple(view, original, state) else null
            }
            trackedViews.clear()
            items
        }
        if (snapshot.isEmpty()) return
        runOnMainThread {
            snapshot.forEach { (view, original, state) -> restoreView(view, original, state) }
        }
    }

    private fun restoreView(instance: Any, original: OriginalStyle, state: ViewState) {
        runCatching {
            val group = getFieldInHierarchy(instance, "mSpeedViewGroup") as? ViewGroup
            val text = getFieldInHierarchy(instance, "mSpeedText") as? TextView
            val unit = getFieldInHierarchy(instance, "mSpeedUnit") as? TextView

            text?.setTextSize(TypedValue.COMPLEX_UNIT_PX, original.textSizePx)
            unit?.setTextSize(TypedValue.COMPLEX_UNIT_PX, original.unitSizePx)
            if (original.groupWidth != NO_WIDTH && group != null) setLayoutWidth(group, original.groupWidth)
            if (original.textWidth != NO_WIDTH && text != null) setLayoutWidth(text, original.textWidth)
            if (original.unitWidth != NO_WIDTH && unit != null) setLayoutWidth(unit, original.unitWidth)
            synchronized(viewLock) {
                state.appliedDualRow = false
                state.appliedSizeSp = -1
            }
        }.onFailure { HookLog.w(id, "restore_view_style_failed", it) }
    }

    private fun setLayoutWidth(view: View, width: Int) {
        val lp = view.layoutParams ?: return
        if (lp.width != width) {
            lp.width = width
            view.layoutParams = lp
        }
    }

    private fun runOnMainThread(action: () -> Unit) {
        val main = Looper.getMainLooper()
        if (main == null || Looper.myLooper() == main) {
            action()
        } else {
            Handler(main).post(action)
        }
    }

    private fun getFieldInHierarchy(instance: Any, name: String): Any? {
        val field = findFieldInHierarchy(instance.javaClass, name) ?: return null
        return runCatching { field.get(instance) }
            .onFailure { HookLog.w(id, "field_get_failed cls=${instance.javaClass.name} name=$name", it) }
            .getOrNull()
    }

    private fun findFieldLogged(cls: Class<*>, name: String): Field? {
        val field = findFieldInHierarchy(cls, name)
        if (field == null) {
            HookLog.w(id, "field_missing cls=${cls.name} name=$name")
        }
        return field
    }

    private fun findFieldInHierarchy(clazz: Class<*>, name: String): Field? {
        var cur: Class<*>? = clazz
        while (cur != null && cur != Any::class.java) {
            val field = runCatching { cur.getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
            if (field != null) return field
            cur = cur.superclass
        }
        return null
    }

    private fun formatSpeed(speed: Double, hideUnit: Boolean, digitLen: Int): String {
        var v = speed
        var idx = 0
        val perSec = if (hideUnit) "" else "/s"
        while (v >= 1024 && idx < UNITS.size - 1) {
            v /= 1024
            idx++
        }
        val df = DecimalFormat()
        val intDigits = if (v < 1.0) 1 else log10(v).toInt() + 1
        df.maximumFractionDigits = min(4 - intDigits, digitLen).coerceAtLeast(0)
        df.isGroupingUsed = false
        return df.format(v) + UNITS[idx] + perSec
    }
}
