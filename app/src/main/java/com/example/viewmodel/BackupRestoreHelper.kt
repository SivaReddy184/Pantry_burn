package com.example.viewmodel

import com.example.data.ConsumptionLog
import com.example.data.GroceryItem
import com.example.data.Purchase
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

data class UserProfile(
    val name: String = "",
    val dobMillis: Long? = null
)

data class ParsedBackupData(
    val items: List<Pair<Int, GroceryItem>>,
    val purchases: List<Purchase>,
    val logs: List<ConsumptionLog>,
    val profile: UserProfile?
)

sealed class BackupRestoreResult {
    data class Success(
        val itemsCount: Int,
        val purchasesCount: Int,
        val logsCount: Int,
        val profileRestored: Boolean
    ) : BackupRestoreResult()

    data class Error(val message: String) : BackupRestoreResult()
}

object BackupJsonCodec {

    private fun Double.safeFinite(): Double = if (this.isFinite()) this else 0.0

    fun encodeBackup(
        items: List<GroceryItem>,
        purchases: List<Purchase>,
        logs: List<ConsumptionLog>,
        profile: UserProfile?,
        prettyPrint: Boolean = false
    ): String {
        val root = JSONObject()
        root.put("app", "PantryBurn")
        root.put("version", 2)
        root.put("exportTimestamp", System.currentTimeMillis())

        if (profile != null && (profile.name.isNotBlank() || profile.dobMillis != null)) {
            val profileObj = JSONObject()
            profileObj.put("name", profile.name)
            profileObj.put("dobMillis", profile.dobMillis ?: JSONObject.NULL)
            root.put("profile", profileObj)
        }

        val itemsArr = JSONArray()
        items.forEach { item ->
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("name", item.name)
            obj.put("category", item.category)
            obj.put("unit", item.unit)
            obj.put("currentStock", item.currentStock.safeFinite())
            obj.put("dailyConsumptionRate", item.dailyConsumptionRate.safeFinite())
            obj.put("barcode", item.barcode ?: JSONObject.NULL)
            obj.put("lastPurchaseDate", item.lastPurchaseDate ?: JSONObject.NULL)
            obj.put("lastPurchaseQty", item.lastPurchaseQty?.safeFinite() ?: JSONObject.NULL)
            obj.put("preferredVendor", item.preferredVendor ?: JSONObject.NULL)
            obj.put("lastAutomatedDeductionDate", item.lastAutomatedDeductionDate ?: JSONObject.NULL)
            obj.put("trackingMode", item.trackingMode)
            obj.put("isPaused", item.isPaused)
            itemsArr.put(obj)
        }
        root.put("items", itemsArr)

        val purchasesArr = JSONArray()
        purchases.forEach { p ->
            val obj = JSONObject()
            obj.put("purchaseId", p.purchaseId)
            obj.put("itemId", p.itemId)
            obj.put("date", p.date)
            obj.put("quantityBought", p.quantityBought.safeFinite())
            obj.put("totalPrice", p.totalPrice.safeFinite())
            obj.put("vendor", p.vendor)
            obj.put("brand", p.brand ?: JSONObject.NULL)
            obj.put("rating", p.rating ?: JSONObject.NULL)
            purchasesArr.put(obj)
        }
        root.put("purchases", purchasesArr)

        val logsArr = JSONArray()
        logs.forEach { l ->
            val obj = JSONObject()
            obj.put("id", l.id)
            obj.put("itemId", l.itemId)
            obj.put("date", l.date)
            obj.put("quantityConsumed", l.quantityConsumed.safeFinite())
            obj.put("unit", l.unit)
            obj.put("isAutomated", l.isAutomated)
            logsArr.put(obj)
        }
        root.put("logs", logsArr)

        return if (prettyPrint) root.toString(2) else root.toString()
    }

    /**
     * Cleans common copy/paste artifacts (BOM, zero-width spaces, non-breaking spaces,
     * markdown code fences, double-encoded JSON strings, and surrounding text).
     */
    internal fun sanitizeRawJson(raw: String): String {
        var text = raw
            .replace("\uFEFF", "") // UTF-8 BOM
            .replace("\u200B", "") // Zero-width space
            .replace("\u200C", "") // Zero-width non-joiner
            .replace("\u200D", "") // Zero-width joiner
            .replace("\u2060", "") // Word joiner
            .replace("\u00A0", " ") // Non-breaking space
            .trim()

        // Strip markdown code fences if user pasted from a note/chat
        if (text.startsWith("```")) {
            val firstNewline = text.indexOf('\n')
            if (firstNewline != -1) {
                text = text.substring(firstNewline + 1)
            } else {
                text = text.removePrefix("```json").removePrefix("```")
            }
            if (text.trimEnd().endsWith("```")) {
                text = text.trimEnd().removeSuffix("```")
            }
            text = text.trim()
        }

        // Unwrap double-encoded JSON string e.g. "{\"version\":1,...}"
        if (text.startsWith("\"") && text.endsWith("\"") && text.length >= 2) {
            try {
                val unwrapped = JSONTokener(text).nextValue()
                if (unwrapped is String) {
                    text = unwrapped.trim()
                }
            } catch (_: Exception) {
                // Keep original text for normal error handling below
            }
        }

        // Handle smart/curly quotes introduced by some text editors or messaging apps
        val firstBrace = text.indexOf('{')
        val lastBrace = text.lastIndexOf('}')
        if (firstBrace != -1 && lastBrace > firstBrace) {
            text = text.substring(firstBrace, lastBrace + 1)
        }

        return text.trim()
    }

    private fun replaceSmartQuotes(input: String): String {
        return input
            .replace('\u201C', '"') // “
            .replace('\u201D', '"') // ”
            .replace('\u201E', '"') // „
            .replace('\u2018', '\'') // ‘
            .replace('\u2019', '\'') // ’
    }

    private fun hasKnownBackupSection(obj: JSONObject): Boolean {
        return obj.has("items") || obj.has("purchases") || obj.has("logs") || obj.has("profile")
    }

    private fun parseJsonObjectLeniently(raw: String): Result<JSONObject> {
        val cleaned = sanitizeRawJson(raw)
        if (cleaned.isEmpty()) {
            return Result.failure(IllegalArgumentException("Backup text is empty. Paste your JSON backup or load a backup file."))
        }
        if (!cleaned.startsWith("{")) {
            return Result.failure(IllegalArgumentException("Backup must start with '{'. Make sure you copied the complete PantryBurn JSON."))
        }
        // Fast check for truncated paste (common with Android clipboard history chips)
        if (!cleaned.endsWith("}")) {
            return Result.failure(
                IllegalArgumentException(
                    "The pasted JSON appears incomplete or cut off (missing closing '}'). Use the 'Paste from Clipboard' button or 'Import File' instead."
                )
            )
        }

        val firstAttempt: JSONObject? = try {
            JSONObject(cleaned)
        } catch (_: JSONException) {
            null
        }

        if (firstAttempt != null && hasKnownBackupSection(firstAttempt)) {
            return Result.success(firstAttempt)
        }

        // Retry with smart/curly quotes normalized (handles org.json accepting unquoted Unicode keys like “items”)
        val normalized = replaceSmartQuotes(cleaned)
        if (normalized != cleaned) {
            try {
                val secondAttempt = JSONObject(normalized)
                if (hasKnownBackupSection(secondAttempt)) {
                    return Result.success(secondAttempt)
                }
            } catch (_: JSONException) {
                // Fall through to report diagnostic error below
            }
        }

        return if (firstAttempt != null) {
            Result.failure(
                IllegalArgumentException("This JSON does not look like a PantryBurn backup (missing 'items', 'purchases', or 'logs').")
            )
        } else {
            try {
                JSONObject(cleaned)
                Result.failure(IllegalArgumentException("Could not parse backup JSON."))
            } catch (e: JSONException) {
                Result.failure(
                    IllegalArgumentException(
                        "Invalid JSON syntax: ${e.message ?: "could not parse backup"}. Try using 'Paste from Clipboard' or importing the .json file."
                    )
                )
            }
        }
    }

    fun decodeBackup(rawJson: String): Result<ParsedBackupData> {
        val rootResult = parseJsonObjectLeniently(rawJson)
        val root = rootResult.getOrElse { return Result.failure(it) }

        return try {
            val profile = root.optJSONObject("profile")?.let { pObj ->
                val name = pObj.optNullableString("name").orEmpty()
                val dob = pObj.optNullableLong("dobMillis") ?: pObj.optNullableLong("dob")
                if (name.isNotBlank() || dob != null) UserProfile(name = name, dobMillis = dob) else null
            }

            val itemsArr = root.optJSONArray("items") ?: JSONArray()
            val items = mutableListOf<Pair<Int, GroceryItem>>()
            for (i in 0 until itemsArr.length()) {
                val obj = itemsArr.optJSONObject(i) ?: continue
                val oldId = obj.optSafeInt("id", -1)
                val name = obj.optSafeString("name", "").trim()
                if (name.isEmpty()) continue
                val item = GroceryItem(
                    name = name,
                    category = obj.optSafeString("category", "General").ifBlank { "General" },
                    unit = obj.optSafeString("unit", "units").ifBlank { "units" },
                    currentStock = obj.optSafeDouble("currentStock", 0.0),
                    dailyConsumptionRate = obj.optSafeDouble("dailyConsumptionRate", 0.0),
                    barcode = obj.optNullableString("barcode"),
                    lastPurchaseDate = obj.optNullableLong("lastPurchaseDate"),
                    lastPurchaseQty = obj.optNullableDouble("lastPurchaseQty"),
                    preferredVendor = obj.optNullableString("preferredVendor"),
                    lastAutomatedDeductionDate = obj.optNullableLong("lastAutomatedDeductionDate"),
                    trackingMode = obj.optSafeString("trackingMode", "AUTOMATIC").ifBlank { "AUTOMATIC" },
                    isPaused = obj.optSafeBoolean("isPaused", false)
                )
                items.add(oldId to item)
            }

            val purchasesArr = root.optJSONArray("purchases") ?: JSONArray()
            val purchases = mutableListOf<Purchase>()
            for (i in 0 until purchasesArr.length()) {
                val obj = purchasesArr.optJSONObject(i) ?: continue
                val oldItemId = obj.optSafeInt("itemId", -1)
                if (oldItemId == -1) continue
                val ratingRaw = obj.optNullableInt("rating")
                purchases.add(
                    Purchase(
                        itemId = oldItemId, // Remapped after inserting items
                        date = obj.optSafeLong("date", System.currentTimeMillis()),
                        quantityBought = obj.optSafeDouble("quantityBought", 0.0),
                        totalPrice = obj.optSafeDouble("totalPrice", 0.0),
                        vendor = obj.optSafeString("vendor", "Other").ifBlank { "Other" },
                        brand = obj.optNullableString("brand"),
                        rating = ratingRaw?.takeIf { it in 1..5 }
                    )
                )
            }

            val logsArr = root.optJSONArray("logs") ?: JSONArray()
            val logs = mutableListOf<ConsumptionLog>()
            for (i in 0 until logsArr.length()) {
                val obj = logsArr.optJSONObject(i) ?: continue
                val oldItemId = obj.optSafeInt("itemId", -1)
                if (oldItemId == -1) continue
                logs.add(
                    ConsumptionLog(
                        itemId = oldItemId, // Remapped after inserting items
                        date = obj.optSafeLong("date", System.currentTimeMillis()),
                        quantityConsumed = obj.optSafeDouble("quantityConsumed", 0.0),
                        unit = obj.optSafeString("unit", "units").ifBlank { "units" },
                        isAutomated = obj.optSafeBoolean("isAutomated", false)
                    )
                )
            }

            Result.success(
                ParsedBackupData(
                    items = items,
                    purchases = purchases,
                    logs = logs,
                    profile = profile
                )
            )
        } catch (e: Exception) {
            Result.failure(
                IllegalArgumentException("Failed to read backup entries: ${e.message ?: "unexpected format"}.")
            )
        }
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = opt(key) ?: return null
        val str = value.toString().trim()
        return if (str.isEmpty() || str.equals("null", ignoreCase = true)) null else str
    }

    private fun JSONObject.optSafeString(key: String, default: String): String {
        return optNullableString(key) ?: default
    }

    private fun JSONObject.optNullableLong(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        val value = opt(key) ?: return null
        return when (value) {
            is Number -> value.toLong()
            is String -> value.trim().toLongOrNull() ?: value.trim().toDoubleOrNull()?.toLong()
            else -> null
        }
    }

    private fun JSONObject.optSafeLong(key: String, default: Long): Long {
        return optNullableLong(key) ?: default
    }

    private fun JSONObject.optNullableInt(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        val value = opt(key) ?: return null
        return when (value) {
            is Number -> value.toInt()
            is String -> value.trim().toIntOrNull() ?: value.trim().toDoubleOrNull()?.toInt()
            else -> null
        }
    }

    private fun JSONObject.optSafeInt(key: String, default: Int): Int {
        return optNullableInt(key) ?: default
    }

    private fun JSONObject.optNullableDouble(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val value = opt(key) ?: return null
        val result = when (value) {
            is Number -> value.toDouble()
            is String -> value.trim().replace(",", "").toDoubleOrNull()
            else -> null
        }
        return result?.takeIf { it.isFinite() }
    }

    private fun JSONObject.optSafeDouble(key: String, default: Double): Double {
        return optNullableDouble(key) ?: default
    }

    private fun JSONObject.optSafeBoolean(key: String, default: Boolean): Boolean {
        if (!has(key) || isNull(key)) return default
        return when (val value = opt(key)) {
            is Boolean -> value
            is String -> value.trim().equals("true", ignoreCase = true) || value.trim() == "1"
            is Number -> value.toInt() != 0
            else -> default
        }
    }
}
