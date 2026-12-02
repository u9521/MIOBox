package u9521.mioBox.hook.components.doubleapp

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Process
import android.provider.Settings
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

/**
 * com.zte.cn.doubleapp: allows cloning any launcher-capable app while preventing
 * 999->0 PM fallback self-poisoning and boot-time uninstallation of cloned system apps.
 */
object DoubleAnyApp : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "DoubleAnyApp"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Other.doubleAnyApp)

    private const val DOUBLE_APP_PKG = "com.zte.cn.doubleapp"
    private const val UPDATE_UTILS = "com.zte.cn.doubleapp.common.UpdateUtils"
    private const val APM_MIFAVOR = "android.app.ApplicationPackageManagerMifavor"
    private const val APM = "android.app.ApplicationPackageManager"
    private const val SETTING_DOUBLEAPP_PACKAGES = "doubleapp_package_name"
    private const val USER_DOUBLE_APP = 999
    private const val PER_USER_RANGE = 100_000

    private val EXCLUDED_CORE_PACKAGES = setOf(
        "android",
        "com.android.settings",
        "com.android.systemui",
        "com.zte.mifavor.launcher",
        "com.android.launcher3",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.keychain",
        "com.android.providers.settings",
        "com.android.providers.media",
        "com.android.providers.media.module",
        "com.google.android.providers.media.module",
        "com.android.webview",
        "com.google.android.webview",
        "com.google.android.gms",
        "com.google.android.gsf",
    )

    private val inUninstallSystemApps = ThreadLocal<Boolean>()
    private val protectedAppsCache = ThreadLocal<Set<String>>()
    private val loggedLocalFallbackBlock = AtomicBoolean(false)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Other.doubleAnyApp]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Other.doubleAnyApp]) return
        loggedLocalFallbackBlock.set(false)
        val cl = ctx.classLoader

        hookSupportApps(ctx, config, cl)
        hookDisableLocalFallback(ctx, config, cl)
        hookProtectSystemDoubleApps(ctx, config, cl)
    }

    private fun hookSupportApps(
        ctx: FeatureContext,
        config: ReadOnlySignal<ConfigSnapshot>,
        cl: ClassLoader,
    ) {
        val getSupportApps = HookHelpers.method(cl, UPDATE_UTILS, "getSupportApps")
        val blackListNoArg = HookHelpers.method(cl, UPDATE_UTILS, "getSupportAppsUsingBlackList")
        val blackListWithList = HookHelpers.method(
            cl,
            UPDATE_UTILS,
            "getSupportAppsUsingBlackList",
            List::class.java,
        )
        val targets = listOfNotNull(getSupportApps, blackListNoArg, blackListWithList)
        if (targets.isEmpty()) {
            HookLog.w(id, "target_miss target=$UPDATE_UTILS#getSupportApps")
            return
        }

        val deoptNames = buildList {
            if (getSupportApps != null) add("getSupportApps")
            if (blackListNoArg != null || blackListWithList != null) add("getSupportAppsUsingBlackList")
            if (HookHelpers.methodsNamed(cl, UPDATE_UTILS, "updateAppsWhiteList").isNotEmpty()) {
                add("updateAppsWhiteList")
            }
            if (HookHelpers.methodsNamed(cl, UPDATE_UTILS, "updateAppsListAsynchronous").isNotEmpty()) {
                add("updateAppsListAsynchronous")
            }
        }
        if (deoptNames.isNotEmpty()) {
            Deopt.methods(ctx.module, cl, UPDATE_UTILS, *deoptNames.toTypedArray())
        }

        for (method in targets) {
            hookSupportAppsMethod(ctx, config, cl, method)
        }
    }

    private fun hookSupportAppsMethod(
        ctx: FeatureContext,
        config: ReadOnlySignal<ConfigSnapshot>,
        cl: ClassLoader,
        method: Method,
    ) {
        ctx.hook(method).intercept { chain ->
            if (!config.value[Keys.Other.doubleAnyApp]) return@intercept chain.proceed()
            val context = HookHelpers.getField(chain.thisObject, "mContext") as? Context
            if (context == null) {
                HookLog.w(id, "support_apps_context_missing method=${method.name}")
                return@intercept chain.proceed()
            }
            val apps = collectSupportedApps(context) ?: return@intercept chain.proceed()
            syncDoubleAppSettings(context, cl, apps)
            apps
        }
    }

    private fun hookDisableLocalFallback(
        ctx: FeatureContext,
        config: ReadOnlySignal<ConfigSnapshot>,
        cl: ClassLoader,
    ) {
        val fallbackMethod = HookHelpers.method(
            cl,
            APM_MIFAVOR,
            "needFallbackForDoubleLayInner",
            Context::class.java,
            String::class.java,
            Int::class.javaPrimitiveType!!,
        )
        if (fallbackMethod == null) {
            HookLog.d(id, "target_miss target=$APM_MIFAVOR#needFallbackForDoubleLayInner")
            return
        }

        // Prevent ART AOT inlining into the ~15 *_DoubleApp callers in ApplicationPackageManagerMifavor.
        Deopt.all(ctx.module, cl, APM_MIFAVOR)

        ctx.hook(fallbackMethod).intercept { chain ->
            if (!config.value[Keys.Other.doubleAnyApp]) return@intercept chain.proceed()
            val callingPackage = chain.args.getOrNull(1) as? String
            val currentUserId = Process.myUid() / PER_USER_RANGE
            if (callingPackage == DOUBLE_APP_PKG || currentUserId != USER_DOUBLE_APP) {
                if (loggedLocalFallbackBlock.compareAndSet(false, true)) {
                    HookLog.d(
                        id,
                        "block_local_fallback callingPkg=$callingPackage myUserId=$currentUserId targetUserId=${chain.args.getOrNull(2)}",
                    )
                }
                return@intercept false
            }
            chain.proceed()
        }
        HookLog.d(id, "hook_mounted target=$APM_MIFAVOR#needFallbackForDoubleLayInner")
    }

    private fun hookProtectSystemDoubleApps(
        ctx: FeatureContext,
        config: ReadOnlySignal<ConfigSnapshot>,
        cl: ClassLoader,
    ) {
        val uninstallMethod = HookHelpers.method(cl, UPDATE_UTILS, "uninstallUnsupportSystemApps")
        if (uninstallMethod == null) {
            HookLog.d(id, "target_miss target=$UPDATE_UTILS#uninstallUnsupportSystemApps")
            return
        }
        val deletePackageMethod = HookHelpers.methodsNamed(cl, APM, "deletePackageAsUser")
            .firstOrNull { m ->
                val params = m.parameterTypes
                params.size == 4 &&
                    params[0] == String::class.java &&
                    params[2] == Int::class.javaPrimitiveType &&
                    params[3] == Int::class.javaPrimitiveType
            }
        if (deletePackageMethod == null) {
            HookLog.w(id, "target_miss target=$APM#deletePackageAsUser")
            return
        }

        Deopt.method(ctx.module, cl, UPDATE_UTILS, "uninstallUnsupportSystemApps")

        ctx.hook(uninstallMethod).intercept { chain ->
            if (!config.value[Keys.Other.doubleAnyApp]) return@intercept chain.proceed()
            val prevInUninstall = inUninstallSystemApps.get()
            val prevProtected = protectedAppsCache.get()
            val context = HookHelpers.getField(chain.thisObject, "mContext") as? Context
            val supported = if (context != null) {
                collectSupportedApps(context)?.toSet()
            } else {
                HookLog.w(id, "uninstall_system_apps_context_missing")
                null
            }
            inUninstallSystemApps.set(true)
            protectedAppsCache.set(supported)
            try {
                chain.proceed()
            } finally {
                if (prevInUninstall != null) {
                    inUninstallSystemApps.set(prevInUninstall)
                } else {
                    inUninstallSystemApps.remove()
                }
                if (prevProtected != null) {
                    protectedAppsCache.set(prevProtected)
                } else {
                    protectedAppsCache.remove()
                }
            }
        }

        ctx.hook(deletePackageMethod).intercept { chain ->
            if (!config.value[Keys.Other.doubleAnyApp]) return@intercept chain.proceed()
            if (inUninstallSystemApps.get() != true) return@intercept chain.proceed()
            val pkg = chain.args.getOrNull(0) as? String ?: return@intercept chain.proceed()
            val userId = chain.args.getOrNull(3) as? Int ?: return@intercept chain.proceed()
            if (userId != USER_DOUBLE_APP) return@intercept chain.proceed()

            val protectedApps = protectedAppsCache.get() ?: return@intercept chain.proceed()
            if (!isExcludedPackage(pkg) && pkg in protectedApps) {
                HookLog.d(id, "protect_system_double_app pkg=$pkg userId=$userId")
                return@intercept null
            }
            chain.proceed()
        }
    }

    @SuppressLint("QueryPermissionsNeeded")
    private fun collectSupportedApps(context: Context): List<String>? {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching {
            context.packageManager.queryIntentActivities(launcherIntent, 0)
        }.onFailure {
            HookLog.w(id, "query_launcher_apps_failed", it)
        }.getOrNull() ?: return null

        return resolved.asSequence()
            .mapNotNull { ri ->
                val ai = ri.activityInfo ?: return@mapNotNull null
                if (ai.applicationInfo?.enabled != true) return@mapNotNull null
                ai.packageName?.takeIf { it.isNotEmpty() && !isExcludedPackage(it) }
            }
            .distinct()
            .sorted()
            .toList()
    }

    private fun isExcludedPackage(packageName: String): Boolean =
        packageName.contains(DOUBLE_APP_PKG) || packageName in EXCLUDED_CORE_PACKAGES

    private fun syncDoubleAppSettings(context: Context, cl: ClassLoader, apps: List<String>) {
        runCatching {
            val desired = apps.toString()
            val cr = context.contentResolver
            val current = Settings.Global.getString(cr, SETTING_DOUBLEAPP_PACKAGES)
            if (current == desired) return

            Settings.Global.putString(cr, SETTING_DOUBLEAPP_PACKAGES, desired)
            resetPmDoubleAppCache(cl)
            HookLog.d(id, "synced_doubleapp_settings count=${apps.size}")
        }.onFailure {
            HookLog.w(id, "sync_doubleapp_settings_failed", it)
        }
    }

    @SuppressLint("PrivateApi")
    private fun resetPmDoubleAppCache(cl: ClassLoader) {
        val mifavorClass = HookHelpers.clazz(cl, APM_MIFAVOR) ?: return
        val cacheField = HookHelpers.findField(mifavorClass, "mDoubleAppPackageNames") ?: return
        runCatching {
            cacheField.set(null, "")
        }.onFailure {
            HookLog.w(id, "reset_pm_cache_failed", it)
        }
    }
}
