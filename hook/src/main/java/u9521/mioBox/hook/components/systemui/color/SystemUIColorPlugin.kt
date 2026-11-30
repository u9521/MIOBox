package u9521.mioBox.hook.components.systemui.color

import android.annotation.SuppressLint
import android.app.Application
import android.app.Instrumentation
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import u9521.mioBox.hook.kernel.ReloadPolicy

internal object SystemUIColorPlugin : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "SystemUIColor"
    override val reloadPolicy: ReloadPolicy = ReloadPolicy.HOT
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec()

    private var registeredReceiver: BroadcastReceiver? = null
    private var boundApp: Application? = null

    override fun isEnabled(config: ConfigSnapshot): Boolean = true

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        // FeatureContext carries no Context; this fires with the Application before its onCreate.
        runCatching {
            val callAppOnCreate = Instrumentation::class.java.getDeclaredMethod(
                "callApplicationOnCreate",
                Application::class.java,
            )

            ctx.hook(callAppOnCreate).intercept { chain ->
                val result = chain.proceed()
                (chain.args[0] as? Application)?.let { app ->
                    installColorEngine(ctx, app)
                }
                result
            }
        }.onFailure {
            HookLog.e(id, "Failed to hook callApplicationOnCreate", it)
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun installColorEngine(ctx: FeatureContext, app: Application) {
        boundApp = app

        runCatching {
            SystemUIColor.refresh(app, isNight(app.resources.configuration))

            registeredReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val action = intent.action
                    if (action == Intent.ACTION_CONFIGURATION_CHANGED ||
                        action == "android.intent.action.OVERLAY_CHANGED"
                    ) {
                        runCatching {
                            SystemUIColor.refresh(context, isNight(context.resources.configuration))
                            HookLog.d(id, "SystemUI theme refreshed via Broadcast: $action")
                        }.onFailure { HookLog.w(id, "Refresh failed", it) }
                    }
                }
            }

            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_CONFIGURATION_CHANGED)
                addAction("android.intent.action.OVERLAY_CHANGED")
            }

            app.registerReceiver(registeredReceiver, filter)
            HookLog.i(id, "COLOR_ENGINE registered")

            ctx.onDispose {
                uninstallColorEngine()
            }

        }.onFailure { HookLog.e(id, "COLOR_ENGINE install_failed", it) }
    }

    private fun uninstallColorEngine() {
        runCatching {
            registeredReceiver?.let { boundApp?.unregisterReceiver(it) }
        }.onFailure {
            HookLog.w(id, "Failed to unregister COLOR_ENGINE receiver", it)
        }

        SystemUIColor.clear()

        registeredReceiver = null
        boundApp = null
        HookLog.i(id, "COLOR_ENGINE unregistered")
    }

    private fun isNight(config: Configuration): Boolean =
        (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
}
