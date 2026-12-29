package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AlertOOS
import com.example.ui.theme.StatusHealthy
import com.example.viewmodel.BackupRestoreResult
import com.example.viewmodel.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

private fun formatDobUtc(dobMillis: Long): String {
    val sdf = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    return sdf.format(Date(dobMillis))
}

private fun calculateAgeFromUtcDob(dobMillis: Long): Int? {
    val dobCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        timeInMillis = dobMillis
    }
    val today = Calendar.getInstance()
    var age = today.get(Calendar.YEAR) - dobCal.get(Calendar.YEAR)
    val todayMonth = today.get(Calendar.MONTH)
    val dobMonth = dobCal.get(Calendar.MONTH)
    if (todayMonth < dobMonth || (todayMonth == dobMonth && today.get(Calendar.DAY_OF_MONTH) < dobCal.get(Calendar.DAY_OF_MONTH))) {
        age--
    }
    return age.takeIf { it in 0..130 }
}

private fun computeInitials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> ""
        parts.size == 1 -> parts[0].take(2).uppercase(Locale.getDefault())
        else -> (parts.first().take(1) + parts.last().take(1)).uppercase(Locale.getDefault())
    }
}

@Composable
fun ProfileMenuTrigger(
    userProfile: UserProfile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val displayLabel = remember(userProfile.name) {
        val firstWord = userProfile.name.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        if (firstWord.isNotEmpty()) firstWord else "Profile"
    }
    val initials = remember(userProfile.name) { computeInitials(userProfile.name) }

    Box(
        modifier = modifier
            .padding(end = 10.dp)
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .testTag("profile_menu_button"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
        ) {
            Row(
                modifier = Modifier.padding(start = 6.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    if (initials.isNotEmpty()) {
                        Text(
                            text = initials,
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Text(
                    text = displayLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 84.dp)
                )
                Icon(
                    imageVector = Icons.Rounded.ArrowDropDown,
                    contentDescription = "Open profile menu",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileMenuSheet(
    userProfile: UserProfile,
    onDismiss: () -> Unit,
    onSaveProfile: (name: String, dobMillis: Long?) -> Unit,
    onExportBackupJson: suspend (prettyPrint: Boolean) -> String,
    onImportBackupJson: suspend (json: String, replaceExisting: Boolean) -> BackupRestoreResult
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var nameInput by remember(userProfile.name) { mutableStateOf(userProfile.name) }
    var dobMillis by remember(userProfile.dobMillis) { mutableStateOf(userProfile.dobMillis) }
    var showDobPicker by remember { mutableStateOf(false) }

    var isRestoreMode by remember { mutableStateOf(false) }
    var restoreText by remember { mutableStateOf("") }
    var replaceExisting by remember { mutableStateOf(true) }
    var isWorking by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isErrorStatus by remember { mutableStateOf(false) }

    val saveBackupFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isWorking = true
            statusMessage = null
            try {
                val json = onExportBackupJson(true)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(json.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("Could not open selected file.")
                }
                isErrorStatus = false
                statusMessage = "Backup JSON file saved successfully!"
                Toast.makeText(context, "Backup file saved!", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                isErrorStatus = true
                statusMessage = "Failed to save backup file: ${e.message ?: "unknown error"}"
            } finally {
                isWorking = false
            }
        }
    }

    val openBackupFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isWorking = true
            statusMessage = null
            try {
                val fileText = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                        it.readText()
                    } ?: throw IllegalStateException("Could not read selected file.")
                }
                restoreText = fileText
                isRestoreMode = true
                isErrorStatus = false
                statusMessage = "Loaded file (${fileText.length} chars). Tap 'Restore Now' to apply."
            } catch (e: Exception) {
                isErrorStatus = true
                statusMessage = "Failed to read file: ${e.message ?: "unknown error"}"
            } finally {
                isWorking = false
            }
        }
    }

    if (showDobPicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = dobMillis,
            yearRange = 1920..Calendar.getInstance().get(Calendar.YEAR)
        )
        DatePickerDialog(
            onDismissRequest = { showDobPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        dobMillis = datePickerState.selectedDateMillis
                        showDobPicker = false
                    }
                ) {
                    Text("Confirm")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDobPicker = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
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
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val initials = computeInitials(nameInput.ifBlank { userProfile.name })
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        if (initials.isNotEmpty()) {
                            Text(
                                text = initials,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = "User avatar",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = if (isRestoreMode) "Restore Backup" else nameInput.ifBlank { "Your Profile" },
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val age = dobMillis?.let { calculateAgeFromUtcDob(it) }
                        Text(
                            text = when {
                                isRestoreMode -> "Paste JSON or load a backup file"
                                dobMillis != null -> "DOB: ${formatDobUtc(dobMillis!!)}${if (age != null) " • $age yrs" else ""}"
                                else -> "Manage profile, backup & restore"
                            },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(
                    onClick = {
                        if (isRestoreMode) {
                            isRestoreMode = false
                            statusMessage = null
                        } else {
                            onDismiss()
                        }
                    }
                ) {
                    Icon(
                        imageVector = if (isRestoreMode) Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.Close,
                        contentDescription = if (isRestoreMode) "Back to profile" else "Close profile menu"
                    )
                }
            }

            AnimatedVisibility(visible = statusMessage != null) {
                statusMessage?.let { message ->
                    val accent = if (isErrorStatus) AlertOOS else Color(0xFF1B8E4B)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = accent.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (isErrorStatus) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = message,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                color = if (isErrorStatus) AlertOOS else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            if (!isRestoreMode) {
                // Personal Details Section
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "PROFILE DETAILS",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            color = MaterialTheme.colorScheme.primary
                        )

                        OutlinedTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it },
                            label = { Text("Full Name") },
                            placeholder = { Text("Enter your name") },
                            leadingIcon = { Icon(Icons.Rounded.Badge, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("profile_name_input")
                        )

                        Box(modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = dobMillis?.let { formatDobUtc(it) } ?: "",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Date of Birth") },
                                placeholder = { Text("Tap to select date") },
                                leadingIcon = { Icon(Icons.Rounded.Cake, contentDescription = null) },
                                trailingIcon = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (dobMillis != null) {
                                            IconButton(onClick = { dobMillis = null }) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Clear,
                                                    contentDescription = "Clear date of birth",
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                        IconButton(onClick = { showDobPicker = true }) {
                                            Icon(
                                                imageVector = Icons.Rounded.CalendarMonth,
                                                contentDescription = "Pick date of birth"
                                            )
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("profile_dob_field")
                            )
                            // Transparent click target over the text portion so tapping anywhere opens DatePicker
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .padding(end = if (dobMillis != null) 96.dp else 48.dp)
                                    .clickable { showDobPicker = true }
                            )
                        }

                        val hasChanges = nameInput.trim() != userProfile.name || dobMillis != userProfile.dobMillis
                        Button(
                            onClick = {
                                onSaveProfile(nameInput, dobMillis)
                                isErrorStatus = false
                                statusMessage = "Profile saved!"
                                Toast.makeText(context, "Profile updated!", Toast.LENGTH_SHORT).show()
                            },
                            enabled = hasChanges || (nameInput.isNotBlank() && userProfile.name.isBlank()),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("save_profile_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Save Profile", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Backup & Restore Section
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Backup,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "BACKUP & RESTORE",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Text(
                            text = "Saves your profile, items, purchases, brands, ratings, and consumption history locally as JSON.",
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        isWorking = true
                                        statusMessage = null
                                        try {
                                            // Compact JSON reduces clipboard size and avoids keyboard paste truncation
                                            val json = onExportBackupJson(false)
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            clipboard.setPrimaryClip(ClipData.newPlainText("PantryBurn Backup", json))
                                            isErrorStatus = false
                                            statusMessage = "Copied compact JSON backup (${json.length} chars) to clipboard!"
                                            Toast.makeText(context, "JSON backup copied to clipboard!", Toast.LENGTH_SHORT).show()
                                        } catch (e: Exception) {
                                            isErrorStatus = true
                                            statusMessage = "Backup failed: ${e.message ?: "unknown error"}"
                                        } finally {
                                            isWorking = false
                                        }
                                    }
                                },
                                enabled = !isWorking,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("profile_backup_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Backup", maxLines = 1)
                            }

                            OutlinedButton(
                                onClick = {
                                    statusMessage = null
                                    isRestoreMode = true
                                },
                                enabled = !isWorking,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("profile_restore_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Restore", maxLines = 1)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TextButton(
                                onClick = {
                                    val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                                    saveBackupFileLauncher.launch("pantryburn_backup_$stamp.json")
                                },
                                enabled = !isWorking,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("profile_export_file_button")
                            ) {
                                Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save File", fontSize = 12.sp, maxLines = 1)
                            }

                            TextButton(
                                onClick = {
                                    openBackupFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                },
                                enabled = !isWorking,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("profile_import_file_button")
                            ) {
                                Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Load File", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
            } else {
                // Restore JSON Mode
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clipText = clipboard.primaryClip
                                ?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)
                                ?.coerceToText(context)
                                ?.toString()
                                .orEmpty()
                            if (clipText.isBlank()) {
                                isErrorStatus = true
                                statusMessage = "Clipboard is empty. Copy a PantryBurn backup JSON first."
                            } else {
                                restoreText = clipText
                                isErrorStatus = false
                                statusMessage = "Pasted ${clipText.length} chars from clipboard."
                            }
                        },
                        enabled = !isWorking,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("restore_paste_clipboard_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Paste Clipboard", fontSize = 12.sp, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = {
                            openBackupFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        },
                        enabled = !isWorking,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pick JSON File", fontSize = 12.sp, maxLines = 1)
                    }
                }

                OutlinedTextField(
                    value = restoreText,
                    onValueChange = {
                        restoreText = it
                        statusMessage = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .testTag("restore_json_input"),
                    placeholder = { Text("Paste PantryBurn JSON backup here...", fontSize = 12.sp) },
                    textStyle = LocalTextStyle.current.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    ),
                    shape = RoundedCornerShape(12.dp),
                    maxLines = 10
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { replaceExisting = !replaceExisting }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Replace existing data",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Prevents duplicate items when restoring a backup.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = replaceExisting,
                            onCheckedChange = { replaceExisting = it }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            isRestoreMode = false
                            statusMessage = null
                        },
                        enabled = !isWorking,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Back")
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                isWorking = true
                                statusMessage = null
                                when (val result = onImportBackupJson(restoreText, replaceExisting)) {
                                    is BackupRestoreResult.Success -> {
                                        val msg = "Restored ${result.itemsCount} items, ${result.purchasesCount} purchases, ${result.logsCount} logs" +
                                            if (result.profileRestored) " & profile!" else "!"
                                        isErrorStatus = false
                                        statusMessage = msg
                                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                        isRestoreMode = false
                                        restoreText = ""
                                    }
                                    is BackupRestoreResult.Error -> {
                                        isErrorStatus = true
                                        statusMessage = result.message
                                    }
                                }
                                isWorking = false
                            }
                        },
                        enabled = restoreText.isNotBlank() && !isWorking,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("confirm_restore_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isWorking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Restoring...")
                        } else {
                            Icon(Icons.Rounded.DownloadDone, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Restore Now")
                        }
                    }
                }
            }
        }
    }
}
