package com.slereader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slereader.core.model.CardType
import com.slereader.core.protocol.toHexString
import com.slereader.core.storage.TagDumpFormat
import com.slereader.ui.state.DumpApplyScope
import com.slereader.ui.state.SleAppState
import com.slereader.ui.theme.LocalSleColors

@Composable
internal fun SleAppDialogs(state: SleAppState) {
    val colors = LocalSleColors.current

    if (state.showProtectConfirmDialog) {
        AlertDialog(
            onDismissRequest = state::cancelProtectBits,
            title = { Text(state.tr("msg.confirm_protection"), fontWeight = FontWeight.Bold) },
            text = { Text(state.tr("msg.confirm_protection_text")) },
            confirmButton = {
                SleButton(text = state.trOr("dialog.yes", "Yes"), onClick = state::confirmProtectBits)
            },
            dismissButton = {
                SleButton(text = state.trOr("dialog.no", "No"), onClick = state::cancelProtectBits)
            },
        )
    }

    if (state.showChangePscConfirmDialog) {
        AlertDialog(
            onDismissRequest = state::cancelChangePsc,
            title = { Text(state.tr("btn.change_psc"), fontWeight = FontWeight.Bold) },
            text = {
                val newHex = state.pendingNewPsc?.toHexString(" ") ?: ""
                Text("${state.tr("msg.confirm_change_psc")}\n\nPIN: $newHex")
            },
            confirmButton = {
                SleButton(text = state.tr("dialog.ok"), onClick = state::confirmChangePsc)
            },
            dismissButton = {
                SleButton(text = state.tr("dialog.cancel"), onClick = state::cancelChangePsc)
            },
        )
    }

    if (state.showWriteConfirmDialog) {
        var backupFormatMenu by remember { mutableStateOf(false) }
        val dirtyCount = state.dirtyIndices.size
        val changeLines = state.dirtyChangeLines()
        val cardName = state.sessionState.snapshot?.cardType?.displayName ?: "-"
        AlertDialog(
            onDismissRequest = state::cancelWriteChanges,
            title = {
                Text(
                    text = state.trOr("msg.confirm_write_title", "Confirm Write Changes"),
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = state.trOr(
                            "msg.confirm_write_body",
                            "You are about to write your pending edits directly to the card memory.",
                        ),
                    )
                    Text(
                        text = "Card: $cardName ($dirtyCount byte(s))",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 160.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = changeLines.joinToString("\n"),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                        )
                    }
                    Text(
                        text = state.trOr(
                            "msg.confirm_write_dump_hint",
                            "Tip: Save a pre-modification backup dump of the current card memory before writing so you can restore it if needed.",
                        ),
                        fontSize = 13.sp,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SleButton(
                            text = state.trOr("btn.dump_pre_write", "Save Pre-Write Backup (.bin)"),
                            onClick = { state.dumpPreWriteBackup(TagDumpFormat.BIN) },
                        )
                        Box {
                            SleButton(
                                text = "${state.trOr("btn.other", "Other")} ▼",
                                onClick = { backupFormatMenu = !backupFormatMenu },
                            )
                            DropdownMenu(
                                expanded = backupFormatMenu,
                                onDismissRequest = { backupFormatMenu = false },
                                containerColor = colors.buttonBg,
                            ) {
                                TagDumpFormat.entries.forEach { fmt ->
                                    DropdownMenuItem(
                                        text = { Text(fmt.label, color = colors.textPrimary) },
                                        onClick = {
                                            backupFormatMenu = false
                                            state.dumpPreWriteBackup(fmt)
                                        },
                                    )
                                }
                            }
                        }
                    }
                    state.preWriteBackupSavedPath?.let { savedPath ->
                        Text(
                            text = "${state.trOr("msg.backup_saved", "Pre-write backup saved")}: $savedPath",
                            color = colors.pscOkGreen,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            },
            confirmButton = {
                SleButton(
                    text = state.trOr("btn.confirm_write", "Write to Card"),
                    onClick = state::confirmWriteChanges,
                )
            },
            dismissButton = {
                SleButton(
                    text = state.tr("dialog.cancel"),
                    onClick = state::cancelWriteChanges,
                )
            },
        )
    }

    state.pendingWriteFromFilePlan?.let { plan ->
        var backupFormatMenu by remember { mutableStateOf(false) }
        val is2Wire = state.sessionState.snapshot?.cardType?.is2WireFamily == true
        AlertDialog(
            onDismissRequest = state::cancelWriteFromFile,
            title = {
                Text(
                    text = state.trOr("title.write_from_file", "Write from File"),
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${state.trOr("label.source_file", "Source file")}: ${plan.sourceFileName} (${plan.previewMemory.size} B)",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                    )
                    if (is2Wire) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = state.trOr("label.write_scope", "Write scope"),
                                fontSize = 12.5.sp,
                                color = colors.textPrimary.copy(alpha = 0.75f),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SleButton(
                                    text = state.trOr("scope.all_writable", "All writable"),
                                    enabled = state.writeFromFileScope != DumpApplyScope.ALL_WRITABLE,
                                    onClick = { state.updateWriteFromFileScope(DumpApplyScope.ALL_WRITABLE) },
                                )
                                SleButton(
                                    text = state.trOr("scope.data_only", "Data only (0x20–0xFF)"),
                                    enabled = state.writeFromFileScope != DumpApplyScope.DATA_AREA_ONLY,
                                    onClick = { state.updateWriteFromFileScope(DumpApplyScope.DATA_AREA_ONLY) },
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.inputBg, RoundedCornerShape(6.dp))
                            .border(1.dp, colors.paneBorder, RoundedCornerShape(6.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "${state.trOr("label.bytes_to_write", "Bytes to write")}: ${plan.writeCount}" +
                                if (plan.writeRangesSummary.isNotEmpty()) " [${plan.writeRangesSummary}]" else "",
                            color = colors.pscOkGreen,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${state.trOr("label.bytes_skipped", "Skipped (locked / excluded)")}: ${plan.skippedCount}" +
                                if (plan.skippedRangesSummary.isNotEmpty()) " [${plan.skippedRangesSummary}]" else "",
                            color = if (plan.skippedCount > 0) colors.pendingAmber else colors.textPrimary.copy(alpha = 0.75f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                        )
                        Text(
                            text = "${state.trOr("label.bytes_identical", "Already identical")}: ${plan.identicalCount}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SleButton(
                            text = state.trOr("btn.dump_pre_write", "Save Pre-Write Backup (.bin)"),
                            onClick = { state.dumpPreWriteBackup(TagDumpFormat.BIN) },
                        )
                        Box {
                            SleButton(
                                text = "${state.trOr("btn.other", "Other")} ▼",
                                onClick = { backupFormatMenu = !backupFormatMenu },
                            )
                            DropdownMenu(
                                expanded = backupFormatMenu,
                                onDismissRequest = { backupFormatMenu = false },
                                containerColor = colors.buttonBg,
                            ) {
                                TagDumpFormat.entries.forEach { fmt ->
                                    DropdownMenuItem(
                                        text = { Text(fmt.label, color = colors.textPrimary) },
                                        onClick = {
                                            backupFormatMenu = false
                                            state.dumpPreWriteBackup(fmt)
                                        },
                                    )
                                }
                            }
                        }
                    }
                    state.preWriteBackupSavedPath?.let { savedPath ->
                        Text(
                            text = "${state.trOr("msg.backup_saved", "Pre-write backup saved")}: $savedPath",
                            color = colors.pscOkGreen,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SleButton(
                        text = state.trOr("btn.stage_in_editor", "Stage in Grid"),
                        enabled = plan.writeCount > 0,
                        onClick = state::stageWriteFromFileToEditor,
                    )
                    SleButton(
                        text = state.trOr("btn.confirm_write", "Write to Card"),
                        enabled = plan.writeCount > 0,
                        onClick = state::confirmWriteFromFile,
                    )
                }
            },
            dismissButton = {
                SleButton(
                    text = state.tr("dialog.cancel"),
                    onClick = state::cancelWriteFromFile,
                )
            },
        )
    }

    if (state.lastAttemptConfirmStep == 1) {
        val pinHex = state.pendingLastAttemptPsc?.toHexString(" ") ?: ""
        AlertDialog(
            onDismissRequest = state::cancelLastAttemptConfirmation,
            title = {
                Text(
                    text = state.trOr("msg.last_attempt_step1_title", "WARNING: Last Attempt Remaining (1 Left)"),
                    color = colors.protectedRed,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    lineHeight = 21.sp,
                )
            },
            text = {
                Text(
                    text = "${state.trOr("msg.last_attempt_step1_body", "Only 1 PIN attempt remains. Entering an incorrect PIN will permanently and irreversibly lock the card. If possible, reset the error counter using the original reader before proceeding.")}\n\n" +
                        "${state.tr("label.psc")}: $pinHex",
                )
            },
            confirmButton = {
                SleButton(
                    text = state.trOr("btn.proceed_step1", "Proceed (1/2)"),
                    onClick = state::confirmLastAttemptStep1,
                )
            },
            dismissButton = {
                SleButton(
                    text = state.tr("dialog.cancel"),
                    onClick = state::cancelLastAttemptConfirmation,
                )
            },
        )
    }

    if (state.lastAttemptConfirmStep == 2) {
        val pinHex = state.pendingLastAttemptPsc?.toHexString(" ") ?: ""
        var acknowledged by remember(state.lastAttemptConfirmStep, pinHex) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = state::cancelLastAttemptConfirmation,
            title = {
                Text(
                    text = state.trOr("msg.last_attempt_step2_title", "Final Confirmation (2/2) — Last Attempt"),
                    color = colors.protectedRed,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    lineHeight = 21.sp,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${state.trOr("msg.last_attempt_step2_body", "Final warning before sending VERIFY: an incorrect PIN will permanently lock this card.")}\n\n${state.tr("label.psc")}: [$pinHex]",
                        color = colors.protectedRed,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { acknowledged = !acknowledged },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(
                            checked = acknowledged,
                            onCheckedChange = { acknowledged = it },
                        )
                        Text(
                            text = state.trOr(
                                "msg.last_attempt_ack",
                                "I understand that with 1 attempt remaining, an incorrect PIN will permanently lock the card.",
                            ),
                            fontSize = 14.sp,
                        )
                    }
                }
            },
            confirmButton = {
                SleButton(
                    text = state.trOr("btn.send_pin_step2", "Send PIN (2/2)"),
                    enabled = acknowledged,
                    onClick = state::confirmLastAttemptStep2,
                )
            },
            dismissButton = {
                SleButton(
                    text = state.tr("dialog.cancel"),
                    onClick = state::cancelLastAttemptConfirmation,
                )
            },
        )
    }

    if (state.showMasterPasswordDialog) {
        var password by remember(state.showMasterPasswordDialog, state.masterPasswordDialogIsSetup) { mutableStateOf("") }
        var confirmPassword by remember(state.showMasterPasswordDialog, state.masterPasswordDialogIsSetup) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = state::dismissMasterPasswordDialog,
            title = {
                Text(
                    text = if (state.masterPasswordDialogIsSetup) {
                        state.trOr("btn.setup_vault", "Imposta password master")
                    } else {
                        state.trOr("btn.unlock_vault", "Sblocca archivio")
                    },
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = state.trOr("label.vault_protected_hint", "Archivio protetto da password master."),
                        fontSize = 13.sp,
                    )
                    SleCompactInput(
                        value = password,
                        onValueChange = { password = it },
                        placeholder = state.trOr("label.master_password", "Password master"),
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (state.masterPasswordDialogIsSetup) {
                        SleCompactInput(
                            value = confirmPassword,
                            onValueChange = { confirmPassword = it },
                            placeholder = state.trOr("label.confirm_master_password", "Conferma password master"),
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    state.masterPasswordError?.let { err ->
                        Text(text = err, color = colors.protectedRed, fontSize = 12.5.sp)
                    }
                }
            },
            confirmButton = {
                SleButton(
                    text = state.tr("dialog.ok"),
                    onClick = {
                        state.submitMasterPassword(
                            password = password,
                            confirmPassword = if (state.masterPasswordDialogIsSetup) confirmPassword else null,
                        )
                    },
                )
            },
            dismissButton = {
                SleButton(
                    text = state.tr("dialog.cancel"),
                    onClick = state::dismissMasterPasswordDialog,
                )
            },
        )
    }

    if (state.showAddPinDialog) {
        var label by remember(state.showAddPinDialog) { mutableStateOf(state.addPinInitialLabel) }
        var selectedType by remember(state.showAddPinDialog) { mutableStateOf(state.addPinInitialCardType) }
        var pscHex by remember(state.showAddPinDialog) { mutableStateOf(state.addPinInitialPscHex) }
        AlertDialog(
            onDismissRequest = state::dismissAddPinDialog,
            title = {
                Text(
                    text = if (state.editingPinId != null) {
                        state.trOr("btn.edit_pin", "Edit Password")
                    } else {
                        state.trOr("btn.add_pin", "+ Add Password")
                    },
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(text = state.trOr("label.pin_name", "Name / Label"), fontSize = 12.5.sp)
                    SleCompactInput(
                        value = label,
                        onValueChange = { label = it },
                        placeholder = "e.g. Client 000142",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(text = state.trOr("label.chip", "Chip"), fontSize = 12.5.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(CardType.SLE4442, CardType.SLE5542, CardType.SLE4428, CardType.SLE5528).forEach { chip ->
                            SleButton(
                                text = chip.displayName,
                                onClick = {
                                    selectedType = chip
                                    if (chip.pscLengthBytes == 2 && pscHex.trim().split(Regex("\\s+")).size > 2) {
                                        pscHex = "FF FF"
                                    } else if (chip.pscLengthBytes == 3 && pscHex.trim().split(Regex("\\s+")).size < 3) {
                                        pscHex = "FF FF FF"
                                    }
                                },
                                enabled = selectedType != chip,
                            )
                        }
                    }
                    Text(text = state.trOr("label.password_hex", "Password"), fontSize = 12.5.sp)
                    SleCompactInput(
                        value = pscHex,
                        onValueChange = { raw ->
                            val filtered = raw.uppercase().filter { it in '0'..'9' || it in 'A'..'F' || it == ' ' }
                            if (filtered.length <= 12) pscHex = filtered
                        },
                        placeholder = if (selectedType.pscLengthBytes == 2) "FF FF" else "FF FF FF",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                SleButton(
                    text = state.tr("dialog.ok"),
                    enabled = label.isNotBlank(),
                    onClick = { state.saveNewPin(label, selectedType, pscHex) },
                )
            },
            dismissButton = {
                SleButton(
                    text = state.tr("dialog.cancel"),
                    onClick = state::dismissAddPinDialog,
                )
            },
        )
    }

    if (state.deletePinConfirmStep == 1 && state.pendingDeletePin != null) {
        val target = state.pendingDeletePin!!
        AlertDialog(
            onDismissRequest = state::cancelDeleteSavedPin,
            title = {
                Text(
                    text = state.trOr("title.delete_password_step1", "Delete Saved Password (1/2)"),
                    color = colors.protectedRed,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
            },
            text = {
                Text(
                    text = state.trOr(
                        "msg.delete_password_step1",
                        "Are you sure you want to delete \"%s\" (%s)?",
                    ).replaceFirst("%s", target.label).replaceFirst("%s", target.cardType.displayName),
                    fontSize = 13.5.sp,
                )
            },
            confirmButton = {
                SleButton(
                    text = state.trOr("btn.proceed_step1", "Proceed (1/2)"),
                    onClick = state::confirmDeletePinStep1,
                )
            },
            dismissButton = {
                SleButton(
                    text = state.tr("dialog.cancel"),
                    onClick = state::cancelDeleteSavedPin,
                )
            },
        )
    }

    if (state.deletePinConfirmStep == 2 && state.pendingDeletePin != null) {
        val target = state.pendingDeletePin!!
        AlertDialog(
            onDismissRequest = state::cancelDeleteSavedPin,
            title = {
                Text(
                    text = state.trOr("title.delete_password_step2", "Final Confirmation (2/2)"),
                    color = colors.protectedRed,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
            },
            text = {
                Text(
                    text = state.trOr(
                        "msg.delete_password_step2",
                        "This will permanently remove \"%s\" from your saved passwords. Continue?",
                    ).replaceFirst("%s", target.label),
                    color = colors.protectedRed,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                )
            },
            confirmButton = {
                SleButton(
                    text = state.trOr("btn.confirm_delete_step2", "Delete (2/2)"),
                    onClick = state::confirmDeletePinStep2,
                )
            },
            dismissButton = {
                SleButton(
                    text = state.tr("dialog.cancel"),
                    onClick = state::cancelDeleteSavedPin,
                )
            },
        )
    }

    if (state.showUpdateDialog && state.availableUpdate != null) {
        val upd = state.availableUpdate!!
        val downloadedPath = state.downloadedUpdatePath
        AlertDialog(
            onDismissRequest = state::dismissUpdateDialog,
            title = {
                Text(
                    text = "${state.trOr("title.update_available", "Update Available")} — v${upd.latestVersion}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.5.sp,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = state.trOr(
                            "msg.update_available_body",
                            "A new version of Editsle is available (current: v%s → latest: v%s).",
                        ).replaceFirst("%s", upd.currentVersion).replaceFirst("%s", upd.latestVersion),
                        fontSize = 13.5.sp,
                    )
                    if (upd.assetName != null) {
                        val sizeMb = if (upd.assetSizeBytes > 0L) {
                            val tenths = (upd.assetSizeBytes * 10 / (1024 * 1024))
                            " (${tenths / 10}.${tenths % 10} MB)"
                        } else {
                            ""
                        }
                        Text(
                            text = "${upd.assetName}$sizeMb",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (upd.releaseNotes.isNotBlank()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 140.dp)
                                .background(colors.inputBg, RoundedCornerShape(6.dp))
                                .border(1.dp, colors.paneBorder, RoundedCornerShape(6.dp))
                                .padding(8.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Text(
                                text = upd.releaseNotes,
                                fontSize = 12.sp,
                            )
                        }
                    }
                    if (state.isDownloadingUpdate) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "${state.trOr("msg.downloading_update", "Downloading update...")} ${(state.updateDownloadProgress * 100).toInt()}%",
                                fontSize = 12.5.sp,
                            )
                            LinearProgressIndicator(
                                progress = { state.updateDownloadProgress },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    if (downloadedPath != null) {
                        Text(
                            text = "${state.trOr("msg.update_downloaded", "Update downloaded")}: $downloadedPath",
                            color = colors.pscOkGreen,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    state.updateDownloadError?.let { err ->
                        Text(
                            text = err,
                            color = colors.protectedRed,
                            fontSize = 12.5.sp,
                        )
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (downloadedPath != null) {
                        SleButton(
                            text = state.trOr("btn.open_folder", "Open Folder"),
                            onClick = state::openDownloadedUpdateFile,
                        )
                    } else {
                        SleButton(
                            text = state.trOr("btn.download_update", "Download"),
                            enabled = !state.isDownloadingUpdate,
                            onClick = state::downloadAvailableUpdate,
                        )
                    }
                    SleButton(
                        text = state.trOr("btn.open_release_page", "GitHub"),
                        onClick = { state.openUrl(upd.releasePageUrl) },
                    )
                }
            },
            dismissButton = {
                SleButton(
                    text = state.trOr("btn.later", "Later"),
                    enabled = !state.isDownloadingUpdate,
                    onClick = state::dismissUpdateDialog,
                )
            },
        )
    }

    state.alertDialogMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = state::dismissAlert,
            title = { Text(state.alertDialogTitle ?: state.tr("msg.error"), fontWeight = FontWeight.Bold) },
            text = { Text(msg) },
            confirmButton = {
                SleButton(text = state.tr("dialog.ok"), onClick = state::dismissAlert)
            },
        )
    }
}
