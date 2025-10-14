package u9521.mioBox.config.store

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit

/** Decoded configuration backup envelope and its typed entries. */
data class BackupDocument(
    val version: Int,
    val appVersion: String,
    val exportedAt: String,
    val entries: Map<String, Any>,
)

/** Validation and parsing errors produced by [ConfigBackupCodec]. */
sealed class BackupFormatException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    class InvalidJson(message: String = "Invalid JSON", cause: Throwable? = null) :
        BackupFormatException(message, cause)

    class MissingVersion(message: String = "Missing or invalid backup version") :
        BackupFormatException(message)

    class UnsupportedVersion(val version: Int) :
        BackupFormatException("Unsupported backup version: $version")

    class MissingEntries(message: String = "Missing or invalid entries object") :
        BackupFormatException(message)

    class InvalidEntry(val key: String, val detail: String) :
        BackupFormatException("Invalid entry '$key': $detail")
}

/** Pure JSON codec for MIOBox configuration backups (schema v[CURRENT_VERSION]). */
object ConfigBackupCodec {
    const val CURRENT_VERSION = 1

    fun nowIso8601(): String = OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString()

    fun encode(
        entries: Map<String, Any>,
        appVersion: String,
        exportedAt: String = nowIso8601(),
    ): String {
        val entriesObj = JSONObject()
        for (key in entries.keys.sorted()) {
            val value = entries.getValue(key)
            val item = JSONObject()
            when (value) {
                is Boolean -> {
                    item.put("type", "bool")
                    item.put("value", value)
                }

                is Int -> {
                    item.put("type", "int")
                    item.put("value", value)
                }

                is Long -> {
                    item.put("type", "long")
                    item.put("value", value)
                }

                is Float -> {
                    if (!value.isFinite()) {
                        throw BackupFormatException.InvalidEntry(key, "Non-finite float value")
                    }
                    item.put("type", "float")
                    item.put("value", value.toDouble())
                }

                is String -> {
                    item.put("type", "string")
                    item.put("value", value)
                }

                is Set<*> -> {
                    val arr = JSONArray()
                    val strings = value.map { elem ->
                        elem as? String
                            ?: throw BackupFormatException.InvalidEntry(key, "Non-string element in string_set")
                    }
                    strings.sorted().forEach { arr.put(it) }
                    item.put("type", "string_set")
                    item.put("value", arr)
                }

                else -> throw BackupFormatException.InvalidEntry(
                    key,
                    "Unsupported value type: ${value::class.java.simpleName}",
                )
            }
            entriesObj.put(key, item)
        }

        val root = JSONObject().apply {
            put("version", CURRENT_VERSION)
            put("appVersion", appVersion)
            put("exportedAt", exportedAt)
            put("entries", entriesObj)
        }
        return root.toString(2)
    }

    fun decode(json: String): BackupDocument {
        val root = try {
            JSONObject(json.trimStart('\uFEFF'))
        } catch (e: JSONException) {
            throw BackupFormatException.InvalidJson(e.message ?: "Invalid JSON", e)
        }

        val version = parseVersion(root.opt("version"))
        if (version !in 1..CURRENT_VERSION) {
            throw BackupFormatException.UnsupportedVersion(version)
        }

        val appVersion = (root.opt("appVersion") as? String).orEmpty()
        val exportedAt = (root.opt("exportedAt") as? String).orEmpty()
        val entriesObj = root.opt("entries") as? JSONObject
            ?: throw BackupFormatException.MissingEntries()

        val entries = linkedMapOf<String, Any>()
        val keys = entriesObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val item = entriesObj.opt(key) as? JSONObject
                ?: throw BackupFormatException.InvalidEntry(key, "Entry must be a JSON object")
            val type = item.opt("type") as? String
                ?: throw BackupFormatException.InvalidEntry(key, "Missing or invalid 'type'")
            val rawValue = item.opt("value").takeIf { it != null && it !== JSONObject.NULL }
                ?: throw BackupFormatException.InvalidEntry(key, "Missing 'value'")

            entries[key] = decodeValue(key, type, rawValue)
        }

        return BackupDocument(
            version = version,
            appVersion = appVersion,
            exportedAt = exportedAt,
            entries = entries,
        )
    }

    private fun parseVersion(raw: Any?): Int = when (raw) {
        is Int -> raw
        is Long -> {
            if (raw !in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) {
                throw BackupFormatException.UnsupportedVersion(
                    if (raw > 0) Int.MAX_VALUE else Int.MIN_VALUE,
                )
            }
            raw.toInt()
        }

        is Double -> {
            if (!raw.isFinite() || raw % 1.0 != 0.0 ||
                raw < Int.MIN_VALUE.toDouble() || raw > Int.MAX_VALUE.toDouble()
            ) {
                throw BackupFormatException.MissingVersion()
            }
            raw.toInt()
        }

        else -> throw BackupFormatException.MissingVersion()
    }

    private fun decodeValue(key: String, type: String, rawValue: Any): Any = when (type) {
        "bool" -> rawValue as? Boolean
            ?: throw BackupFormatException.InvalidEntry(key, "Expected boolean")

        "int" -> when (rawValue) {
            is Int -> rawValue
            is Long -> {
                if (rawValue !in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) {
                    throw BackupFormatException.InvalidEntry(key, "Int value out of range")
                }
                rawValue.toInt()
            }

            else -> throw BackupFormatException.InvalidEntry(key, "Expected int")
        }

        "long" -> when (rawValue) {
            is Int -> rawValue.toLong()
            is Long -> rawValue
            else -> throw BackupFormatException.InvalidEntry(key, "Expected long")
        }

        "float" -> {
            if (rawValue is Boolean || rawValue !is Number) {
                throw BackupFormatException.InvalidEntry(key, "Expected finite number")
            }
            val f = rawValue.toFloat()
            if (!f.isFinite()) {
                throw BackupFormatException.InvalidEntry(key, "Float value is not finite")
            }
            f
        }

        "string" -> rawValue as? String
            ?: throw BackupFormatException.InvalidEntry(key, "Expected string")

        "string_set" -> {
            val arr = rawValue as? JSONArray
                ?: throw BackupFormatException.InvalidEntry(key, "Expected JSON array")
            buildSet(arr.length()) {
                for (i in 0 until arr.length()) {
                    val elem = arr.opt(i) as? String
                        ?: throw BackupFormatException.InvalidEntry(key, "Element $i is not a string")
                    add(elem)
                }
            }
        }

        else -> throw BackupFormatException.InvalidEntry(key, "Unknown type '$type'")
    }
}
