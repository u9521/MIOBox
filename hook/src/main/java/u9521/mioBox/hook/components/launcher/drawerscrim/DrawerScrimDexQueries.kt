package u9521.mioBox.hook.components.launcher.drawerscrim

import u9521.mioBox.config.deobfuscation.QueryStatus
import u9521.mioBox.config.model.Keys
import u9521.mioBox.config.model.PrefKey
import u9521.mioBox.hook.dex.DexQuery
import u9521.mioBox.hook.dex.DexScanOutcome
import u9521.mioBox.hook.dex.classAnchor
import u9521.mioBox.hook.dex.classQuery
import u9521.mioBox.hook.dex.fieldQuery
import u9521.mioBox.hook.dex.methodAnchor
import u9521.mioBox.hook.dex.methodOutcomeQuery
import u9521.mioBox.hook.dex.methodQuery
import java.lang.reflect.Modifier

/** Deobfuscation queries and DexKit matchers for [u9521.mioBox.hook.components.launcher.AddDrawerScrim]. */
object DrawerScrimDexQueries {
    private val FEAT: Set<PrefKey<*>> = setOf(Keys.Launcher.addDrawerScrim)

    val allAppsState by classQuery(features = FEAT) { bridge ->
        bridge.findClass {
            matcher {
                methods {
                    add { name = "getTransitionDuration" }
                    add { usingNumbers(89L) }
                    add {
                        returnType = "java.lang.String"
                        invokeMethods { add { name = "getAppsView" } }
                    }
                }
            }
        }
    }

    private val shelfScrimSetBg by methodAnchor { bridge ->
        bridge.findMethod {
            matcher {
                declaredClass = "com.android.quickstep.views.ShelfScrimView"
                name = "setBackgroundColor"
                paramTypes(Integer.TYPE)
            }
        }
    }

    val stateManagerGetState by methodQuery(
        features = FEAT,
        deps = listOf(shelfScrimSetBg),
    ) { _ ->
        dep(shelfScrimSetBg).invokes.filter { m ->
            m.declaredClassName.startsWith("com.android.launcher3.statemanager.") &&
                m.paramCount == 0 &&
                m.returnTypeName != "void" &&
                m.returnTypeName != "boolean" &&
                m.returnTypeName != "android.util.Pair"
        }.distinctBy { it.toDexMethod().serialize() }
    }

    val stateManagerGetTargetState by methodOutcomeQuery(
        features = FEAT,
        deps = listOf(stateManagerGetState),
    ) { _ ->
        val stateGetter = dep(stateManagerGetState)
        val stateManagerCls = stateGetter.declaredClass
            ?: return@methodOutcomeQuery DexScanOutcome.Failed(QueryStatus.NotFound)
        val baseStateType = stateGetter.returnTypeName
        val targetGetters = stateManagerCls.findMethod {
            matcher {
                modifiers = Modifier.PUBLIC
                paramCount = 0
                returnType = baseStateType
            }
        }.filter { m ->
            m.usingFields.any { uf -> uf.field.declaredClassName != stateManagerCls.name }
        }
        DexScanOutcome.ofSingle(targetGetters)
    }

    val stateManagerGetStableState by methodOutcomeQuery(
        features = FEAT,
        deps = listOf(stateManagerGetState),
    ) { bridge ->
        val stateGetter = dep(stateManagerGetState)
        val stateManagerCls = stateGetter.declaredClass
            ?: return@methodOutcomeQuery DexScanOutcome.Failed(QueryStatus.NotFound)
        val baseStateType = stateGetter.returnTypeName
        val logLaunchMethods = bridge.findMethod {
            matcher {
                declaredClass = "com.android.launcher3.uioverrides.QuickstepLauncher"
                name = "logAppLaunch"
            }
        }
        val stableGetters = logLaunchMethods.flatMap { it.invokes }.filter { m ->
            m.declaredClassName == stateManagerCls.name &&
                m.paramCount == 0 &&
                m.returnTypeName == baseStateType
        }.distinctBy { it.toDexMethod().serialize() }
        DexScanOutcome.ofSingle(stableGetters)
    }

    private val allAppsContainerClass by classAnchor { bridge ->
        bridge.findClass {
            searchPackages("com.android.launcher3.allapps")
            matcher { usingStrings(listOf("ActivityAllAppsContainerView", "initMatcher"), EQ) }
        }
    }

    val allAppsUpdateColors by methodQuery(
        features = FEAT,
        deps = listOf(allAppsContainerClass),
    ) { _ ->
        dep(allAppsContainerClass).findMethod {
            matcher {
                modifiers = Modifier.PUBLIC
                paramTypes(java.lang.Boolean.TYPE)
                returnType(Void.TYPE)
                invokeMethods {
                    add { name = "setHintTextColor" }
                    add { name = "setBackgroundTintList" }
                }
            }
        }
    }

    private val allAppsAdapterClass by classAnchor { bridge ->
        bridge.findClass {
            searchPackages("com.android.launcher3.allapps")
            matcher {
                modifiers = Modifier.ABSTRACT
                methods { add { usingStrings(listOf("Unexpected view type"), EQ) } }
            }
        }
    }

    val allAppsAdapterStyle by methodQuery(
        features = FEAT,
        deps = listOf(allAppsAdapterClass),
    ) { _ ->
        dep(allAppsAdapterClass).findMethod {
            matcher {
                paramTypes(android.widget.TextView::class.java, java.lang.Boolean.TYPE)
                returnType(Void.TYPE)
            }
        }
    }

    val allAppsAdapterBind by methodQuery(
        features = FEAT,
        deps = listOf(allAppsAdapterClass),
    ) { _ ->
        dep(allAppsAdapterClass).findMethod {
            matcher {
                modifiers = Modifier.PUBLIC
                paramTypes(null, Integer.TYPE)
                returnType(Void.TYPE)
                invokeMethods { add { name = "setPrivateSpaceItem" } }
            }
        }
    }

    private val mfvUtilsClass by classAnchor { bridge ->
        bridge.findClass {
            matcher {
                usingStrings(listOf("MFVUtils", "updateInspiredWallpaperShortcutState run exist="), EQ)
            }
        }
    }

    val mfvUtilsSysuiFlags by methodQuery(
        features = FEAT,
        deps = listOf(mfvUtilsClass),
    ) { _ ->
        dep(mfvUtilsClass).findMethod {
            matcher {
                modifiers = Modifier.PUBLIC or Modifier.STATIC
                paramTypes(java.lang.Boolean.TYPE, Integer.TYPE, null)
                returnType(Integer.TYPE)
            }
        }
    }

    private val textShadowHelperClass by classAnchor { bridge ->
        bridge.findClass {
            searchPackages("com.android.launcher3")
            matcher { usingStrings(listOf("WorkspaceTextColorTask"), EQ) }
        }
    }

    val textShadowHelper by methodQuery(
        features = FEAT,
        deps = listOf(textShadowHelperClass),
    ) { _ ->
        dep(textShadowHelperClass).findMethod {
            matcher {
                modifiers = Modifier.PUBLIC or Modifier.STATIC
                paramTypes(android.graphics.Paint::class.java, java.lang.Boolean.TYPE)
                returnType(Void.TYPE)
                usingNumbers(1157627904L)
            }
        }
    }

    private val bubbleTextViewClass by classAnchor { bridge ->
        listOfNotNull(bridge.getClassData("com.android.launcher3.BubbleTextView"))
    }

    private val bubbleTextSetColor by methodAnchor(deps = listOf(bubbleTextViewClass)) { _ ->
        dep(bubbleTextViewClass).findMethod {
            matcher {
                name = "setTextColor"
                paramTypes(Integer.TYPE)
                returnType(Void.TYPE)
            }
        }
    }

    private val bubbleTextSetAlpha by methodAnchor(deps = listOf(bubbleTextViewClass)) { _ ->
        dep(bubbleTextViewClass).findMethod {
            matcher {
                name = "setTextAlpha"
                paramTypes(java.lang.Float.TYPE)
                returnType(Void.TYPE)
            }
        }
    }

    val bubbleTextColorField by fieldQuery(
        features = FEAT,
        deps = listOf(bubbleTextViewClass, bubbleTextSetColor),
    ) { _ ->
        val btvName = dep(bubbleTextViewClass).name
        dep(bubbleTextSetColor).usingFields
            .map { it.field }
            .filter { it.declaredClassName == btvName && it.typeName == "int" }
            .distinctBy { it.toDexField().serialize() }
    }

    val bubbleTextColorListField by fieldQuery(
        features = FEAT,
        deps = listOf(bubbleTextViewClass, bubbleTextSetColor),
    ) { _ ->
        val btvName = dep(bubbleTextViewClass).name
        dep(bubbleTextSetColor).usingFields
            .map { it.field }
            .filter { it.declaredClassName == btvName && it.typeName == "android.content.res.ColorStateList" }
            .distinctBy { it.toDexField().serialize() }
    }

    val bubbleTextAlphaField by fieldQuery(
        features = FEAT,
        deps = listOf(bubbleTextViewClass, bubbleTextSetAlpha),
    ) { _ ->
        val btvName = dep(bubbleTextViewClass).name
        dep(bubbleTextSetAlpha).usingFields
            .map { it.field }
            .filter { it.declaredClassName == btvName && it.typeName == "float" }
            .distinctBy { it.toDexField().serialize() }
    }

    val all: Set<DexQuery<*>> = setOf(
        allAppsState,
        stateManagerGetState,
        stateManagerGetTargetState,
        stateManagerGetStableState,
        allAppsUpdateColors,
        allAppsAdapterStyle,
        allAppsAdapterBind,
        mfvUtilsSysuiFlags,
        textShadowHelper,
        bubbleTextColorField,
        bubbleTextColorListField,
        bubbleTextAlphaField,
    )
}
