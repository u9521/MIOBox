package u9521.mioBox.config.deobfuscation

import org.json.JSONArray
import org.json.JSONObject

enum class QueryKind { Class, Method, Field, ClassList, MethodList, FieldList }

enum class QueryStatus { Ok, NotFound, Ambiguous }

enum class TableValidation {
    Valid,
    FormatMismatch,
    SchemaMismatch,
    QueriesMismatch,
    CrcMismatch,
}

/** Result of one DexKit query serialized as standard JVM descriptor strings. */
data class QueryResult(
    val kind: QueryKind,
    val status: QueryStatus,
    val descriptors: List<String> = emptyList(),
)

data class PkgVersion(val versionName: String, val versionCode: Long, val lastUpdateTime: Long)

/** Per-package deobfuscation schema version and expected query IDs. */
data class DexPackageSpec(
    val packageName: String,
    /** Bump only this package's version when its query matchers change. */
    val schemaVersion: Int,
    val queryIds: Set<String>,
)

/** Precomputed deobfuscation result for one target package. */
data class DexTable(
    val formatVersion: Int,
    val schemaVersion: Int,
    val packageName: String,
    val pkgVersion: PkgVersion,
    val dexCrc: List<DexEntryCrc>,
    val queries: Map<String, QueryResult>,
) {
    fun query(id: String): QueryResult? = queries[id]

    /** Validates wire format, per-package schema version, query set, and APK DEX CRCs. */
    fun validate(spec: DexPackageSpec, currentCrc: List<DexEntryCrc>): TableValidation = when {
        formatVersion != FORMAT_VERSION -> TableValidation.FormatMismatch
        packageName != spec.packageName || schemaVersion != spec.schemaVersion -> TableValidation.SchemaMismatch
        queries.keys != spec.queryIds -> TableValidation.QueriesMismatch
        !DexCrc.matches(dexCrc, currentCrc) -> TableValidation.CrcMismatch
        else -> TableValidation.Valid
    }

    fun toJson(): String {
        val root = JSONObject()
        root.put("formatVersion", formatVersion)
        root.put("schemaVersion", schemaVersion)
        root.put("packageName", packageName)
        root.put(
            "pkgVersion",
            JSONObject().apply {
                put("versionName", pkgVersion.versionName)
                put("versionCode", pkgVersion.versionCode)
                put("lastUpdateTime", pkgVersion.lastUpdateTime)
            },
        )
        root.put(
            "dexCrc",
            JSONArray().apply {
                dexCrc.forEach { e -> put(JSONObject().apply { put("dexName", e.dexName); put("crc", e.crc) }) }
            },
        )
        root.put("queries", JSONObject().apply { queries.forEach { (id, r) -> put(id, encodeResult(r)) } })
        return root.toString()
    }

    companion object {
        const val FORMAT_VERSION = 1

        fun fromJson(text: String?): DexTable? = runCatching {
            if (text.isNullOrBlank()) return null
            val o = JSONObject(text)
            if (!o.has("formatVersion") || !o.has("schemaVersion")) return null
            val ver = o.getJSONObject("pkgVersion")
            val crcArr = o.getJSONArray("dexCrc")
            val crc = ArrayList<DexEntryCrc>(crcArr.length())
            for (i in 0 until crcArr.length()) {
                val e = crcArr.getJSONObject(i)
                crc.add(DexEntryCrc(e.getString("dexName"), e.getLong("crc")))
            }
            val qObj = o.getJSONObject("queries")
            val queries = LinkedHashMap<String, QueryResult>()
            for (id in qObj.keys()) queries[id] = decodeResult(qObj.getJSONObject(id))
            DexTable(
                formatVersion = o.getInt("formatVersion"),
                schemaVersion = o.getInt("schemaVersion"),
                packageName = o.getString("packageName"),
                pkgVersion = PkgVersion(
                    ver.getString("versionName"),
                    ver.getLong("versionCode"),
                    ver.getLong("lastUpdateTime"),
                ),
                dexCrc = crc,
                queries = queries,
            )
        }.getOrNull()
    }
}

private fun encodeResult(r: QueryResult): JSONObject = JSONObject().apply {
    put("kind", r.kind.name)
    put("status", r.status.name)
    put("descriptors", JSONArray().apply { r.descriptors.forEach { put(it) } })
}

private fun decodeResult(o: JSONObject): QueryResult {
    val arr = o.getJSONArray("descriptors")
    val descriptors = ArrayList<String>(arr.length())
    for (i in 0 until arr.length()) descriptors.add(arr.getString(i))
    return QueryResult(
        kind = QueryKind.valueOf(o.getString("kind")),
        status = QueryStatus.valueOf(o.getString("status")),
        descriptors = descriptors,
    )
}
