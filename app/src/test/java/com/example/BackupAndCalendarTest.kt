package com.example

import com.example.data.ConsumptionLog
import com.example.data.GroceryItem
import com.example.data.Purchase
import com.example.ui.DayLoggingStatus
import com.example.ui.evaluateDayLoggingStatus
import com.example.viewmodel.BackupJsonCodec
import com.example.viewmodel.UserProfile
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupAndCalendarTest {

    @Test
    fun backupRoundTrip_compactAndPretty_preservesAllDataIncludingProfileAndBrandRating() {
        val items = listOf(
            GroceryItem(
                id = 1,
                name = "Almonds",
                category = "Nuts",
                unit = "g",
                currentStock = 250.5,
                dailyConsumptionRate = 30.0,
                barcode = "8901058002314",
                lastPurchaseDate = 1700000000000L,
                lastPurchaseQty = 500.0,
                preferredVendor = "Bigbasket",
                lastAutomatedDeductionDate = 1700001000000L,
                trackingMode = "AUTOMATIC",
                isPaused = false
            )
        )
        val purchases = listOf(
            Purchase(
                purchaseId = 10,
                itemId = 1,
                date = 1700000000000L,
                quantityBought = 500.0,
                totalPrice = 450.0,
                vendor = "Bigbasket",
                brand = "Happilo",
                rating = 5
            )
        )
        val logs = listOf(
            ConsumptionLog(
                id = 100,
                itemId = 1,
                date = 1700086400000L,
                quantityConsumed = 30.0,
                unit = "g",
                isAutomated = false
            )
        )
        val profile = UserProfile(name = "Siva Reddy", dobMillis = 900000000000L)

        // Compact round-trip
        val compact = BackupJsonCodec.encodeBackup(items, purchases, logs, profile, prettyPrint = false)
        val decodedCompact = BackupJsonCodec.decodeBackup(compact).getOrThrow()
        assertEquals(1, decodedCompact.items.size)
        assertEquals("Almonds", decodedCompact.items[0].second.name)
        assertEquals(250.5, decodedCompact.items[0].second.currentStock, 0.001)
        assertEquals("Happilo", decodedCompact.purchases[0].brand)
        assertEquals(5, decodedCompact.purchases[0].rating)
        assertEquals(1, decodedCompact.logs.size)
        assertEquals("Siva Reddy", decodedCompact.profile?.name)
        assertEquals(900000000000L, decodedCompact.profile?.dobMillis)

        // Pretty-printed round-trip with copy/paste artifacts (BOM, markdown fence, non-breaking spaces)
        val pretty = BackupJsonCodec.encodeBackup(items, purchases, logs, profile, prettyPrint = true)
        val messy = "\uFEFF```json\n" + pretty.replace(" ", "\u00A0") + "\n```\u200B"
        val decodedMessy = BackupJsonCodec.decodeBackup(messy).getOrThrow()
        assertEquals(1, decodedMessy.items.size)
        assertEquals("Almonds", decodedMessy.items[0].second.name)
        assertEquals("Siva Reddy", decodedMessy.profile?.name)
    }

    @Test
    fun backupDecode_handlesSmartQuotesAndDoubleEncodedJson() {
        val raw = """{"version":1,"items":[{"id":1,"name":"Oats","category":"Grains","unit":"g","currentStock":400,"dailyConsumptionRate":50,"barcode":null,"lastPurchaseDate":null,"lastPurchaseQty":null,"preferredVendor":null,"lastAutomatedDeductionDate":null,"trackingMode":"MANUAL","isPaused":false}],"purchases":[],"logs":[]}"""
        val smartQuoted = raw.replace("\"", "\u201C")
        val decodedSmart = BackupJsonCodec.decodeBackup(smartQuoted).getOrThrow()
        assertEquals("Oats", decodedSmart.items[0].second.name)
        assertEquals("MANUAL", decodedSmart.items[0].second.trackingMode)

        val doubleEncoded = "\"" + raw.replace("\"", "\\\"") + "\""
        val decodedDouble = BackupJsonCodec.decodeBackup(doubleEncoded).getOrThrow()
        assertEquals("Oats", decodedDouble.items[0].second.name)
    }

    @Test
    fun backupDecode_truncatedJsonGivesClearError() {
        val truncated = """{"version":2,"items":[{"id":1,"name":"Almonds","currentStock":500"""
        val result = BackupJsonCodec.decodeBackup(truncated)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("incomplete") == true)
    }

    @Test
    fun backupEncode_handlesNaNAndInfinityGracefully() {
        val item = GroceryItem(
            id = 1,
            name = "Test",
            category = "General",
            unit = "g",
            currentStock = Double.NaN,
            dailyConsumptionRate = Double.POSITIVE_INFINITY
        )
        val encoded = BackupJsonCodec.encodeBackup(listOf(item), emptyList(), emptyList(), null)
        val decoded = BackupJsonCodec.decodeBackup(encoded).getOrThrow()
        assertEquals(0.0, decoded.items[0].second.currentStock, 0.0001)
        assertEquals(0.0, decoded.items[0].second.dailyConsumptionRate, 0.0001)
    }

    @Test
    fun calendarStatusThresholds_followExactRules() {
        // All logged -> GREEN tick
        assertEquals(DayLoggingStatus.ALL_LOGGED, evaluateDayLoggingStatus(6, 6, isFuture = false))
        assertEquals(DayLoggingStatus.ALL_LOGGED, evaluateDayLoggingStatus(7, 6, isFuture = false))
        assertEquals(DayLoggingStatus.ALL_LOGGED, evaluateDayLoggingStatus(1, 1, isFuture = false))

        // Even 1 missed (and >= half logged) -> YELLOW
        assertEquals(DayLoggingStatus.PARTIAL_MISSED, evaluateDayLoggingStatus(5, 6, isFuture = false))
        assertEquals(DayLoggingStatus.PARTIAL_MISSED, evaluateDayLoggingStatus(4, 6, isFuture = false))
        assertEquals(DayLoggingStatus.PARTIAL_MISSED, evaluateDayLoggingStatus(3, 6, isFuture = false))
        assertEquals(DayLoggingStatus.PARTIAL_MISSED, evaluateDayLoggingStatus(3, 5, isFuture = false))
        assertEquals(DayLoggingStatus.PARTIAL_MISSED, evaluateDayLoggingStatus(1, 2, isFuture = false))

        // Less than half logged -> RED
        assertEquals(DayLoggingStatus.MOSTLY_MISSED, evaluateDayLoggingStatus(2, 6, isFuture = false))
        assertEquals(DayLoggingStatus.MOSTLY_MISSED, evaluateDayLoggingStatus(1, 6, isFuture = false))
        assertEquals(DayLoggingStatus.MOSTLY_MISSED, evaluateDayLoggingStatus(0, 6, isFuture = false))
        assertEquals(DayLoggingStatus.MOSTLY_MISSED, evaluateDayLoggingStatus(2, 5, isFuture = false))
        assertEquals(DayLoggingStatus.MOSTLY_MISSED, evaluateDayLoggingStatus(0, 1, isFuture = false))

        // Future / empty
        assertEquals(DayLoggingStatus.FUTURE, evaluateDayLoggingStatus(0, 5, isFuture = true))
        assertEquals(DayLoggingStatus.NO_PRODUCTS, evaluateDayLoggingStatus(0, 0, isFuture = false))
    }
}
