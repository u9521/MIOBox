package u9521.mioBox.hook.components.systemui

import android.app.ActivityManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.widget.RelativeLayout
import android.widget.Toast
import u9521.mioBox.config.i18n.HookStrings
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** Redirects quick settings header date and search shortcuts. */
object QsHeaderShortcut : FeaturePlugin<QsHeaderShortcut.Config> {
    data class Config(
        val redirCalendar: Boolean,
        val redirSearch: Boolean,
    )

    @Suppress("UseKtx")
    private val CALENDAR_URI: Uri = Uri.parse("content://com.android.calendar/time")

    @Suppress("UseKtx")
    private val HTTPS_URI: Uri = Uri.parse("https://")

    override val id: String = "QsHeaderShortcut"
    override val configSpec: ConfigSpec<Config> = object : ConfigSpec<Config> {
        override fun project(snapshot: ConfigSnapshot): Config = Config(
            redirCalendar = snapshot[Keys.SystemUI.qsShortcutRedirCalendar],
            redirSearch = snapshot[Keys.SystemUI.qsShortcutRedirSearch],
        )

        override fun needsRemount(oldConfig: Config, newConfig: Config): Boolean = false
    }

    override fun isEnabled(config: Config): Boolean =
        config.redirCalendar || config.redirSearch

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<Config>) {
        val cl = ctx.classLoader
        val ccCls = HookHelpers.clazz(cl, "com.zte.controlcenter.widget.CCHeaderView") ?: return
        val startActivityMe = HookHelpers.method(
            cl,
            ccCls.name,
            "postStartActivityDismissingKeyguard",
            Intent::class.java,
        ) ?: run {
            HookLog.w(id, "postStartActivityDismissingKeyguard not found on ${ccCls.name}")
            return
        }

        HookHelpers.method(cl, ccCls.name, "handleClickDate")?.let { m ->
            ctx.hook(m).intercept { chain ->
                if (!config.value.redirCalendar) return@intercept chain.proceed()
                runCatching {
                    startActivityMe.invoke(
                        chain.thisObject,
                        Intent(Intent.ACTION_VIEW, CALENDAR_URI),
                    )
                }.onFailure {
                    HookLog.w(id, "handleClickDate redirect failed", it)
                }
                null
            }
        }

        HookHelpers.method(cl, ccCls.name, "handleClickSearch")?.let { m ->
            ctx.hook(m).intercept { chain ->
                if (!config.value.redirSearch) return@intercept chain.proceed()
                runCatching {
                    val view = chain.thisObject as? RelativeLayout
                    if (view == null) {
                        HookLog.w(id, "handleClickSearch unexpected receiver=${chain.thisObject?.javaClass?.name}")
                        return@runCatching
                    }
                    val targetIntent = resolveSearchBrowserIntent(view)
                    if (targetIntent != null) {
                        startActivityMe.invoke(chain.thisObject, targetIntent)
                    } else {
                        HookLog.d(id, "no_default_browser")
                        showNoDefaultBrowserToast(view)
                    }
                }.onFailure {
                    HookLog.w(id, "handleClickSearch redirect failed", it)
                }
                null
            }
        }
    }

    @Suppress("QueryPermissionsNeeded", "DEPRECATION")
    private fun resolveSearchBrowserIntent(view: RelativeLayout): Intent? {
        val baseContext = view.context ?: return null
        val currentUserId = getCurrentUserId()
        val userContext = resolveUserContext(baseContext, currentUserId)
        val userPm = userContext.packageManager

        for (pkg in getBrowserRoleHolders(userContext, currentUserId)) {
            if (pkg.isBlank() || pkg == "android") continue
            buildBrowserLaunchIntent(userPm, pkg)?.let { return it }
        }

        val viewIntent = Intent(Intent.ACTION_VIEW, HTTPS_URI)
        val candidates = runCatching {
            userPm.queryIntentActivities(viewIntent, PackageManager.MATCH_DEFAULT_ONLY)
        }.onFailure {
            HookLog.w(id, "queryIntentActivities(ACTION_VIEW) failed", it)
        }.getOrDefault(emptyList())

        val resolved = runCatching {
            userPm.resolveActivity(viewIntent, PackageManager.MATCH_DEFAULT_ONLY)
        }.onFailure {
            HookLog.w(id, "resolveActivity(ACTION_VIEW) failed", it)
        }.getOrNull()

        if (isRealBrowserTarget(resolved, candidates)) {
            val pkg = resolved?.activityInfo?.packageName
            if (!pkg.isNullOrBlank()) {
                buildBrowserLaunchIntent(userPm, pkg)?.let { return it }
            }
        }

        return null
    }

    @Suppress("DEPRECATION")
    private fun buildBrowserLaunchIntent(pm: PackageManager, pkg: String): Intent? {
        if (pkg.isBlank()) return null
        pm.getLaunchIntentForPackage(pkg)?.let { return it }

        val mainBrowser = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_APP_BROWSER)
            .setPackage(pkg)
        if (pm.resolveActivity(mainBrowser, 0) != null) return mainBrowser

        val viewBrowser = Intent(Intent.ACTION_VIEW, HTTPS_URI).setPackage(pkg)
        if (pm.resolveActivity(viewBrowser, 0) != null) return viewBrowser

        return null
    }

    private fun isValidBrowserResolveInfo(info: ResolveInfo?): Boolean {
        val ai = info?.activityInfo ?: return false
        return ai.packageName != "android" && !ai.name.endsWith("ResolverActivity")
    }

    private fun isRealBrowserTarget(resolved: ResolveInfo?, candidates: List<ResolveInfo>): Boolean {
        val ai = resolved?.activityInfo ?: return false
        return isValidBrowserResolveInfo(resolved) && candidates.any {
            it.activityInfo?.packageName == ai.packageName && it.activityInfo?.name == ai.name
        }
    }

    private fun getCurrentUserId(): Int {
        runCatching {
            ActivityManager::class.java.getMethod("getCurrentUser").invoke(null) as? Int
        }.onFailure {
            HookLog.w(id, "ActivityManager.getCurrentUser failed", it)
        }.getOrNull()?.let { return it }

        runCatching {
            UserHandle::class.java.getMethod("myUserId").invoke(null) as? Int
        }.onFailure {
            HookLog.w(id, "UserHandle.myUserId failed", it)
        }.getOrNull()?.let { return it }

        return 0
    }

    private fun userHandleOf(userId: Int): UserHandle? =
        runCatching {
            UserHandle::class.java.getMethod("of", Int::class.javaPrimitiveType)
                .invoke(null, userId) as? UserHandle
        }.onFailure {
            HookLog.w(id, "UserHandle.of($userId) failed", it)
        }.getOrNull()
            ?: runCatching {
                UserHandle::class.java.getConstructor(Int::class.javaPrimitiveType)
                    .newInstance(userId)
            }.getOrNull()

    private fun resolveUserContext(baseContext: Context, userId: Int): Context {
        val handle = userHandleOf(userId) ?: return baseContext
        return runCatching {
            Context::class.java.getMethod(
                "createContextAsUser",
                UserHandle::class.java,
                Int::class.javaPrimitiveType,
            ).invoke(baseContext, handle, 0) as? Context
        }.onFailure {
            HookLog.w(id, "Context.createContextAsUser($userId) failed", it)
        }.getOrNull() ?: baseContext
    }

    @Suppress("UNCHECKED_CAST")
    private fun getBrowserRoleHolders(userContext: Context, currentUserId: Int): List<String> {
        val rm = runCatching { userContext.getSystemService(RoleManager::class.java) }
            .onFailure { HookLog.w(id, "getSystemService(RoleManager) failed", it) }
            .getOrNull() ?: return emptyList()

        val direct = runCatching {
            RoleManager::class.java.getMethod("getRoleHolders", String::class.java)
                .invoke(rm, RoleManager.ROLE_BROWSER) as? List<String>
        }.onFailure {
            HookLog.w(id, "RoleManager.getRoleHolders failed", it)
        }.getOrNull().orEmpty()
        if (direct.isNotEmpty()) return direct

        val handle = userHandleOf(currentUserId) ?: return emptyList()
        return runCatching {
            RoleManager::class.java.getMethod(
                "getRoleHoldersAsUser",
                String::class.java,
                UserHandle::class.java,
            ).invoke(rm, RoleManager.ROLE_BROWSER, handle) as? List<String>
        }.onFailure {
            HookLog.w(id, "RoleManager.getRoleHoldersAsUser failed", it)
        }.getOrNull().orEmpty()
    }

    private fun showNoDefaultBrowserToast(view: RelativeLayout) {
        runCatching {
            val context = view.context ?: return
            val text = HookStrings.get(HookStrings.Id.NO_DEFAULT_BROWSER_TOAST)
            val main = Looper.getMainLooper()
            if (Looper.myLooper() == main) {
                Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
            } else {
                Handler(main).post {
                    runCatching {
                        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                    }.onFailure {
                        HookLog.w(id, "showNoDefaultBrowserToast post failed", it)
                    }
                }
            }
        }.onFailure {
            HookLog.w(id, "showNoDefaultBrowserToast failed", it)
        }
    }
}
