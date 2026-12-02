package u9521.mioBox.hook.components.android

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ResolveInfo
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
import java.lang.reflect.Field

/**
 * Keeps permission controller intents on the requesting user's handler across dual-app and
 * multi-user profiles, preventing OEM DoubleAppResolverActivity or AOSP ResolverActivity popups.
 */
object OptimizePermissionControllerIntent : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "OptimizePermissionControllerIntent"
    override val configSpec: ConfigSpec<ConfigSnapshot> =
        KeyedConfigSpec(Keys.Android.optimizePermissionControllerIntent)

    private const val ACTIVITY_STARTER_MIFAVOR = "com.android.server.wm.ActivityStarterMifavor"
    private const val ACTIVITY_STARTER_REQUEST = "com.android.server.wm.ActivityStarter\$Request"
    private const val RESOLVE_INTENT_HELPER = "com.android.server.pm.ResolveIntentHelper"
    private const val PER_USER_RANGE = 100_000

    private val PERMISSION_CONTROLLER_PACKAGES = setOf(
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
    )

    private val PERMISSION_CONTROLLER_ACTIONS = setOf(
        "android.content.pm.action.REQUEST_PERMISSIONS",
        "android.content.pm.action.REQUEST_PERMISSIONS_FOR_OTHER",
        "android.intent.action.MANAGE_APP_PERMISSIONS",
        "android.intent.action.MANAGE_APP_PERMISSION",
        "android.intent.action.MANAGE_PERMISSION_APPS",
        "android.intent.action.MANAGE_PERMISSIONS",
        "android.intent.action.REVIEW_PERMISSIONS",
        "android.settings.APP_PERMISSIONS_SETTINGS",
        "com.zte.heartservice.bulk.REQUEST_PERMISSIONS",
    )

    private val targetUserIdField: Field? by lazy {
        HookHelpers.findField(ResolveInfo::class.java, "targetUserId")
    }

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Android.optimizePermissionControllerIntent]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val cl = ctx.classLoader
        hookWmDoubleApp(ctx, config, cl)
        hookPmChooseBestActivity(ctx, config, cl)
    }

    private fun hookWmDoubleApp(
        ctx: FeatureContext,
        config: ReadOnlySignal<ConfigSnapshot>,
        cl: ClassLoader,
    ) {
        val resolveDoubleApp = HookHelpers.methodsNamed(cl, ACTIVITY_STARTER_MIFAVOR, "resolveActivity_DoubleApp")
            .firstOrNull { m ->
                val params = m.parameterTypes
                params.size >= 5 &&
                    params[2] == Intent::class.java &&
                    params[4] == Int::class.javaPrimitiveType
            }
        if (resolveDoubleApp == null) {
            HookLog.d(id, "wm_target_miss target=$ACTIVITY_STARTER_MIFAVOR#resolveActivity_DoubleApp")
            return
        }

        Deopt.methods(ctx.module, cl, ACTIVITY_STARTER_REQUEST, "resolveActivity")

        ctx.hook(resolveDoubleApp).intercept { chain ->
            if (config.value[Keys.Android.optimizePermissionControllerIntent]) {
                val intent = chain.args.getOrNull(2) as? Intent
                if (isPermissionControllerIntent(intent)) {
                    val userId = chain.args.getOrNull(4) as? Int
                    if (userId != null) {
                        HookLog.d(id, "wm_bypass_doubleapp userId=$userId action=${intent?.action}")
                        return@intercept userId
                    }
                }
            }
            chain.proceed()
        }
    }

    private fun hookPmChooseBestActivity(
        ctx: FeatureContext,
        config: ReadOnlySignal<ConfigSnapshot>,
        cl: ClassLoader,
    ) {
        val chooseBestActivity = HookHelpers.methodsNamed(cl, RESOLVE_INTENT_HELPER, "chooseBestActivity")
            .firstOrNull { m ->
                val params = m.parameterTypes
                params.size >= 7 &&
                    params[1] == Intent::class.java &&
                    params[2] == String::class.java &&
                    params[5] == List::class.java &&
                    params[6] == Int::class.javaPrimitiveType
            }
        if (chooseBestActivity == null) {
            HookLog.d(id, "pm_target_miss target=$RESOLVE_INTENT_HELPER#chooseBestActivity")
            return
        }

        Deopt.methods(ctx.module, cl, RESOLVE_INTENT_HELPER, "chooseBestActivity", "resolveIntentInternal")
        Deopt.methods(ctx.module, cl, "com.android.server.pm.IPackageManagerBase", "resolveIntent")

        ctx.hook(chooseBestActivity).intercept { chain ->
            if (!config.value[Keys.Android.optimizePermissionControllerIntent]) {
                return@intercept chain.proceed()
            }
            val intent = chain.args.getOrNull(1) as? Intent
            if (!isPermissionControllerIntent(intent)) {
                return@intercept chain.proceed()
            }
            val candidates = (chain.args.getOrNull(5) as? List<*>)?.filterIsInstance<ResolveInfo>().orEmpty()
            if (candidates.size <= 1) {
                return@intercept chain.proceed()
            }
            val userId = chain.args.getOrNull(6) as? Int ?: return@intercept chain.proceed()

            val chosen = selectCurrentUserPermissionController(candidates, userId)
            if (chosen != null) {
                HookLog.d(
                    id,
                    "pm_choose_current_user userId=$userId pkg=${chosen.activityInfo?.packageName}",
                )
                return@intercept chosen
            }
            chain.proceed()
        }
    }

    private fun isPermissionControllerIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        if (intent.`package` in PERMISSION_CONTROLLER_PACKAGES) return true
        if (intent.component?.packageName in PERMISSION_CONTROLLER_PACKAGES) return true
        return intent.action in PERMISSION_CONTROLLER_ACTIONS
    }

    private fun selectCurrentUserPermissionController(
        candidates: List<ResolveInfo>,
        userId: Int,
    ): ResolveInfo? {
        val currentUserCandidates = candidates.filter { isCurrentUserCandidate(it, userId) }
        val controllerCandidates = currentUserCandidates.filter {
            it.activityInfo?.packageName in PERMISSION_CONTROLLER_PACKAGES
        }
        return when {
            controllerCandidates.size == 1 -> controllerCandidates[0]
            currentUserCandidates.size == 1 -> currentUserCandidates[0]
            else -> null
        }
    }

    private fun isCurrentUserCandidate(ri: ResolveInfo, userId: Int): Boolean {
        val targetUserId = readTargetUserId(ri)
        if (targetUserId != null && targetUserId >= 0 && targetUserId != userId) {
            return false
        }
        val ai = ri.activityInfo ?: return false
        if (ai.packageName == "android" &&
            (ai.name?.contains("IntentForwarderActivity") == true || ai.name?.contains("ForwardIntentTo") == true)
        ) {
            return false
        }
        val uid = ai.applicationInfo?.uid
        if (uid != null && uid / PER_USER_RANGE != userId) {
            return false
        }
        return true
    }

    @SuppressLint("PrivateApi")
    private fun readTargetUserId(ri: ResolveInfo): Int? {
        val field = targetUserIdField ?: return null
        return runCatching { field.getInt(ri) }.getOrNull()
    }
}
