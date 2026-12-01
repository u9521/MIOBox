package u9521.mioBox.foundation.dexkit

import android.content.Context
import android.util.Log
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.MethodData
import u9521.mioBox.R
import u9521.mioBox.config.deobfuscation.DexCrc
import u9521.mioBox.config.deobfuscation.DexQueries
import u9521.mioBox.config.deobfuscation.DexScopes
import u9521.mioBox.config.deobfuscation.DexTable
import u9521.mioBox.config.deobfuscation.PkgVersion
import u9521.mioBox.config.deobfuscation.QueryKind
import u9521.mioBox.config.deobfuscation.QueryResult
import u9521.mioBox.config.deobfuscation.QueryStatus
import java.lang.reflect.Modifier

/** Runs DexKit against a target APK (in the module app process) to build a DexTable. */
object DexGenerator {
    private const val TAG = "DexGenerator"
    private val EQ = StringMatchType.Equals

    sealed interface GenerateResult {
        data class Success(val table: DexTable) : GenerateResult
        data class Failure(val reason: String, val cause: Throwable? = null) : GenerateResult
    }

    fun generate(context: Context, pkg: String): GenerateResult {
        val spec = DexScopes.specOf(pkg) ?: return GenerateResult.Failure(
            context.getString(
                R.string.dex_err_unknown_scope_pkg,
                pkg,
            ),
        )
        var bridge: DexKitBridge? = null
        return try {
            val ai = context.packageManager.getApplicationInfo(pkg, 0)
            val crc =
                DexCrc.read(ai.sourceDir) ?: return GenerateResult.Failure(context.getString(R.string.dex_err_read_apk))
            val ver = runCatching {
                val pi = context.packageManager.getPackageInfo(pkg, 0)
                PkgVersion(pi.versionName ?: "", pi.longVersionCode, pi.lastUpdateTime)
            }.getOrDefault(PkgVersion("", 0, 0))
            System.loadLibrary("dexkit")
            bridge = DexKitBridge.create(ai.sourceDir)
            val q = LinkedHashMap<String, QueryResult>()
            when (pkg) {
                "com.zte.mifavor.launcher" -> {
                    q[DexQueries.LAUNCHER_UNHIDE_BLACKLIST] = launcherUnhide(bridge)
                    q[DexQueries.LAUNCHER_ALLOW_REMOVE_MINORS] = launcherAllowRemoveMinors(bridge)
                    q[DexQueries.LAUNCHER_ASSIST_GATE] = launcherAssistGate(bridge)
                    q[DexQueries.LAUNCHER_ALL_APPS_STATE] = launcherAllAppsState(bridge)
                    val (stateGetter, targetGetter, stableGetter) = launcherStateManagerGetters(bridge)
                    q[DexQueries.LAUNCHER_STATE_MANAGER_GET_STATE] = stateGetter
                    q[DexQueries.LAUNCHER_STATE_MANAGER_GET_TARGET_STATE] = targetGetter
                    q[DexQueries.LAUNCHER_STATE_MANAGER_GET_STABLE_STATE] = stableGetter
                    q[DexQueries.LAUNCHER_ALL_APPS_UPDATE_COLORS] = launcherAllAppsUpdateColors(bridge)
                    val (adapterStyle, adapterBind) = launcherAllAppsAdapterMethods(bridge)
                    q[DexQueries.LAUNCHER_ALL_APPS_ADAPTER_STYLE] = adapterStyle
                    q[DexQueries.LAUNCHER_ALL_APPS_ADAPTER_BIND] = adapterBind
                    q[DexQueries.LAUNCHER_MFV_UTILS_SYSUI_FLAGS] = launcherMfvUtilsSysuiFlags(bridge)
                    q[DexQueries.LAUNCHER_TEXT_SHADOW_HELPER] = launcherTextShadowHelper(bridge)
                    val (colorField, colorListField, alphaField) = launcherBubbleTextFields(bridge)
                    q[DexQueries.LAUNCHER_BUBBLE_TEXT_COLOR_FIELD] = colorField
                    q[DexQueries.LAUNCHER_BUBBLE_TEXT_COLOR_LIST_FIELD] = colorListField
                    q[DexQueries.LAUNCHER_BUBBLE_TEXT_ALPHA_FIELD] = alphaField
                }
                "com.android.permissioncontroller" ->
                    q[DexQueries.PERMCTRL_THIRDPARTY_LAUNCHER] = permctrl(bridge)

                "com.android.systemui" -> q[DexQueries.SYSTEMUI_NETSPEED_RUNNER] = netRunner(bridge)
                "com.zte.zdm" -> {
                    q[DexQueries.ZDM_LOG_HTTP_EXEC] = logHttp(bridge)
                    q[DexQueries.ZDM_MO_DISPATCH] = moDispatchers(bridge)
                    q[DexQueries.ZDM_LEGACY_SYNCML_SEND] = legacySyncmlSend(bridge)
                }

                "com.zte.recommend" -> q[DexQueries.RECOMMEND_WR_ICON_LIMIT] = recommendWrIconLimit(bridge)
            }
            if (q.keys != spec.queryIds) {
                return GenerateResult.Failure(
                    context.getString(
                        R.string.dex_err_incomplete_queries,
                        spec.queryIds.toString(),
                        q.keys.toString(),
                    ),
                )
            }
            GenerateResult.Success(DexTable(DexTable.FORMAT_VERSION, spec.schemaVersion, pkg, ver, crc, q))
        } catch (t: Throwable) {
            Log.e(TAG, "generate failed pkg=$pkg", t)
            GenerateResult.Failure(t.message ?: t.javaClass.simpleName, t)
        } finally {
            runCatching { bridge?.close() }
        }
    }

    private fun singleClass(list: List<ClassData>): QueryResult = when (list.size) {
        0 -> QueryResult(QueryKind.Class, QueryStatus.NotFound)
        1 -> QueryResult(QueryKind.Class, QueryStatus.Ok, listOf(list[0].toDexClass().serialize()))
        else -> QueryResult(QueryKind.Class, QueryStatus.Ambiguous)
    }

    private fun singleMethod(list: List<MethodData>): QueryResult = when (list.size) {
        0 -> QueryResult(QueryKind.Method, QueryStatus.NotFound)
        1 -> QueryResult(QueryKind.Method, QueryStatus.Ok, listOf(list[0].toDexMethod().serialize()))
        else -> QueryResult(QueryKind.Method, QueryStatus.Ambiguous)
    }

    private fun singleField(list: List<FieldData>): QueryResult = when (list.size) {
        0 -> QueryResult(QueryKind.Field, QueryStatus.NotFound)
        1 -> QueryResult(QueryKind.Field, QueryStatus.Ok, listOf(list[0].toDexField().serialize()))
        else -> QueryResult(QueryKind.Field, QueryStatus.Ambiguous)
    }

    private fun launcherUnhide(bridge: DexKitBridge): QueryResult {
        val classes = bridge.findClass {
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
        val cd = when (classes.size) {
            0 -> return QueryResult(QueryKind.Method, QueryStatus.NotFound)
            1 -> classes[0]
            else -> return QueryResult(QueryKind.Method, QueryStatus.Ambiguous)
        }
        val mds = cd.findMethod {
            matcher {
                usingStrings(listOf("config_mylauncher", "config"), EQ)
                paramTypes(java.lang.Boolean.TYPE)
            }
        }
        return singleMethod(mds)
    }

    /**
     * Finds MFVUtils' minors-mode icon protection predicate
     * (`public static boolean Z3(com.android.launcher3.model.data.y)`): the class references the
     * minors-mode activity, the static boolean predicate only usages `com.zte.usebalance*`.
     */
    private fun launcherAllowRemoveMinors(bridge: DexKitBridge): QueryResult {
        val classes = bridge.findClass {
            matcher { addUsingString("com.zte.usebalance.activity.home.MinorsModeActivity", EQ) }
        }
        val cd = when (classes.size) {
            0 -> return QueryResult(QueryKind.Method, QueryStatus.NotFound)
            1 -> classes[0]
            else -> return QueryResult(QueryKind.Method, QueryStatus.Ambiguous)
        }
        val mds = cd.findMethod {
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
        return singleMethod(mds)
    }

    /**
     * Finds the OEM assistant gate flag: the tiny static `()Z` invoked by
     * `RecentsAnimationDeviceState#canTriggerAssistantAction`. `f1.b` (FeatureFlagsInternalAbroad)
     * returns constant false, which blocks the assistant input consumer.
     */
    private fun launcherAssistGate(bridge: DexKitBridge): QueryResult = runCatching {
        val entry = bridge.findMethod {
            searchPackages("com.android.quickstep")
            matcher {
                name = "canTriggerAssistantAction"
                paramTypes("android.view.MotionEvent")
                returnType(java.lang.Boolean.TYPE)
            }
        }.singleOrNull() ?: return@runCatching QueryResult(QueryKind.Method, QueryStatus.NotFound)

        fun MethodData.isTinyBoolGate(): Boolean {
            val dc = declaredClass ?: return false
            val ret = returnTypeName
            return (modifiers and Modifier.STATIC) != 0 &&
                paramCount == 0 &&
                (ret == "boolean" || ret == "Z") &&
                dc.methodCount <= 2 &&
                dc.fieldCount == 0
        }

        val tiny = entry.invokes.filter { it.isTinyBoolGate() }
        val pick = tiny.singleOrNull { it.declaredClass?.sourceFile?.contains("FeatureFlagsInternalAbroad") == true }
            ?: tiny.singleOrNull()
            ?: return@runCatching QueryResult(
                QueryKind.Method,
                if (tiny.isEmpty()) QueryStatus.NotFound else QueryStatus.Ambiguous,
            )
        QueryResult(QueryKind.Method, QueryStatus.Ok, listOf(pick.toDexMethod().serialize()))
    }.getOrElse { QueryResult(QueryKind.Method, QueryStatus.NotFound) }

    private fun launcherAllAppsState(bridge: DexKitBridge): QueryResult {
        val classes = bridge.findClass {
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
        return singleClass(classes)
    }

    private fun launcherStateManagerGetters(bridge: DexKitBridge): Triple<QueryResult, QueryResult, QueryResult> {
        val notFound = QueryResult(QueryKind.Method, QueryStatus.NotFound)
        val setBg = bridge.findMethod {
            matcher {
                declaredClass = "com.android.quickstep.views.ShelfScrimView"
                name = "setBackgroundColor"
                paramTypes(Integer.TYPE)
            }
        }.singleOrNull() ?: return Triple(notFound, notFound, notFound)

        val stateGetters = setBg.invokes.filter { m ->
            m.declaredClassName.startsWith("com.android.launcher3.statemanager.") &&
                m.paramCount == 0 &&
                m.returnTypeName != "void" &&
                m.returnTypeName != "boolean" &&
                m.returnTypeName != "android.util.Pair"
        }.distinctBy { it.toDexMethod().serialize() }
        val stateGetterResult = singleMethod(stateGetters)
        val stateGetter = stateGetters.singleOrNull() ?: return Triple(stateGetterResult, notFound, notFound)

        val stateManagerCls = stateGetter.declaredClass ?: return Triple(stateGetterResult, notFound, notFound)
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

        return Triple(stateGetterResult, singleMethod(targetGetters), singleMethod(stableGetters))
    }

    private fun launcherAllAppsUpdateColors(bridge: DexKitBridge): QueryResult {
        val classes = bridge.findClass {
            searchPackages("com.android.launcher3.allapps")
            matcher { usingStrings(listOf("ActivityAllAppsContainerView", "initMatcher"), EQ) }
        }
        val cd = when (classes.size) {
            0 -> return QueryResult(QueryKind.Method, QueryStatus.NotFound)
            1 -> classes[0]
            else -> return QueryResult(QueryKind.Method, QueryStatus.Ambiguous)
        }
        val mds = cd.findMethod {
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
        return singleMethod(mds)
    }

    private fun launcherAllAppsAdapterMethods(bridge: DexKitBridge): Pair<QueryResult, QueryResult> {
        val notFound = QueryResult(QueryKind.Method, QueryStatus.NotFound)
        val classes = bridge.findClass {
            searchPackages("com.android.launcher3.allapps")
            matcher {
                modifiers = Modifier.ABSTRACT
                methods { add { usingStrings(listOf("Unexpected view type"), EQ) } }
            }
        }
        val cd = when (classes.size) {
            0 -> return notFound to notFound
            1 -> classes[0]
            else -> {
                val amb = QueryResult(QueryKind.Method, QueryStatus.Ambiguous)
                return amb to amb
            }
        }
        val styleMds = cd.findMethod {
            matcher {
                paramTypes(android.widget.TextView::class.java, java.lang.Boolean.TYPE)
                returnType(Void.TYPE)
            }
        }
        val bindMds = cd.findMethod {
            matcher {
                modifiers = Modifier.PUBLIC
                paramTypes(null, Integer.TYPE)
                returnType(Void.TYPE)
                invokeMethods { add { name = "setPrivateSpaceItem" } }
            }
        }
        return singleMethod(styleMds) to singleMethod(bindMds)
    }

    private fun launcherMfvUtilsSysuiFlags(bridge: DexKitBridge): QueryResult {
        val classes = bridge.findClass {
            matcher {
                usingStrings(listOf("MFVUtils", "updateInspiredWallpaperShortcutState run exist="), EQ)
            }
        }
        val cd = when (classes.size) {
            0 -> return QueryResult(QueryKind.Method, QueryStatus.NotFound)
            1 -> classes[0]
            else -> return QueryResult(QueryKind.Method, QueryStatus.Ambiguous)
        }
        val mds = cd.findMethod {
            matcher {
                modifiers = Modifier.PUBLIC or Modifier.STATIC
                paramTypes(java.lang.Boolean.TYPE, Integer.TYPE, null)
                returnType(Integer.TYPE)
            }
        }
        return singleMethod(mds)
    }

    private fun launcherTextShadowHelper(bridge: DexKitBridge): QueryResult {
        val classes = bridge.findClass {
            searchPackages("com.android.launcher3")
            matcher { usingStrings(listOf("WorkspaceTextColorTask"), EQ) }
        }
        val cd = when (classes.size) {
            0 -> return QueryResult(QueryKind.Method, QueryStatus.NotFound)
            1 -> classes[0]
            else -> return QueryResult(QueryKind.Method, QueryStatus.Ambiguous)
        }
        val mds = cd.findMethod {
            matcher {
                modifiers = Modifier.PUBLIC or Modifier.STATIC
                paramTypes(android.graphics.Paint::class.java, java.lang.Boolean.TYPE)
                returnType(Void.TYPE)
                usingNumbers(1157627904L)
            }
        }
        return singleMethod(mds)
    }

    private fun launcherBubbleTextFields(bridge: DexKitBridge): Triple<QueryResult, QueryResult, QueryResult> {
        val notFound = QueryResult(QueryKind.Field, QueryStatus.NotFound)
        val btv = bridge.findClass {
            matcher { className = "com.android.launcher3.BubbleTextView" }
        }.singleOrNull() ?: return Triple(notFound, notFound, notFound)

        val setColorMethod = btv.findMethod {
            matcher {
                name = "setTextColor"
                paramTypes(Integer.TYPE)
                returnType(Void.TYPE)
            }
        }.singleOrNull() ?: return Triple(notFound, notFound, notFound)

        val colorFields = setColorMethod.usingFields
            .map { it.field }
            .filter { it.declaredClassName == btv.name && it.typeName == "int" }
            .distinctBy { it.toDexField().serialize() }
        val colorListFields = setColorMethod.usingFields
            .map { it.field }
            .filter { it.declaredClassName == btv.name && it.typeName == "android.content.res.ColorStateList" }
            .distinctBy { it.toDexField().serialize() }

        val setAlphaMethod = btv.findMethod {
            matcher {
                name = "setTextAlpha"
                paramTypes(java.lang.Float.TYPE)
                returnType(Void.TYPE)
            }
        }.singleOrNull() ?: return Triple(singleField(colorFields), singleField(colorListFields), notFound)

        val alphaFields = setAlphaMethod.usingFields
            .map { it.field }
            .filter { it.declaredClassName == btv.name && it.typeName == "float" }
            .distinctBy { it.toDexField().serialize() }

        return Triple(singleField(colorFields), singleField(colorListFields), singleField(alphaFields))
    }

    private fun permctrl(bridge: DexKitBridge): QueryResult {
        val classes = bridge.findClass {
            matcher {
                methods {
                    add {
                        name = "<clinit>"
                        usingStrings(listOf("com.android.calendar", "com.zte.manual"), EQ)
                    }
                }
            }
        }
        val cd = when (classes.size) {
            0 -> return QueryResult(QueryKind.Method, QueryStatus.NotFound)
            1 -> classes[0]
            else -> return QueryResult(QueryKind.Method, QueryStatus.Ambiguous)
        }
        val mds = cd.findMethod {
            matcher {
                paramTypes(String::class.java)
                returnType(java.lang.Boolean.TYPE)
                usingStrings(listOf("android.", ".cts."), EQ)
            }
        }
        return singleMethod(mds)
    }

    private fun netRunner(bridge: DexKitBridge): QueryResult {
        val classes = bridge.findClass {
            searchPackages("com.zte.feature.speed")
            matcher {
                interfaces { add("java.lang.Runnable") }
                methods { add { name = "run"; usingNumbers(0xbb8L) } }
            }
        }
        return singleClass(classes)
    }

    private fun logHttp(bridge: DexKitBridge): QueryResult {
        val mds = bridge.findClass {
            searchPackages("com.zte.zdm.framework.http")
            matcher { addUsingString("Content-Length", EQ); addUsingString("Content-Type", EQ) }
        }.findMethod {
            matcher {
                paramTypes(String::class.java, String::class.java)
                invokeMethods { add { descriptor = "Ljava/lang/String;->getBytes(Ljava/lang/String;)[B" } }
            }
        }
        return singleMethod(mds)
    }

    /**
     * Finds all MO read dispatchers (`int(String, int, byte[])`) under `com.zte.zdm.mo` by
     * package and signature; DevInfo/DevInfoEX/DevDetail handlers dispatch by LocURI tail.
     */
    private fun moDispatchers(bridge: DexKitBridge): QueryResult {
        val mds = bridge.findMethod {
            searchPackages("com.zte.zdm.mo")
            matcher {
                paramTypes(String::class.java, Integer.TYPE, ByteArray::class.java)
                returnType(Integer.TYPE)
            }
        }
        val descs = mds.map { it.toDexMethod().serialize() }.distinct().sorted()
        return if (descs.isEmpty()) {
            QueryResult(QueryKind.MethodList, QueryStatus.NotFound)
        } else {
            QueryResult(QueryKind.MethodList, QueryStatus.Ok, descs)
        }
    }

    /**
     * Finds the legacy SyncML report sender (`public static String(SyncML, *)`) by modifiers,
     * signature, and log literals without relying on obfuscated class or method names.
     */
    private fun legacySyncmlSend(bridge: DexKitBridge): QueryResult {
        val mds = bridge.findMethod {
            matcher {
                modifiers = Modifier.PUBLIC or Modifier.STATIC
                returnType = "java.lang.String"
                paramTypes("com.funambol.framework.core.SyncML", null)
                usingStrings(
                    listOf(
                        "==========reportStatusToServer msg=",
                        "==========reportStatusToServer responseData=",
                    ),
                    EQ,
                )
            }
        }
        return singleMethod(mds)
    }

    private fun recommendWrIconLimit(bridge: DexKitBridge): QueryResult {
        val mds = bridge.findMethod {
            searchPackages("com.zte.wr")
            matcher {
                paramTypes(Integer.TYPE)
                returnType(java.lang.Boolean.TYPE)
                usingStrings(
                    listOf(
                        " iconShowIsError, already in list!",
                        "iconShowIsError, mIconList.size()=",
                    ),
                    EQ,
                )
            }
        }
        return singleMethod(mds)
    }
}
