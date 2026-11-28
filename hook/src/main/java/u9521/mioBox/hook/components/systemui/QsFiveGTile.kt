package u9521.mioBox.hook.components.systemui

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telephony.SubscriptionManager
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import u9521.mioBox.hook.kernel.ReloadPolicy
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

/**
 * Restores RedMagic OS 14 Quick Settings 5G tiles with dynamic single-SIM ("5g") and
 * dual-SIM ("5g1", "5g2") switching plus clean hot-reload teardown.
 */
object QsFiveGTile : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "systemui.qs_five_g_tile"
    override val reloadPolicy: ReloadPolicy = ReloadPolicy.HOT
    override val configSpec = KeyedConfigSpec(Keys.SystemUI.qsFiveGTile)

    private const val CLS_QS_UTILS = "com.zte.utils.QsUtils"
    private const val CLS_QS_UTILS_COMPANION = $$"com.zte.utils.QsUtils$Companion"
    private const val CLS_QS_PANEL_LAYOUT_FEATURE = "com.zte.feature.qs.QSPanelLayoutFeature"
    private const val CLS_QS_FACTORY_IMPL_ADAPT = "com.zte.adapt.mifavor.qs.QSFactoryImplAdapt"
    private const val CLS_BASE_5G_TILE = "com.zte.qs.tiles.Base5GTile"
    private const val CLS_FIVE_G_TILE = "com.zte.qs.tiles.FiveGTile"
    private const val CLS_MSIM_5G_TILE = "com.zte.qs.tiles.MSim5GTile"
    private const val CLS_QS_HOST_ADAPTER = "com.android.systemui.qs.QSHostAdapter"
    private const val CLS_CONTROL_CENTER = "com.zte.controlcenter.ControlCenter"
    private const val CLS_DEPENDENCY = "com.android.systemui.Dependency"
    private const val CLS_EXPANDABLE = "com.android.systemui.animation.Expandable"
    private const val CLS_QS_TILE = "com.android.systemui.plugins.qs.QSTile"
    private const val CLS_SYSTEMUI_APPLICATION = "com.android.systemui.SystemUIApplication"

    private const val TILE_5G = "5g"
    private const val TILE_5G1 = "5g1"
    private const val TILE_5G2 = "5g2"
    private val FIVE_G_TILES = setOf(TILE_5G, TILE_5G1, TILE_5G2)
    private val FIVE_G_TILE_LIST = listOf(TILE_5G, TILE_5G1, TILE_5G2)

    private const val SETTING_QS_TILES = "sysui_qs_tiles"
    private const val INITIAL_MIGRATION_DELAY_MS = 500L
    private const val SUB_DEBOUNCE_MS = 1000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val SYNC_TOKEN = Any()
    private val stateLock = Any()
    private val generation = AtomicInteger(0)

    @Volatile
    private var mountDisposed = false

    private var trackedHostRef: WeakReference<Any>? = null
    private var registeredSubManagerRef: WeakReference<SubscriptionManager>? = null
    private var registeredListener: SubscriptionManager.OnSubscriptionsChangedListener? = null

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.SystemUI.qsFiveGTile]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.qsFiveGTile]) return

        mountDisposed = false
        val mountGen = generation.incrementAndGet()
        val cl = ctx.classLoader

        // Register before hooks so EffectScope LIFO unhooks all 7 hooks first, then cleans up live tiles.
        ctx.onDispose {
            val disposeGen = generation.incrementAndGet()
            mountDisposed = true
            mainHandler.removeCallbacksAndMessages(SYNC_TOKEN)
            detachSubscriptionListener()

            val host = resolveHost(cl)
            synchronized(stateLock) {
                trackedHostRef = null
            }
            if (host != null) {
                dispatchToHost(host) {
                    if (generation.get() == disposeGen) {
                        cleanupLiveTilesAndSpecs(cl, host)
                    }
                }
            }
        }

        installHooks(ctx, mountGen)

        val existingHost = resolveControlCenterQsHost(cl)
        if (existingHost != null) {
            synchronized(stateLock) {
                trackedHostRef = WeakReference(existingHost)
            }
            ensureSubscriptionListenerAttached(cl, existingHost, mountGen)
            scheduleMigrationCheck(cl, mountGen, INITIAL_MIGRATION_DELAY_MS)
        }
    }

    private fun installHooks(ctx: FeatureContext, mountGen: Int) {
        val cl = ctx.classLoader

        // Deoptimize ART AOT-inlined callers so hooks on small ZTE/AOSP methods are not bypassed.
        Deopt.method(ctx.module, cl, CLS_QS_UTILS, "getPossibleTileListZTE")
        Deopt.method(ctx.module, cl, "com.zte.adapt.mifavor.qs.TileQueryHelperAdapt", "getPossibleTilesString")
        Deopt.method(ctx.module, cl, "com.android.systemui.qs.tileimpl.QSFactoryImpl", "createTileInternal")
        Deopt.methods(ctx.module, cl, CLS_FIVE_G_TILE, "init", "handleDestroy", "handleClick")
        Deopt.methods(ctx.module, cl, CLS_MSIM_5G_TILE, "init", "handleDestroy")
        Deopt.method(ctx.module, cl, CLS_BASE_5G_TILE, "handleDestroy")
        Deopt.method(
            ctx.module,
            cl,
            $$"com.zte.qs.tiles.MSim5GTile$mOnSubscriptionsChangedListener$1",
            "onSubscriptionsChanged",
        )

        // Hook 1: QsUtils$Companion#getPossibleTileListZTE() (fallback to QsUtils static method).
        val possibleTileMethod = HookHelpers.method(cl, CLS_QS_UTILS_COMPANION, "getPossibleTileListZTE")
            ?: HookHelpers.method(cl, CLS_QS_UTILS, "getPossibleTileListZTE")
        if (possibleTileMethod == null) {
            HookLog.w(id, "target_method_miss target=$CLS_QS_UTILS#getPossibleTileListZTE")
        } else {
            ctx.hook(possibleTileMethod).intercept { chain ->
                val raw = chain.proceed()
                val listStr = raw as? String ?: return@intercept raw
                val useDual = resolveUseDualTiles(resolveContext(cl))
                val tokens = listStr.split(',')
                    .asSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && it !in FIVE_G_TILES }
                    .toMutableList()
                if (useDual) {
                    tokens.add(TILE_5G1)
                    tokens.add(TILE_5G2)
                } else {
                    tokens.add(TILE_5G)
                }
                tokens.joinToString(",")
            }
        }

        // Hook 2: QSPanelLayoutFeature#shouldCreateTile(String) — avoids stock "5g1,5g2".contains("5g") bug.
        HookHelpers.method(cl, CLS_QS_PANEL_LAYOUT_FEATURE, "shouldCreateTile", String::class.java)?.let { m ->
            ctx.hook(m).intercept { chain ->
                when (chain.getArg(0) as? String) {
                    TILE_5G -> !resolveUseDualTiles(resolveContext(cl))
                    TILE_5G1, TILE_5G2 -> resolveUseDualTiles(resolveContext(cl))
                    else -> chain.proceed()
                }
            }
        } ?: HookLog.w(id, "target_method_miss target=$CLS_QS_PANEL_LAYOUT_FEATURE#shouldCreateTile")

        // Hook 3: QSFactoryImplAdapt#isDisableTile(String)
        HookHelpers.method(cl, CLS_QS_FACTORY_IMPL_ADAPT, "isDisableTile", String::class.java)?.let { m ->
            ctx.hook(m).intercept { chain ->
                val spec = chain.getArg(0) as? String
                if (spec in FIVE_G_TILES) false else chain.proceed()
            }
        } ?: HookLog.w(id, "target_method_miss target=$CLS_QS_FACTORY_IMPL_ADAPT#isDisableTile")

        // Hook 4: QSFactoryImplAdapt#createTile(String, boolean)
        HookHelpers.method(
            cl,
            CLS_QS_FACTORY_IMPL_ADAPT,
            "createTile",
            String::class.java,
            java.lang.Boolean.TYPE,
        )?.let { m ->
            ctx.hook(m).intercept { chain ->
                val spec = chain.getArg(0) as? String
                if (spec !in FIVE_G_TILES) return@intercept chain.proceed()

                val isEditMode = (chain.getArg(1) as? Boolean) ?: false
                val useDual = resolveUseDualTiles(resolveContext(cl))
                val factory = chain.thisObject ?: return@intercept null

                when (spec) {
                    TILE_5G -> {
                        if (useDual) null else createSingleFiveGTile(factory, isEditMode)
                    }

                    TILE_5G1, TILE_5G2 -> {
                        if (!useDual) {
                            null
                        } else {
                            val slot = if (spec == TILE_5G1) 0 else 1
                            createMSimFiveGTile(factory, slot, isEditMode)
                        }
                    }

                    else -> chain.proceed()
                }
            }
        } ?: HookLog.w(id, "target_method_miss target=$CLS_QS_FACTORY_IMPL_ADAPT#createTile")

        // Hook 5: Base5GTile#isAvailable()
        HookHelpers.method(cl, CLS_BASE_5G_TILE, "isAvailable")?.let { m ->
            ctx.hook(m).intercept { true }
        } ?: HookLog.w(id, "target_method_miss target=$CLS_BASE_5G_TILE#isAvailable")

        // Hook 6: MSim5GTile#updateSubId() — bounds-safe guard against empty subscriptionIds array.
        val setMSubIdMethod = HookHelpers.method(cl, CLS_BASE_5G_TILE, "setMSubId", Integer.TYPE)
            ?: HookHelpers.method(cl, CLS_MSIM_5G_TILE, "setMSubId", Integer.TYPE)
        HookHelpers.method(cl, CLS_MSIM_5G_TILE, "updateSubId")?.let { m ->
            ctx.hook(m).intercept { chain ->
                val tile = chain.thisObject ?: return@intercept chain.proceed()
                val subManager = HookHelpers.getField(tile, "mSubManager") as? SubscriptionManager
                val slot = HookHelpers.getField(tile, "mSlot") as? Int
                if (subManager == null || slot == null) {
                    return@intercept chain.proceed()
                }
                val ids = runCatching { getSubscriptionIdsSafe(subManager, slot) }
                    .onFailure { HookLog.w(id, "getSubscriptionIds_failed slot=$slot", it) }
                    .getOrNull()
                val subId = if (ids != null && ids.isNotEmpty()) ids[0] else -1
                val setter = setMSubIdMethod ?: findMethodInHierarchy(tile.javaClass, "setMSubId", Integer.TYPE)
                if (setter != null) {
                    runCatching { setter.invoke(tile, subId) }
                        .onFailure { HookLog.w(id, "setMSubId_failed subId=$subId", it) }
                }
                null
            }
        } ?: HookLog.w(id, "target_method_miss target=$CLS_MSIM_5G_TILE#updateSubId")

        // Hook 7: FiveGTile#handleClick(Expandable) — restore toggle in OS16 where FiveGTile overrides it to no-op.
        val expandableCls = HookHelpers.clazz(cl, CLS_EXPANDABLE)
        val fiveGClickMethod = expandableCls?.let {
            HookHelpers.method(cl, CLS_FIVE_G_TILE, "handleClick", it)
        } ?: HookHelpers.methodsNamed(cl, CLS_FIVE_G_TILE, "handleClick").firstOrNull()
        val baseSwitchStateMethod = HookHelpers.method(cl, CLS_BASE_5G_TILE, "switchState")
        if (fiveGClickMethod != null && baseSwitchStateMethod != null) {
            ctx.hook(fiveGClickMethod).intercept { chain ->
                val tile = chain.thisObject ?: return@intercept null
                if ((HookHelpers.getField(tile, "mSimAvailable") as? Boolean) == true) {
                    HookHelpers.setField(tile, "mClickedInStateChanging", true)
                    runCatching { baseSwitchStateMethod.invoke(tile) }
                        .onFailure { HookLog.w(id, "five_g_switch_state_failed", it) }
                }
                null
            }
        } else {
            HookLog.w(id, "target_method_miss target=$CLS_FIVE_G_TILE#handleClick")
        }

        // Hook 8: QSHostAdapter constructors — discovery fallback when host initializes after mount.
        HookHelpers.clazz(cl, CLS_QS_HOST_ADAPTER)?.let { hostCls ->
            hostCls.declaredConstructors.forEach { ctor ->
                ctx.hook(ctor).intercept { chain ->
                    val result = chain.proceed()
                    if (!mountDisposed && generation.get() == mountGen) {
                        chain.thisObject?.let { host ->
                            synchronized(stateLock) {
                                trackedHostRef = WeakReference(host)
                            }
                            ensureSubscriptionListenerAttached(cl, host, mountGen)
                            scheduleMigrationCheck(cl, mountGen, INITIAL_MIGRATION_DELAY_MS)
                        }
                    }
                    result
                }
            }
        } ?: HookLog.w(id, "class_missing target=$CLS_QS_HOST_ADAPTER")
    }

    private fun createSingleFiveGTile(factory: Any, isEditMode: Boolean): Any? =
        runCatching {
            val provider = HookHelpers.getField(factory, "mFiveGTileProvider") ?: return@runCatching null
            val tile = invokeProviderGet(provider) ?: return@runCatching null
            val initMethod = findMethodInHierarchy(tile.javaClass, "init", java.lang.Boolean.TYPE)
                ?: return@runCatching null
            initMethod.invoke(tile, isEditMode)
            tile
        }.onFailure {
            HookLog.w(id, "create_5g_tile_failed editMode=$isEditMode", it)
        }.getOrNull()

    private fun createMSimFiveGTile(factory: Any, slot: Int, isEditMode: Boolean): Any? =
        runCatching {
            val provider = HookHelpers.getField(factory, "mMSim5GTileProvider") ?: return@runCatching null
            val tile = invokeProviderGet(provider) ?: return@runCatching null
            val initMethod = findMethodInHierarchy(tile.javaClass, "init", Integer.TYPE, java.lang.Boolean.TYPE)
                ?: return@runCatching null
            initMethod.invoke(tile, slot, isEditMode)
            tile
        }.onFailure {
            HookLog.w(id, "create_msim_5g_tile_failed slot=$slot editMode=$isEditMode", it)
        }.getOrNull()

    private fun invokeProviderGet(provider: Any): Any? {
        val getMethod = findMethodInHierarchy(provider.javaClass, "get")
            ?: provider.javaClass.getMethod("get").apply { isAccessible = true }
        return getMethod.invoke(provider)
    }

    private fun resolveUseDualTiles(context: Context?): Boolean {
        val count = getActiveSubCount(context)
        if (count >= 2) return true
        if (count == 1) return false

        // During boot / transient 0-SIM states, preserve dual-SIM tiles if already present in settings.
        val cr = context?.contentResolver ?: return false
        val savedTiles = runCatching { Settings.Secure.getString(cr, SETTING_QS_TILES) }.getOrNull()
            ?: return false
        return savedTiles.split(',')
            .asSequence()
            .map { it.trim() }
            .any { it == TILE_5G1 || it == TILE_5G2 }
    }

    @SuppressLint("MissingPermission")
    private fun getActiveSubCount(context: Context?): Int {
        if (context == null) return 0
        return runCatching {
            val sm = context.getSystemService(SubscriptionManager::class.java) ?: return@runCatching 0
            sm.activeSubscriptionInfoCount
        }.getOrDefault(0)
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun getSubscriptionIdsSafe(subManager: SubscriptionManager, slot: Int): IntArray? =
        subManager.getSubscriptionIds(slot)

    // SystemUIApplication has no <clinit>, so reading pThis is safe on cold boot;
    // mSysUIComponent is set only after onCreate() has initialized AppTools and Dagger.
    private fun getReadySystemUiApp(cl: ClassLoader): Any? = runCatching {
        val appCls = HookHelpers.clazz(cl, CLS_SYSTEMUI_APPLICATION) ?: return@runCatching null
        val app = appCls.getDeclaredField("pThis").apply { isAccessible = true }.get(null)
            ?: return@runCatching null
        if (HookHelpers.getField(app, "mSysUIComponent") != null) app else null
    }.getOrNull()

    private fun isSystemUiAppReady(cl: ClassLoader): Boolean = getReadySystemUiApp(cl) != null

    private fun resolveContext(cl: ClassLoader, hostHint: Any? = null): Context? {
        val host = hostHint ?: resolveHost(cl)
        if (host != null) {
            val ctx = HookHelpers.getField(host, "context") as? Context
                ?: HookHelpers.getField(host, "mContext") as? Context
                ?: runCatching {
                    findMethodInHierarchy(host.javaClass, "getContext")?.invoke(host) as? Context
                }.getOrNull()
            if (ctx != null) return ctx
        }
        val app = getReadySystemUiApp(cl) ?: return null
        return (app as? Context)?.applicationContext ?: app as? Context
    }

    private fun resolveHost(cl: ClassLoader): Any? =
        synchronized(stateLock) { trackedHostRef?.get() } ?: resolveControlCenterQsHost(cl)

    private fun resolveControlCenterQsHost(cl: ClassLoader): Any? {
        if (!isSystemUiAppReady(cl)) return null
        return runCatching {
            val depCls = HookHelpers.clazz(cl, CLS_DEPENDENCY) ?: return@runCatching null
            val sDep = depCls.getDeclaredField("sDependency").apply { isAccessible = true }.get(null)
                ?: return@runCatching null
            val ccCls = HookHelpers.clazz(cl, CLS_CONTROL_CENTER) ?: return@runCatching null
            val getMethod = findMethodInHierarchy(depCls, "get", Class::class.java) ?: return@runCatching null
            val cc = getMethod.invoke(sDep, ccCls)
                ?: depCls.getMethod("get", Class::class.java).invoke(null, ccCls)
                ?: return@runCatching null
            val qsHost = findMethodInHierarchy(ccCls, "getQsHost")?.invoke(cc)
                ?: HookHelpers.getField(cc, "qsHost")
            qsHost
        }.getOrNull()
    }

    private fun ensureSubscriptionListenerAttached(cl: ClassLoader, hostHint: Any?, expectedGen: Int) {
        postOrRunOnMain(mainHandler) {
            if (mountDisposed || generation.get() != expectedGen) return@postOrRunOnMain
            synchronized(stateLock) {
                if (registeredListener != null) return@postOrRunOnMain
            }

            val context = resolveContext(cl, hostHint) ?: return@postOrRunOnMain
            val subManager = runCatching {
                context.getSystemService(SubscriptionManager::class.java)
            }.onFailure {
                HookLog.w(id, "getSystemService(SubscriptionManager) failed", it)
            }.getOrNull() ?: return@postOrRunOnMain

            val listener = object : SubscriptionManager.OnSubscriptionsChangedListener() {
                override fun onSubscriptionsChanged() {
                    if (mountDisposed || generation.get() != expectedGen) return
                    scheduleMigrationCheck(cl, expectedGen, SUB_DEBOUNCE_MS)
                }
            }

            runCatching {
                subManager.addOnSubscriptionsChangedListener(context.mainExecutor, listener)
                synchronized(stateLock) {
                    if (mountDisposed || generation.get() != expectedGen) {
                        runCatching { subManager.removeOnSubscriptionsChangedListener(listener) }
                        return@postOrRunOnMain
                    }
                    registeredSubManagerRef = WeakReference(subManager)
                    registeredListener = listener
                }
                HookLog.d(id, "subscription_listener_registered")
            }.onFailure {
                HookLog.w(id, "addOnSubscriptionsChangedListener failed", it)
            }
        }
    }

    private fun detachSubscriptionListener() {
        val subManager: SubscriptionManager?
        val listener: SubscriptionManager.OnSubscriptionsChangedListener?
        synchronized(stateLock) {
            subManager = registeredSubManagerRef?.get()
            listener = registeredListener
            registeredSubManagerRef = null
            registeredListener = null
        }
        if (subManager != null && listener != null) {
            runCatching { subManager.removeOnSubscriptionsChangedListener(listener) }
                .onFailure { HookLog.w(id, "removeOnSubscriptionsChangedListener failed", it) }
        }
    }

    private fun scheduleMigrationCheck(cl: ClassLoader, expectedGen: Int, delayMs: Long) {
        mainHandler.removeCallbacksAndMessages(SYNC_TOKEN)
        mainHandler.postDelayed(
            {
                if (mountDisposed || generation.get() != expectedGen) return@postDelayed
                val host = resolveHost(cl) ?: return@postDelayed
                migrateActive5gTilesIfNeeded(cl, host, expectedGen)
            },
            SYNC_TOKEN,
            delayMs,
        )
    }

    private fun migrateActive5gTilesIfNeeded(cl: ClassLoader, host: Any, expectedGen: Int) {
        dispatchToHost(host) {
            if (mountDisposed || generation.get() != expectedGen) return@dispatchToHost
            val context = resolveContext(cl, host) ?: return@dispatchToHost
            val count = getActiveSubCount(context)
            if (count == 0) return@dispatchToHost

            val wantDual = count >= 2
            val getSpecs = findMethodInHierarchy(host.javaClass, "getSpecs")
            val changeTilesByUser = findMethodInHierarchy(
                host.javaClass,
                "changeTilesByUser",
                List::class.java,
                List::class.java,
            )
            if (getSpecs == null || changeTilesByUser == null) {
                HookLog.w(id, "method_missing target=${host.javaClass.name}#changeTilesByUser")
                return@dispatchToHost
            }

            runCatching {
                @Suppress("UNCHECKED_CAST")
                val currentSpecs = (getSpecs.invoke(host) as? List<String>) ?: return@runCatching
                val updated = currentSpecs.toMutableList()
                if (migrateTileListInPlace(updated, wantDual)) {
                    changeTilesByUser.invoke(host, currentSpecs, updated)
                }
            }.onFailure { HookLog.w(id, "migrate_5g_tiles_failed wantDual=$wantDual", it) }
        }
    }

    private fun migrateTileListInPlace(list: MutableList<String>, wantDual: Boolean): Boolean {
        if (list.none { it in FIVE_G_TILES }) return false

        if (wantDual) {
            val firstIdx = list.indexOf(TILE_5G)
            if (firstIdx < 0) return false
            val toInsert = ArrayList<String>(2)
            if (!list.contains(TILE_5G1)) toInsert.add(TILE_5G1)
            if (!list.contains(TILE_5G2)) toInsert.add(TILE_5G2)
            list.removeAt(firstIdx)
            if (toInsert.isNotEmpty()) {
                list.addAll(firstIdx, toInsert)
            }
            list.removeAll { it == TILE_5G }
            return true
        } else {
            val firstIdx = list.indexOfFirst { it == TILE_5G1 || it == TILE_5G2 }
            if (firstIdx < 0) return false
            if (!list.contains(TILE_5G)) {
                list[firstIdx] = TILE_5G
            }
            list.removeAll { it == TILE_5G1 || it == TILE_5G2 }
            return true
        }
    }

    private fun cleanupLiveTilesAndSpecs(cl: ClassLoader, host: Any) {
        val getTiles = findMethodInHierarchy(host.javaClass, "getTiles")
        val getTileSpec = HookHelpers.clazz(cl, CLS_QS_TILE)?.let { findMethodInHierarchy(it, "getTileSpec") }
        val liveTiles = runCatching { getTiles?.invoke(host) as? Collection<*> }.getOrNull()
        if (liveTiles != null) {
            for (tile in liveTiles) {
                if (tile == null) continue
                val spec = runCatching {
                    (getTileSpec ?: findMethodInHierarchy(tile.javaClass, "getTileSpec"))?.invoke(tile) as? String
                }.getOrNull()
                if (spec in FIVE_G_TILE_LIST) {
                    cleanupTileListeners(cl, tile)
                }
            }
        }

        val getSpecs = findMethodInHierarchy(host.javaClass, "getSpecs")
        val changeTilesByUser = findMethodInHierarchy(
            host.javaClass,
            "changeTilesByUser",
            List::class.java,
            List::class.java,
        ) ?: return

        runCatching {
            @Suppress("UNCHECKED_CAST")
            val currentSpecs = (getSpecs?.invoke(host) as? List<String>) ?: return@runCatching
            val updated = currentSpecs.toMutableList()
            if (updated.removeAll { it in FIVE_G_TILES }) {
                changeTilesByUser.invoke(host, currentSpecs, updated)
            }
        }.onFailure { HookLog.w(id, "cleanup_tile_specs_failed", it) }
    }

    private fun cleanupTileListeners(cl: ClassLoader, tile: Any) {
        runCatching {
            HookHelpers.method(cl, CLS_BASE_5G_TILE, "unregisterTelephonyCallback")?.invoke(tile)
        }.onFailure { HookLog.w(id, "unregisterTelephonyCallback_failed", it) }

        runCatching {
            (HookHelpers.getField(tile, "mFiveGHandler") as? Handler)?.removeCallbacksAndMessages(null)
        }.onFailure { HookLog.w(id, "clear_five_g_handler_failed", it) }

        val isFiveGTile = HookHelpers.clazz(cl, CLS_FIVE_G_TILE)?.isInstance(tile) == true
        if (isFiveGTile) {
            runCatching {
                val receiver = HookHelpers.getField(tile, "mSimChangeReceiver") as? BroadcastReceiver
                val dispatcher = HookHelpers.getField(tile, "mDispatcher")
                if (receiver != null && dispatcher != null) {
                    findMethodInHierarchy(dispatcher.javaClass, "unregisterReceiver", BroadcastReceiver::class.java)
                        ?.invoke(dispatcher, receiver)
                }
            }.onFailure { HookLog.w(id, "unregister_sim_receiver_failed", it) }

            runCatching {
                val phoneListener = HookHelpers.getField(tile, "mPhoneStateListener")
                val telephonyManager = HookHelpers.getField(tile, "mTelephonyListenerManager")
                if (phoneListener != null && telephonyManager != null) {
                    findRemoveActiveDataSubListenerMethod(
                        telephonyManager.javaClass,
                        phoneListener,
                    )?.invoke(telephonyManager, phoneListener)
                }
            }.onFailure { HookLog.w(id, "remove_active_data_sub_listener_failed", it) }
        }

        val isMSim5GTile = HookHelpers.clazz(cl, CLS_MSIM_5G_TILE)?.isInstance(tile) == true
        if (isMSim5GTile) {
            runCatching {
                val listener = HookHelpers.getField(tile, "mOnSubscriptionsChangedListener")
                    as? SubscriptionManager.OnSubscriptionsChangedListener
                val subManager = HookHelpers.getField(tile, "mSubManager") as? SubscriptionManager
                if (listener != null && subManager != null) {
                    subManager.removeOnSubscriptionsChangedListener(listener)
                }
            }.onFailure { HookLog.w(id, "remove_msim_sub_listener_failed", it) }
        }
    }

    private fun dispatchToHost(host: Any, action: () -> Unit) {
        val executor = HookHelpers.getField(host, "mMainExecutor") as? Executor
            ?: (HookHelpers.getField(host, "context") as? Context)?.mainExecutor
        if (executor != null) {
            runCatching { executor.execute(action) }
                .onFailure {
                    HookLog.w(id, "host_main_executor_failed", it)
                    postOrRunOnMain(mainHandler, action)
                }
        } else {
            postOrRunOnMain(mainHandler, action)
        }
    }

    private fun findMethodInHierarchy(startCls: Class<*>?, name: String, vararg params: Class<*>): Method? {
        var cur: Class<*>? = startCls
        while (cur != null && cur != Any::class.java) {
            runCatching {
                return cur.getDeclaredMethod(name, *params).apply { isAccessible = true }
            }
            cur = cur.superclass
        }
        return null
    }

    private fun findRemoveActiveDataSubListenerMethod(startCls: Class<*>?, listener: Any): Method? {
        var cur: Class<*>? = startCls
        while (cur != null && cur != Any::class.java) {
            for (m in cur.declaredMethods) {
                if (
                    m.name == "removeActiveDataSubscriptionIdListener" &&
                    m.parameterCount == 1 &&
                    m.parameterTypes[0].isInstance(listener)
                ) {
                    m.isAccessible = true
                    return m
                }
            }
            cur = cur.superclass
        }
        return null
    }
}
