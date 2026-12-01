package u9521.mioBox.hook.components.launcher

import org.luckypray.dexkit.result.MethodData
import u9521.mioBox.config.deobfuscation.QueryStatus
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.dex.DexScanOutcome
import u9521.mioBox.hook.dex.classAnchor
import u9521.mioBox.hook.dex.methodAnchor
import u9521.mioBox.hook.dex.methodOutcomeQuery
import u9521.mioBox.hook.dex.methodQuery
import java.lang.reflect.Modifier

/** Core deobfuscation queries and DexKit matchers for `com.zte.mifavor.launcher`. */
object LauncherCoreDexQueries {
    private val unhideBlacklistClass by classAnchor { bridge ->
        bridge.findClass {
            searchPackages("com.android.launcher3.resource")
            matcher {
                methods {
                    add {
                        name = "<init>"
                        usingStrings(listOf("com.tencent.tim", "com.tencent.qqpimsecure"), EQ)
                    }
                }
            }
        }
    }

    val unhideBlacklist by methodQuery(
        features = setOf(Keys.Launcher.forceShowBlacklistApps),
        deps = listOf(unhideBlacklistClass),
    ) { _ ->
        dep(unhideBlacklistClass).findMethod {
            matcher {
                usingStrings(listOf("config_mylauncher", "config"), EQ)
                paramTypes(java.lang.Boolean.TYPE)
            }
        }
    }

    private val allowRemoveMinorsClass by classAnchor { bridge ->
        bridge.findClass {
            matcher { addUsingString("com.zte.usebalance.activity.home.MinorsModeActivity", EQ) }
        }
    }

    /**
     * Finds MFVUtils' minors-mode icon protection predicate
     * (`public static boolean Z3(com.android.launcher3.model.data.y)`): the class references the
     * minors-mode activity, the static boolean predicate only usages `com.zte.usebalance*`.
     */
    val allowRemoveMinors by methodQuery(
        features = setOf(Keys.Launcher.allowRemoveMinorsIcon),
        deps = listOf(allowRemoveMinorsClass),
    ) { _ ->
        dep(allowRemoveMinorsClass).findMethod {
            matcher {
                modifiers = Modifier.PUBLIC or Modifier.STATIC
                paramTypes("com.android.launcher3.model.data.y")
                returnType(java.lang.Boolean.TYPE)
                usingStrings(
                    listOf(
                        "com.zte.usebalance",
                        "com.zte.usebalance.activity.home.MinorsModeActivity",
                    ),
                    EQ,
                )
            }
        }
    }

    private val canTriggerAssistantAction by methodAnchor { bridge ->
        bridge.findMethod {
            searchPackages("com.android.quickstep")
            matcher {
                name = "canTriggerAssistantAction"
                paramTypes("android.view.MotionEvent")
                returnType(java.lang.Boolean.TYPE)
            }
        }
    }

    /**
     * Finds the OEM assistant gate flag: the tiny static `()Z` invoked by
     * `RecentsAnimationDeviceState#canTriggerAssistantAction`. `f1.b` (FeatureFlagsInternalAbroad)
     * returns constant false, which blocks the assistant input consumer.
     */
    val assistGate by methodOutcomeQuery(
        features = setOf(Keys.Launcher.restoreAssistantGesture),
        deps = listOf(canTriggerAssistantAction),
    ) { _ ->
        val tiny = dep(canTriggerAssistantAction).invokes.filter { it.isTinyBoolGate() }
        val pick = tiny.singleOrNull { it.declaredClass?.sourceFile?.contains("FeatureFlagsInternalAbroad") == true }
            ?: tiny.singleOrNull()
        when {
            pick != null -> DexScanOutcome.Ok(pick)
            tiny.isEmpty() -> DexScanOutcome.Failed(QueryStatus.NotFound)
            else -> DexScanOutcome.Failed(QueryStatus.Ambiguous)
        }
    }

    private fun MethodData.isTinyBoolGate(): Boolean {
        val dc = declaredClass ?: return false
        val ret = returnTypeName
        return (modifiers and Modifier.STATIC) != 0 &&
            paramCount == 0 &&
            (ret == "boolean" || ret == "Z") &&
            dc.methodCount <= 2 &&
            dc.fieldCount == 0
    }
}
