package u9521.mioBox.hook.components.systemui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import java.util.concurrent.atomic.AtomicInteger

/** Hot-reloadable auto-hide of the status bar Bluetooth icon unless a device is connected. */
object AutoHideBluetoothIcon : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "AutoHideBluetoothIcon"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.autoHideBluetoothIcon)

    private const val ICON_CONTROLLER_IMPL = "com.android.systemui.statusbar.phone.ui.StatusBarIconControllerImpl"
    private const val ICON_CONTROLLER_IFACE = "com.android.systemui.statusbar.phone.ui.StatusBarIconController"
    private const val BLUETOOTH_CONTROLLER = "com.android.systemui.statusbar.policy.BluetoothController"
    private const val BLUETOOTH_POLICY_FEATURE = "com.zte.feature.bluetooth.BluetoothPolicyFeature"
    private const val DEPENDENCY = "com.android.systemui.Dependency"
    private const val FEATURE = "com.zte.base.Feature"
    private const val INTERNAL_RES = "internal.Res"
    private const val DEFAULT_BT_SLOT = "bluetooth"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val generation = AtomicInteger(0)

    @Volatile
    private var cachedBluetoothSlot: String? = null

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.SystemUI.autoHideBluetoothIcon]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.autoHideBluetoothIcon]) return

        val mountGen = generation.incrementAndGet()
        val cl = ctx.classLoader

        // Register cleanup before hooks so EffectScope LIFO unhooks first, then refreshes icon state.
        ctx.onDispose {
            val disposeGen = generation.incrementAndGet()
            postOrRunOnMain(mainHandler) {
                if (generation.get() == disposeGen) {
                    refreshBluetoothIcon(cl, mounted = false)
                }
            }
        }

        // setIconVisibility(String, boolean) delegates to setIconVisibility(String, boolean, int).
        val targetMethod = HookHelpers.method(
            cl,
            ICON_CONTROLLER_IMPL,
            "setIconVisibility",
            String::class.java,
            java.lang.Boolean.TYPE,
            Integer.TYPE,
        ) ?: HookHelpers.method(
            cl,
            ICON_CONTROLLER_IMPL,
            "setIconVisibility",
            String::class.java,
            java.lang.Boolean.TYPE,
        )
        if (targetMethod == null) {
            HookLog.w(id, "target_method_miss target=$ICON_CONTROLLER_IMPL#setIconVisibility")
            return
        }

        val btControllerCls = HookHelpers.clazz(cl, BLUETOOTH_CONTROLLER)
        val isBtConnectedMethod = btControllerCls?.let {
            HookHelpers.method(cl, it.name, "isBluetoothConnected")
        }
        val featureGetMethod = HookHelpers.method(cl, FEATURE, "get", String::class.java)
        val btPolicyGetBtMethod = HookHelpers.method(cl, BLUETOOTH_POLICY_FEATURE, "getBluetooth")

        ctx.hook(targetMethod).intercept { chain ->
            val slot = chain.getArg(0) as? String
            val visible = chain.getArg(1) as? Boolean
            if (slot == null || visible != true) {
                return@intercept chain.proceed()
            }

            val context = (HookHelpers.getField(chain.thisObject, "mContext") as? Context)
                ?: currentApplicationContext()
            val btSlot = resolveBluetoothSlot(cl, context)
            if (slot != btSlot) {
                return@intercept chain.proceed()
            }

            val connected = runCatching {
                val controller = btControllerCls?.let { resolveDependency(cl, it) }
                    ?: featureGetMethod?.invoke(null, "BLUETOOTH_POLICY")?.let { btPolicyGetBtMethod?.invoke(it) }
                controller?.let { isBtConnectedMethod?.invoke(it) as? Boolean }
            }.onFailure { HookLog.w(id, "query_bluetooth_connected_failed", it) }.getOrNull()

            if (connected == false) {
                val args = chain.args.toMutableList()
                args[1] = false
                chain.proceed(args.toTypedArray())
            } else {
                chain.proceed()
            }
        }

        postOrRunOnMain(mainHandler) {
            if (generation.get() == mountGen) {
                refreshBluetoothIcon(cl, mounted = true)
            }
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun resolveBluetoothSlot(cl: ClassLoader, context: Context?): String {
        cachedBluetoothSlot?.let { return it }
        if (context == null) return DEFAULT_BT_SLOT

        val resolved = runCatching {
            val res = context.resources
            val intlId = res.getIdentifier("intl_status_bar_bluetooth", "string", context.packageName)
            if (intlId != 0) {
                val resCls = HookHelpers.clazz(cl, INTERNAL_RES)
                val getIdMethod = resCls?.let {
                    HookHelpers.method(cl, it.name, "getId", Context::class.java, Integer.TYPE)
                }
                val realId = (getIdMethod?.invoke(null, context, intlId) as? Int) ?: intlId
                if (realId != 0) {
                    val value = context.getString(realId)
                    if (value.isNotEmpty()) return@runCatching value
                }
            }
            val androidId = res.getIdentifier("status_bar_bluetooth", "string", "android")
            if (androidId != 0) {
                val value = res.getString(androidId)
                if (value.isNotEmpty()) return@runCatching value
            }
            DEFAULT_BT_SLOT
        }.onFailure { HookLog.w(id, "resolve_bluetooth_slot_failed", it) }.getOrDefault(DEFAULT_BT_SLOT)

        cachedBluetoothSlot = resolved
        return resolved
    }

    private fun refreshBluetoothIcon(cl: ClassLoader, mounted: Boolean) {
        val handledByPolicy = runCatching {
            val featureGet = HookHelpers.method(cl, FEATURE, "get", String::class.java) ?: return@runCatching false
            val policy = featureGet.invoke(null, "BLUETOOTH_POLICY") ?: return@runCatching false
            val getIc = HookHelpers.method(cl, BLUETOOTH_POLICY_FEATURE, "getIconController")
            if (getIc?.invoke(policy) == null) return@runCatching false
            val updateMethod = HookHelpers.method(cl, BLUETOOTH_POLICY_FEATURE, "updateBluetoothWithLevel")
                ?: return@runCatching false
            (updateMethod.invoke(policy) as? Boolean) == true
        }.onFailure { HookLog.w(id, "refresh_via_bluetooth_policy_failed", it) }.getOrDefault(false)
        if (handledByPolicy) return

        runCatching {
            val icCls = HookHelpers.clazz(cl, ICON_CONTROLLER_IFACE) ?: return@runCatching
            val btCls = HookHelpers.clazz(cl, BLUETOOTH_CONTROLLER) ?: return@runCatching
            val iconController = resolveDependency(cl, icCls) ?: return@runCatching
            val btController = resolveDependency(cl, btCls) ?: return@runCatching
            val enabled = (HookHelpers.method(cl, btCls.name, "isBluetoothEnabled")
                ?.invoke(btController) as? Boolean) ?: return@runCatching
            val connected = (HookHelpers.method(cl, btCls.name, "isBluetoothConnected")
                ?.invoke(btController) as? Boolean) ?: return@runCatching
            val slot = resolveBluetoothSlot(cl, currentApplicationContext())
            val setVis = HookHelpers.method(
                cl,
                icCls.name,
                "setIconVisibility",
                String::class.java,
                java.lang.Boolean.TYPE,
            ) ?: return@runCatching
            setVis.invoke(iconController, slot, if (mounted) (enabled && connected) else enabled)
        }.onFailure { HookLog.w(id, "refresh_via_dependency_failed", it) }
    }

    private fun resolveDependency(cl: ClassLoader, targetCls: Class<*>): Any? {
        val depCls = HookHelpers.clazz(cl, DEPENDENCY) ?: return null
        val sDepField = runCatching {
            depCls.getDeclaredField("sDependency").apply { isAccessible = true }
        }.getOrNull() ?: return null
        if (sDepField.get(null) == null) return null
        val depGet = HookHelpers.method(cl, DEPENDENCY, "get", Class::class.java) ?: return null
        return depGet.invoke(null, targetCls)
    }

    @SuppressLint("PrivateApi")
    private fun currentApplicationContext(): Context? =
        runCatching {
            Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication")
                .invoke(null) as? Context
        }.getOrNull()
}
