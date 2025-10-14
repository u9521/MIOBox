package u9521.mioBox.hook.components.doubleapp

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.kernel.FeaturePlugin

/** com.zte.cn.doubleapp: allow any app to be dual-opened, drop low-memory 2-app limit. */
object DoubleAppHook : AppHook {
    override val packages: List<String> = listOf("com.zte.cn.doubleapp")

    override val plugins: List<FeaturePlugin<*>> = listOf(DoubleAnyApp, RmDoubleLowMemoryLimit)
}
