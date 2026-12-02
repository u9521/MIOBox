package u9521.mioBox.hook.components.settings

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.widget.TextView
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

/**
 * com.android.settings: reveals the plaintext WLAN password on the QR share screen.
 *
 * WifiDppQrCodeGeneratorFragment#onViewCreated fills the native "WLAN password: %s" text and then
 * forces the password view GONE. After that OEM pass we re-show the view and make it long-press
 * selectable. Open/OWE networks never set the text, so an empty view stays hidden; the stock layout
 * already sets textIsSelectable, but re-applying it keeps the behavior stable across ROM builds.
 */
object WifiShareShowPassword : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "WifiShareShowPassword"
    override val configSpec: ConfigSpec<ConfigSnapshot> =
        KeyedConfigSpec(Keys.Settings.wifiShareShowPassword)

    private const val CLS_FRAGMENT = "com.android.settings.wifi.dpp.WifiDppQrCodeGeneratorFragment"
    private const val METHOD_ON_VIEW_CREATED = "onViewCreated"
    private const val PKG_SETTINGS = "com.android.settings"
    private const val ID_PASSWORD = "password"

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Settings.wifiShareShowPassword]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Settings.wifiShareShowPassword]) return
        val method = HookHelpers.method(
            ctx.classLoader,
            CLS_FRAGMENT,
            METHOD_ON_VIEW_CREATED,
            View::class.java,
            Bundle::class.java,
        )
        if (method == null) {
            HookLog.w(id, "target_method_miss target=$CLS_FRAGMENT#$METHOD_ON_VIEW_CREATED")
            return
        }
        ctx.hook(method).intercept { chain ->
            val result = chain.proceed()
            revealPassword(chain.args.firstOrNull() as? View)
            result
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun revealPassword(rootView: View?) {
        if (rootView == null) return
        runCatching {
            val context = rootView.context
            var resId = context.resources.getIdentifier(ID_PASSWORD, "id", context.packageName)
            if (resId == 0) resId = context.resources.getIdentifier(ID_PASSWORD, "id", PKG_SETTINGS)
            if (resId == 0) {
                HookLog.w(id, "password_view_id_miss")
                return
            }
            val passwordView = rootView.findViewById<TextView>(resId) ?: return
            if (passwordView.text.isNullOrEmpty()) return
            passwordView.visibility = View.VISIBLE
            passwordView.setTextIsSelectable(true)
        }.onFailure { HookLog.w(id, "reveal_password_failed", it) }
    }
}
