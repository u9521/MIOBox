package u9521.mioBox.foundation.dexkit

enum class DexState { NotInstalled, NotGenerated, Ready, Stale, Generating, Failed }

data class DexStatus(val packageName: String, val state: DexState, val message: String = "")
