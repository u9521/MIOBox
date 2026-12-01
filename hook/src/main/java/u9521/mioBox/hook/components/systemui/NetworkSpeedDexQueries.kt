package u9521.mioBox.hook.components.systemui

import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.dex.classQuery

/** Deobfuscation queries and DexKit matchers for [NetworkSpeed]. */
object NetworkSpeedDexQueries {
    val netspeedRunner by classQuery(
        features = setOf(Keys.SystemUI.networkSpeedRefreshSpeed),
    ) { bridge ->
        bridge.findClass {
            searchPackages("com.zte.feature.speed")
            matcher {
                interfaces { add("java.lang.Runnable") }
                methods { add { name = "run"; usingNumbers(0xbb8L) } }
            }
        }
    }
}
