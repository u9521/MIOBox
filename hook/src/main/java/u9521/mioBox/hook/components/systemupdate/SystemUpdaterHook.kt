package u9521.mioBox.hook.components.systemupdate

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.kernel.FeaturePlugin

/** com.zte.zdm hooks (DexKit-table driven + UpdateEngine/update log). */
object SystemUpdaterHook : AppHook {
    override val packages: List<String> = listOf("com.zte.zdm")

    override val plugins: List<FeaturePlugin<*>> = listOf(BlockUpdate, LogUpdate, MockDeviceInfo)
}
