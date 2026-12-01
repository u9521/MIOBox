package u9521.mioBox.hook.components.permissioncontroller

import u9521.mioBox.config.model.Keys
import u9521.mioBox.config.model.PrefKey
import u9521.mioBox.hook.dex.classAnchor
import u9521.mioBox.hook.dex.methodQuery

/** Deobfuscation queries and DexKit matchers for [AllowThirdPartyLauncher]. */
object ThirdPartyLauncherDexQueries {
    private val FEAT: Set<PrefKey<*>> = setOf(Keys.Other.allowThirdpartyLauncher)

    private val thirdPartyLauncherClass by classAnchor { bridge ->
        bridge.findClass {
            matcher {
                methods {
                    add {
                        name = "<clinit>"
                        usingStrings(listOf("com.android.calendar", "com.zte.manual"), EQ)
                    }
                }
            }
        }
    }

    val thirdPartyLauncher by methodQuery(
        features = FEAT,
        deps = listOf(thirdPartyLauncherClass),
    ) { _ ->
        dep(thirdPartyLauncherClass).findMethod {
            matcher {
                paramTypes(String::class.java)
                returnType(java.lang.Boolean.TYPE)
                usingStrings(listOf("android.", ".cts."), EQ)
            }
        }
    }
}
