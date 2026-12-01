package u9521.mioBox.hook.components.systemupdate

import u9521.mioBox.config.model.Keys
import u9521.mioBox.config.model.PrefKey
import u9521.mioBox.hook.dex.methodListQuery
import u9521.mioBox.hook.dex.methodQuery
import java.lang.reflect.Modifier

/** Deobfuscation queries and DexKit matchers for `com.zte.zdm`. */
object ZdmDexQueries {
    private val MOCK_FEATURE_KEYS: Set<PrefKey<*>> = setOf(
        Keys.SystemUpdate.mockModelSw, Keys.SystemUpdate.mockModel,
        Keys.SystemUpdate.mockManufactureSw, Keys.SystemUpdate.mockManufacture,
        Keys.SystemUpdate.mockImeiSw, Keys.SystemUpdate.mockImei,
        Keys.SystemUpdate.mockLocalSw, Keys.SystemUpdate.mockLocal,
        Keys.SystemUpdate.mockSignSw, Keys.SystemUpdate.mockSign,
        Keys.SystemUpdate.mockFingerprintSw, Keys.SystemUpdate.mockFingerprint,
        Keys.SystemUpdate.mockInnerVSw, Keys.SystemUpdate.mockInnerV,
        Keys.SystemUpdate.mockSwvSw, Keys.SystemUpdate.mockSwv,
        Keys.SystemUpdate.mockCorrelatorSw, Keys.SystemUpdate.mockCorrelator,
        Keys.SystemUpdate.mockErrcodeSw, Keys.SystemUpdate.mockErrcode,
        Keys.SystemUpdate.mockAutoUpdateSw, Keys.SystemUpdate.mockAutoUpdate,
        Keys.SystemUpdate.mockDownloadTimeSw, Keys.SystemUpdate.mockDownloadTime,
        Keys.SystemUpdate.mockUpdateTimeSw, Keys.SystemUpdate.mockUpdateTime,
        Keys.SystemUpdate.mockAutoUpdateTimeSw, Keys.SystemUpdate.mockAutoUpdateTime,
    )

    val logHttpExec by methodQuery(
        features = setOf(Keys.SystemUpdate.logInfo),
    ) { bridge ->
        bridge.findClass {
            searchPackages("com.zte.zdm.framework.http")
            matcher { addUsingString("Content-Length", EQ); addUsingString("Content-Type", EQ) }
        }.findMethod {
            matcher {
                paramTypes(String::class.java, String::class.java)
                invokeMethods { add { descriptor = "Ljava/lang/String;->getBytes(Ljava/lang/String;)[B" } }
            }
        }
    }

    /**
     * Finds all MO read dispatchers (`int(String, int, byte[])`) under `com.zte.zdm.mo` by
     * package and signature; DevInfo/DevInfoEX/DevDetail handlers dispatch by LocURI tail.
     */
    val moDispatch by methodListQuery(
        features = MOCK_FEATURE_KEYS,
    ) { bridge ->
        bridge.findMethod {
            searchPackages("com.zte.zdm.mo")
            matcher {
                paramTypes(String::class.java, Integer.TYPE, ByteArray::class.java)
                returnType(Integer.TYPE)
            }
        }
    }

    /**
     * Finds the legacy SyncML report sender (`public static String(SyncML, *)`) by modifiers,
     * signature, and log literals without relying on obfuscated class or method names.
     */
    val legacySyncmlSend by methodQuery(
        features = MOCK_FEATURE_KEYS + Keys.SystemUpdate.logInfo,
    ) { bridge ->
        bridge.findMethod {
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
    }
}
