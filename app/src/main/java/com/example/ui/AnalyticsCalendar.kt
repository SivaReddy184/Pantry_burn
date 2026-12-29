package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ConsumptionLogWithItem
import com.example.data.GroceryItem
import com.example.ui.theme.AlertOOS
import com.example.ui.theme.StatusHealthy
import com.example.ui.theme.WarningSoon
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.*

private val calQtyFormat = DecimalFormat("#,##0.00")

enum class DayLoggingStatus {
    ALL_LOGGED,       // All products logged -> Green tick
    PARTIAL_MISSED,   // Even 1 missed, but at least half logged -> Yellow
    MOSTLY_MISSED,    // Less than half logged -> Red
    FUTURE,           // Future date -> Neutral
    NO_PRODUCTS       // No active products -> Neutral
}

fun evaluateDayLoggingStatus(
    loggedCount: Int,
    expectedCount: Int,
    isFuture: Boolean
): DayLoggingStatus {
    if (isFuture) return DayLoggingStatus.FUTURE
    if (expectedCount <= 0) return DayLoggingStatus.NO_PRODUCTS
    return when {
        loggedCount >= expectedCount -> DayLoggingStatus.ALL_LOGGED
        loggedCount * 2 >= expectedCount -> DayLoggingStatus.PARTIAL_MISSED
        else -> DayLoggingStatus.MOSTLY_MISSED
    }
}

private data class DayTakenEntry(
    val item: GroceryItem,
    val totalQty: Double,
    val logsCount: Int,
    val hasAutomated: Boolean,
    val latestTimestamp: Long
)

private data class DayLoggingSummary(
    val year: Int,
    val month: Int, // 0-indexed
    val dayOfMonth: Int,
    val isToday: Boolean,
    val isFuture: Boolean,
    val expectedItems: List<GroceryItem>,
    val takenEntries: List<DayTakenEntry>,
    val missedItems: List<GroceryItem>,
    val pausedUnloggedItems: List<GroceryItem>,
    val status: DayLoggingStatus
)

private fun buildDaySummary(
    year: Int,
    month: Int,
    day: Int,
    allItems: List<GroceryItem>,
    logsByDay: Map<Int, List<ConsumptionLogWithItem>>,
    todayYear: Int,
    todayMonth: Int,
    todayDay: Int
): DayLoggingSummary {
    val activeItems = allItems.filter { !it.isPaused }.sortedBy { it.name.lowercase(Locale.getDefault()) }
    val pausedItems = allItems.filter { it.isPaused }.sortedBy { it.name.lowercase(Locale.getDefault()) }
    val expectedItems = if (activeItems.isNotEmpty()) activeItems else allItems.sortedBy { it.name.lowercase(Locale.getDefault()) }

    val dayLogs = logsByDay[day].orEmpty()
    val logsByItemId = dayLogs.groupBy { it.log.itemId }

    val takenEntries = logsByItemId.mapNotNull { (itemId, logs) ->
        val item = logs.firstOrNull()?.item ?: allItems.find { it.id == itemId } ?: return@mapNotNull null
        DayTakenEntry(
            item = item,
            totalQty = logs.sumOf { it.log.quantityConsumed },
            logsCount = logs.size,
            hasAutomated = logs.any { it.log.isAutomated },
            latestTimestamp = logs.maxOf { it.log.date }
        )
    }.sortedBy { it.item.name.lowercase(Locale.getDefault()) }

    val takenItemIds = takenEntries.map { it.item.id }.toSet()
    val missedItems = expectedItems.filter { it.id !in takenItemIds }
    val pausedUnloggedItems = if (activeItems.isNotEmpty()) {
        pausedItems.filter { it.id !in takenItemIds }
    } else {
        emptyList()
    }

    val loggedExpectedCount = expectedItems.count { it.id in takenItemIds }

    val isToday = year == todayYear && month == todayMonth && day == todayDay
    val isFuture = when {
        year > todayYear -> true
        year == todayYear && month > todayMonth -> true
        year == todayYear && month == todayMonth && day > todayDay -> true
        else -> false
    }

    val status = evaluateDayLoggingStatus(
        loggedCount = loggedExpectedCount,
        expectedCount = expectedItems.size,
        isFuture = isFuture
    )

    return DayLoggingSummary(
        year = year,
        month = month,
        dayOfMonth = day,
        isToday = isToday,
        isFuture = isFuture,
        expectedItems = expectedItems,
        takenEntries = takenEntries,
        missedItems = missedItems,
        pausedUnloggedItems = pausedUnloggedItems,
        status = status
    )
}

private fun greenColorForSurface(): Color = Color(0xFF1B8E4B)
private fun amberColorForSurface(): Color = Color(0xFFD99000)

@Composable
fun AnalyticsLoggingCalendarCard(
    selectedYear: Int,
    selectedMonth: Int,
    items: List<GroceryItem>,
    consumptionLogs: List<ConsumptionLogWithItem>,
    onChangeMonth: (year: Int, month: Int) -> Unit,
    onOpenMonthPicker: () -> Unit,
    onRecordConsumptionForDate: (itemId: Int, qty: Double, dateMillis: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val todayCal = remember { Calendar.getInstance() }
    val todayYear = todayCal.get(Calendar.YEAR)
    val todayMonth = todayCal.get(Calendar.MONTH)
    val todayDay = todayCal.get(Calendar.DAY_OF_MONTH)

    var selectedDayForSheet by remember(selectedYear, selectedMonth) { mutableStateOf<Int?>(null) }

    val monthCal = remember(selectedYear, selectedMonth) {
        Calendar.getInstance().apply {
            set(Calendar.YEAR, selectedYear)
            set(Calendar.MONTH, selectedMonth)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }

    val monthLabel = remember(monthCal) {
        SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(monthCal.time)
    }

    val firstDayOfWeekOffset = remember(monthCal) {
        monthCal.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY // 0 = Sun .. 6 = Sat
    }

    val daysInMonth = remember(monthCal) {
        monthCal.getActualMaximum(Calendar.DAY_OF_MONTH)
    }

    // Group consumption logs for the selected month by day-of-month
    val logsByDay = remember(consumptionLogs, selectedYear, selectedMonth) {
        val map = mutableMapOf<Int, MutableList<ConsumptionLogWithItem>>()
        val tempCal = Calendar.getInstance()
        consumptionLogs.forEach { logWithItem ->
            tempCal.timeInMillis = logWithItem.log.date
            if (tempCal.get(Calendar.YEAR) == selectedYear && tempCal.get(Calendar.MONTH) == selectedMonth) {
                val day = tempCal.get(Calendar.DAY_OF_MONTH)
                map.getOrPut(day) { mutableListOf() }.add(logWithItem)
            }
        }
        map
    }

    val summariesByDay = remember(items, logsByDay, selectedYear, selectedMonth, daysInMonth) {
        (1..daysInMonth).associateWith { day ->
            buildDaySummary(
                year = selectedYear,
                month = selectedMonth,
                day = day,
                allItems = items,
                logsByDay = logsByDay,
                todayYear = todayYear,
                todayMonth = todayMonth,
                todayDay = todayDay
            )
        }
    }

    val perfectDays = remember(summariesByDay) {
        summariesByDay.values.count { it.status == DayLoggingStatus.ALL_LOGGED }
    }
    val partialDays = remember(summariesByDay) {
        summariesByDay.values.count { it.status == DayLoggingStatus.PARTIAL_MISSED }
    }
    val missedDays = remember(summariesByDay) {
        summariesByDay.values.count { it.status == DayLoggingStatus.MOSTLY_MISSED }
    }

    val weekDays = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("analytics_calendar_card"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Section Title + Month Navigation
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Daily Logging Calendar",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Tap any date to see what was taken or missed.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Dedicated Month Switcher inside Calendar
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            val cal = Calendar.getInstance().apply {
                                set(Calendar.YEAR, selectedYear)
                                set(Calendar.MONTH, selectedMonth)
                                add(Calendar.MONTH, -1)
                            }
                            onChangeMonth(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH))
                        },
                        modifier = Modifier.testTag("calendar_prev_month")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronLeft,
                            contentDescription = "Previous month",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenMonthPicker)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CalendarMonth,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = monthLabel,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    IconButton(
                        onClick = {
                            val cal = Calendar.getInstance().apply {
                                set(Calendar.YEAR, selectedYear)
                                set(Calendar.MONTH, selectedMonth)
                                add(Calendar.MONTH, 1)
                            }
                            onChangeMonth(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH))
                        },
                        modifier = Modifier.testTag("calendar_next_month")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = "Next month",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Legend Chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CalendarLegendChip(
                    color = greenColorForSurface(),
                    label = "All ($perfectDays)",
                    isCheck = true
                )
                CalendarLegendChip(
                    color = amberColorForSurface(),
                    label = "Missed ≥50% ($partialDays)",
                    isCheck = false
                )
                CalendarLegendChip(
                    color = AlertOOS,
                    label = "<50% ($missedDays)",
                    isCheck = false
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Weekday Headers
            Row(modifier = Modifier.fillMaxWidth()) {
                weekDays.forEach { dayName ->
                    Text(
                        text = dayName,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Calendar Grid Rows
            val totalCells = firstDayOfWeekOffset + daysInMonth
            val numRows = (totalCells + 6) / 7

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in 0 until numRows) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        for (col in 0 until 7) {
                            val cellIndex = row * 7 + col
                            val dayNumber = cellIndex - firstDayOfWeekOffset + 1
                            if (dayNumber < 1 || dayNumber > daysInMonth) {
                                Spacer(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                )
                            } else {
                                val summary = summariesByDay[dayNumber]!!
                                CalendarDayCell(
                                    summary = summary,
                                    isSelected = selectedDayForSheet == dayNumber,
                                    onClick = { selectedDayForSheet = dayNumber },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    selectedDayForSheet?.let { dayNum ->
        val summary = summariesByDay[dayNum]
        if (summary != null) {
            DayLoggingDetailSheet(
                summary = summary,
                onDismiss = { selectedDayForSheet = null },
                onLogMissedItem = { item ->
                    val cal = Calendar.getInstance().apply {
                        set(Calendar.YEAR, summary.year)
                        set(Calendar.MONTH, summary.month)
                        set(Calendar.DAY_OF_MONTH, summary.dayOfMonth)
                        if (!summary.isToday) {
                            set(Calendar.HOUR_OF_DAY, 12)
                            set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                    }
                    onRecordConsumptionForDate(item.id, item.dailyConsumptionRate, cal.timeInMillis)
                }
            )
        }
    }
}

@Composable
private fun CalendarLegendChip(
    color: Color,
    label: String,
    isCheck: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 7.dp, vertical = 4.dp)
    ) {
        if (isCheck) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(12.dp)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}

@Composable
private fun CalendarDayCell(
    summary: DayLoggingSummary,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val green = greenColorForSurface()
    val amber = amberColorForSurface()

    val (bgColor, statusColor) = when (summary.status) {
        DayLoggingStatus.ALL_LOGGED -> StatusHealthy.copy(alpha = 0.18f) to green
        DayLoggingStatus.PARTIAL_MISSED -> WarningSoon.copy(alpha = 0.22f) to amber
        DayLoggingStatus.MOSTLY_MISSED -> AlertOOS.copy(alpha = 0.15f) to AlertOOS
        DayLoggingStatus.FUTURE -> Color.Transparent to MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
        DayLoggingStatus.NO_PRODUCTS -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f) to MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    }

    val borderColor = when {
        isSelected -> MaterialTheme.colorScheme.primary
        summary.isToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
        summary.status != DayLoggingStatus.FUTURE && summary.status != DayLoggingStatus.NO_PRODUCTS -> statusColor.copy(alpha = 0.35f)
        else -> Color.Transparent
    }
    val borderWidth = if (isSelected || summary.isToday) 1.8.dp else 1.dp

    val expectedCount = summary.expectedItems.size
    val loggedExpectedCount = expectedCount - summary.missedItems.size

    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(50.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(borderWidth, borderColor, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("calendar_day_${summary.dayOfMonth}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = summary.dayOfMonth.toString(),
            fontSize = 13.sp,
            fontWeight = if (summary.isToday || summary.status == DayLoggingStatus.ALL_LOGGED) FontWeight.Bold else FontWeight.Medium,
            color = when {
                summary.status == DayLoggingStatus.FUTURE -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                summary.isToday -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurface
            },
            lineHeight = 14.sp
        )

        Spacer(modifier = Modifier.height(2.dp))

        when (summary.status) {
            DayLoggingStatus.ALL_LOGGED -> {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "All products logged",
                    tint = green,
                    modifier = Modifier.size(15.dp)
                )
            }
            DayLoggingStatus.PARTIAL_MISSED -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(amber)
                    )
                    Text(
                        text = "$loggedExpectedCount/$expectedCount",
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = amber,
                        lineHeight = 9.sp
                    )
                }
            }
            DayLoggingStatus.MOSTLY_MISSED -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(AlertOOS)
                    )
                    Text(
                        text = "$loggedExpectedCount/$expectedCount",
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = AlertOOS,
                        lineHeight = 9.sp
                    )
                }
            }
            DayLoggingStatus.FUTURE, DayLoggingStatus.NO_PRODUCTS -> {
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayLoggingDetailSheet(
    summary: DayLoggingSummary,
    onDismiss: () -> Unit,
    onLogMissedItem: (GroceryItem) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val green = greenColorForSurface()
    val amber = amberColorForSurface()

    val dateTitle = remember(summary.year, summary.month, summary.dayOfMonth) {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, summary.year)
            set(Calendar.MONTH, summary.month)
            set(Calendar.DAY_OF_MONTH, summary.dayOfMonth)
        }
        SimpleDateFormat("EEEE, dd MMM yyyy", Locale.getDefault()).format(cal.time)
    }

    val timeFormat = remember { SimpleDateFormat("hh:mm a", Locale.getDefault()) }

    val expectedCount = summary.expectedItems.size
    val loggedExpectedCount = expectedCount - summary.missedItems.size
    val progress = if (expectedCount > 0) loggedExpectedCount.toFloat() / expectedCount.toFloat() else 0f

    val (badgeLabel, badgeColor) = when (summary.status) {
        DayLoggingStatus.ALL_LOGGED -> "All Logged" to green
        DayLoggingStatus.PARTIAL_MISSED -> "${summary.missedItems.size} Missed" to amber
        DayLoggingStatus.MOSTLY_MISSED -> "${summary.missedItems.size} Missed" to AlertOOS
        DayLoggingStatus.FUTURE -> "Upcoming" to MaterialTheme.colorScheme.primary
        DayLoggingStatus.NO_PRODUCTS -> "No Active Items" to MaterialTheme.colorScheme.onSurfaceVariant
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (summary.isToday) "$dateTitle (Today)" else dateTitle,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = badgeColor.copy(alpha = 0.14f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = when (summary.status) {
                                        DayLoggingStatus.ALL_LOGGED -> Icons.Rounded.CheckCircle
                                        DayLoggingStatus.PARTIAL_MISSED -> Icons.Rounded.Warning
                                        DayLoggingStatus.MOSTLY_MISSED -> Icons.Rounded.Cancel
                                        else -> Icons.Rounded.Schedule
                                    },
                                    contentDescription = null,
                                    tint = badgeColor,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = badgeLabel,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeColor
                                )
                            }
                        }

                        if (expectedCount > 0) {
                            Text(
                                text = "$loggedExpectedCount of $expectedCount products taken",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close details")
                }
            }

            if (expectedCount > 0 && !summary.isFuture) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = badgeColor,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                )
            }

            // TAKEN SECTION
            Text(
                text = "TAKEN (${summary.takenEntries.size})",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                color = green
            )

            if (summary.takenEntries.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (summary.isFuture) {
                            "No logs recorded yet for this upcoming date."
                        } else {
                            "No products were logged on this date."
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    summary.takenEntries.forEach { entry ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = StatusHealthy.copy(alpha = 0.1f),
                            border = BorderStroke(1.dp, green.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Taken",
                                    tint = green,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.item.name,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val logMeta = buildString {
                                        if (entry.logsCount > 1) append("${entry.logsCount} logs • ")
                                        append(if (entry.hasAutomated) "Auto" else "Manual")
                                        append(" • ${timeFormat.format(Date(entry.latestTimestamp))}")
                                    }
                                    Text(
                                        text = logMeta,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "${calQtyFormat.format(entry.totalQty)} ${entry.item.unit}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = green
                                )
                            }
                        }
                    }
                }
            }

            // NOT TAKEN SECTION
            Text(
                text = if (summary.isFuture) "PLANNED (${summary.missedItems.size})" else "NOT TAKEN (${summary.missedItems.size})",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                color = if (summary.isFuture) MaterialTheme.colorScheme.onSurfaceVariant else AlertOOS
            )

            if (summary.missedItems.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = StatusHealthy.copy(alpha = 0.1f),
                    border = BorderStroke(1.dp, green.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = null,
                            tint = green,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Awesome! Every product was logged on this day.",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    summary.missedItems.forEach { item ->
                        val rowTint = if (summary.isFuture) MaterialTheme.colorScheme.onSurfaceVariant else AlertOOS
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (summary.isFuture) {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            } else {
                                AlertOOS.copy(alpha = 0.08f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (summary.isFuture) MaterialTheme.colorScheme.outlineVariant else AlertOOS.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (summary.isFuture) Icons.Rounded.Schedule else Icons.Rounded.Cancel,
                                    contentDescription = if (summary.isFuture) "Planned" else "Not taken",
                                    tint = rowTint,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val subText = if (item.dailyConsumptionRate > 0) {
                                        "Daily target: ${calQtyFormat.format(item.dailyConsumptionRate)} ${item.unit}"
                                    } else {
                                        "No daily rate set"
                                    }
                                    Text(
                                        text = "$subText • Stock: ${calQtyFormat.format(item.currentStock)}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (!summary.isFuture && item.dailyConsumptionRate > 0 && item.currentStock > 0) {
                                    FilledTonalButton(
                                        onClick = { onLogMissedItem(item) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text("Log", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (summary.pausedUnloggedItems.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Text(
                    text = "PAUSED (${summary.pausedUnloggedItems.size}) — excluded from daily target",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = summary.pausedUnloggedItems.joinToString(", ") { it.name },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
