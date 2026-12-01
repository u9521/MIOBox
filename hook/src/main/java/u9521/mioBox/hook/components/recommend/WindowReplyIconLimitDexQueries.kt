package u9521.mioBox.hook.components.recommend

import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.dex.methodQuery

/** Deobfuscation queries and DexKit matchers for [RemoveWindowReplyIconLimit]. */
object WindowReplyIconLimitDexQueries {
    val wrIconLimit by methodQuery(
        features = setOf(Keys.Android.removeWindowReplyCountRestriction),
    ) { bridge ->
        bridge.findMethod {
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
    }
}
