package fi.okko.training_calculator.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import fi.okko.training_calculator.BuildConfig
import fi.okko.training_calculator.heartrate.HeartRateMonitorState
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    heartRateState: HeartRateMonitorState,
    onExportBackup: (android.net.Uri) -> Unit,
    onImportBackup: (android.net.Uri) -> Unit,
    onSmbUsernameChanged: (String) -> Unit,
    onSmbHostChanged: (String) -> Unit,
    onSmbFolderNameChanged: (String) -> Unit,
    onSmbPasswordChanged: (String) -> Unit,
    onSyncToNetwork: () -> Unit,
    onImportDataFromSmbSync: () -> Unit,
    onSelectSmbImportOption: (String) -> Unit,
    onDismissSmbImportPicker: () -> Unit,
    onConfirmSmbImport: () -> Unit,
    onDismissSmbImportConfirmation: () -> Unit,
    onResetSyncCredentials: () -> Unit,
    onDeleteLocalData: () -> Unit,
    onRetrySync: () -> Unit,
    onInsertDefaultMoves: () -> Unit,
    // REST API
    onRestApiUrlChanged: (String) -> Unit,
    onUsernameInput: (String) -> Unit,
    onPasswordInput: (String) -> Unit,
    onLogin: () -> Unit,
    onReloginVisibleChanged: (Boolean) -> Unit,
    onRequestLogout: () -> Unit,
    onConfirmLogout: () -> Unit,
    onDismissLogout: () -> Unit,
    onSyncNow: () -> Unit,
    onWeightUnitChanged: (Boolean) -> Unit,
    onHeightUnitChanged: (Boolean) -> Unit,
    // Heart-rate monitor
    onScanHeartRateDevices: () -> Unit,
    onConnectHeartRateDevice: (String) -> Unit,
    onPairHeartRateDevice: (String) -> Unit,
    onConnectHeartRate: () -> Unit,
    onDisconnectHeartRate: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showDeleteConfirmation by remember { mutableStateOf(false) }
    var showResetSyncConfirmation by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/xml")
    ) { uri ->
        if (uri != null) {
            onExportBackup(uri)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportBackup(uri)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Settings", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Version ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Units", style = MaterialTheme.typography.titleSmall)
                Text("Body weight is shown and entered in this unit.")
                SingleChoiceSegmentedButtonRow {
                    SegmentedButton(
                        selected = uiState.useKg,
                        onClick = { onWeightUnitChanged(true) },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                    ) { Text("kg") }
                    SegmentedButton(
                        selected = !uiState.useKg,
                        onClick = { onWeightUnitChanged(false) },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                    ) { Text("lb") }
                }
                Text("Height is shown and entered in this unit.")
                SingleChoiceSegmentedButtonRow {
                    SegmentedButton(
                        selected = uiState.useCm,
                        onClick = { onHeightUnitChanged(true) },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                    ) { Text("cm") }
                    SegmentedButton(
                        selected = !uiState.useCm,
                        onClick = { onHeightUnitChanged(false) },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                    ) { Text("ft/in") }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Backup and Restore", style = MaterialTheme.typography.titleSmall)
                Text("Import replaces all local workout data.")

                Button(onClick = { exportLauncher.launch("training_tracker_backup.xml") }, enabled = !uiState.isBusy) {
                    Text("Export XML File")
                }
                Button(onClick = { importLauncher.launch(arrayOf("text/xml", "application/xml", "*/*")) }, enabled = !uiState.isBusy) {
                    Text("Import XML (Replace Local Data)")
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Network Sync", style = MaterialTheme.typography.titleSmall)
                Text("Target SMB folder: ${uiState.syncTargetUrl}")

                OutlinedTextField(
                    value = uiState.smbUsername,
                    onValueChange = onSmbUsernameChanged,
                    label = { Text("SMB username") },
                    singleLine = true,
                    isError = uiState.smbUsernameError != null,
                    modifier = Modifier.fillMaxWidth()
                )

                if (uiState.smbUsernameError != null) {
                    Text(
                        text = uiState.smbUsernameError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                OutlinedTextField(
                    value = uiState.smbHost,
                    onValueChange = onSmbHostChanged,
                    label = { Text("SMB host") },
                    singleLine = true,
                    isError = uiState.smbHostError != null,
                    modifier = Modifier.fillMaxWidth()
                )

                if (uiState.smbHostError != null) {
                    Text(
                        text = uiState.smbHostError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                OutlinedTextField(
                    value = uiState.smbFolderName,
                    onValueChange = onSmbFolderNameChanged,
                    label = { Text("SMB folder name") },
                    singleLine = true,
                    isError = uiState.smbFolderNameError != null,
                    modifier = Modifier.fillMaxWidth()
                )

                if (uiState.smbFolderNameError != null) {
                    Text(
                        text = uiState.smbFolderNameError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                OutlinedTextField(
                    value = uiState.smbPassword,
                    onValueChange = onSmbPasswordChanged,
                    label = { Text("SMB password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    isError = uiState.smbPasswordError != null,
                    modifier = Modifier.fillMaxWidth()
                )

                if (uiState.smbPasswordError != null) {
                    Text(
                        text = uiState.smbPasswordError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                Button(onClick = onSyncToNetwork, enabled = !uiState.isBusy) {
                    Text("Sync XML to SMB Folder")
                }

                Button(onClick = onImportDataFromSmbSync, enabled = !uiState.isBusy) {
                    Text("Import Data from SMB Sync")
                }

                Button(
                    onClick = { showResetSyncConfirmation = true },
                    enabled = !uiState.isBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                ) {
                    Text("Reset Sync Credentials")
                }

                val lastSyncAt = uiState.lastSuccessfulSyncAt
                if (lastSyncAt != null) {
                    val formatted = DateFormat.getDateTimeInstance().format(Date(lastSyncAt))
                    Text("Last successful sync: $formatted")
                }

                if (uiState.syncWarningMessage != null) {
                    Text(
                        text = uiState.syncWarningMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                if (uiState.showSyncRetry) {
                    Button(onClick = onRetrySync, enabled = !uiState.isBusy) {
                        Text("Retry Sync Now")
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Account", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Workouts sync to your account on the server; the same login works " +
                        "in the web app. You can change the server URL without logging out " +
                        "if the server IP changes. Logging out removes local data from this device.",
                    style = MaterialTheme.typography.bodySmall
                )

                OutlinedTextField(
                    value = uiState.restApiUrl,
                    onValueChange = onRestApiUrlChanged,
                    enabled = !uiState.isBusy,
                    label = { Text("Server URL (e.g. https://192.168.3.5:8443)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (uiState.loggedInUsername == null) {
                    OutlinedTextField(
                        value = uiState.usernameInput,
                        onValueChange = onUsernameInput,
                        label = { Text("Username") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text("Logged in as ${uiState.loggedInUsername}")
                }

                if (uiState.loggedInUsername == null || uiState.isReloggingIn) {
                    OutlinedTextField(
                        enabled = !uiState.isBusy,
                        value = uiState.passwordInput,
                        onValueChange = onPasswordInput,
                        label = { Text("Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onLogin, enabled = !uiState.isBusy) {
                            Text(if (uiState.isReloggingIn) "Log in again" else "Log in")
                        }
                        if (uiState.isReloggingIn) {
                            TextButton(
                                onClick = { onReloginVisibleChanged(false) },
                                enabled = !uiState.isBusy
                            ) { Text("Cancel") }
                        }
                    }
                } else {
                    val restSyncAt = uiState.lastSuccessfulRestSyncAt
                    Text(
                        if (restSyncAt != null) {
                            "Last sync: ${DateFormat.getDateTimeInstance().format(Date(restSyncAt))}"
                        } else {
                            "Never synced"
                        }
                    )

                    Button(onClick = onSyncNow, enabled = !uiState.isBusy) {
                        Text("Sync now")
                    }

                    OutlinedButton(
                        onClick = { onReloginVisibleChanged(true) },
                        enabled = !uiState.isBusy
                    ) { Text("Log in again") }

                    Button(
                        onClick = onRequestLogout,
                        enabled = !uiState.isBusy,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    ) {
                        Text("Log out")
                    }
                }

                if (uiState.showLogoutConfirm) {
                    AlertDialog(
                        onDismissRequest = onDismissLogout,
                        title = { Text("Log out?") },
                        text = {
                            Text(
                                "Logging out removes all workout data from this device. " +
                                    "Your data stays on the server and comes back when you log in again."
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = onConfirmLogout) { Text("Log out and wipe") }
                        },
                        dismissButton = {
                            TextButton(onClick = onDismissLogout) { Text("Cancel") }
                        }
                    )
                }
            }
        }

        HeartRateMonitorCard(
            state = heartRateState,
            onConnect = onConnectHeartRate,
            onScan = onScanHeartRateDevices,
            onPairDevice = onPairHeartRateDevice,
            onConnectDevice = onConnectHeartRateDevice,
            onDisconnect = onDisconnectHeartRate
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Default Moves", style = MaterialTheme.typography.titleSmall)

                Button(
                    onClick = onInsertDefaultMoves,
                    enabled = !uiState.isBusy && !uiState.hasMoves
                ) {
                    Text("Insert Default Moves")
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Danger Zone", style = MaterialTheme.typography.titleSmall)
                Text("Deletes all local workouts, moves, templates, and history.")

                Button(
                    onClick = { showDeleteConfirmation = true },
                    enabled = !uiState.isBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete Local Data")
                }
            }
        }

        if (uiState.isBusy) {
            CircularProgressIndicator()
        }

        if (uiState.statusMessage != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(uiState.statusMessage, style = MaterialTheme.typography.bodyMedium)
        }

        if (showDeleteConfirmation) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirmation = false },
                title = { Text("Delete local data?") },
                text = {
                    Text("This action cannot be undone. All local training data will be permanently removed.")
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showDeleteConfirmation = false
                            onDeleteLocalData()
                        },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("Delete")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirmation = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (uiState.showSmbImportPicker) {
            AlertDialog(
                onDismissRequest = onDismissSmbImportPicker,
                title = { Text("Select SMB backup") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (uiState.smbImportOptions.isEmpty()) {
                            Text("No SMB backup files found in the sync folder.")
                        } else {
                            uiState.smbImportOptions.forEach { option ->
                                TextButton(
                                    onClick = { onSelectSmbImportOption(option.fileName) },
                                    enabled = !uiState.isBusy,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(option.displayLabel)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = onDismissSmbImportPicker) {
                        Text("Cancel")
                    }
                },
                dismissButton = {}
            )
        }

        val selectedSmbImportLabel = uiState.selectedSmbImportOption?.displayLabel
        if (uiState.showSmbImportConfirmation && selectedSmbImportLabel != null) {
            AlertDialog(
                onDismissRequest = onDismissSmbImportConfirmation,
                title = { Text("Import selected SMB backup?") },
                text = {
                    Text(
                        "Import $selectedSmbImportLabel? This replaces all local workout data and cannot be undone."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = onConfirmSmbImport,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("Import")
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissSmbImportConfirmation) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showResetSyncConfirmation) {
            AlertDialog(
                onDismissRequest = { showResetSyncConfirmation = false },
                title = { Text("Reset sync credentials?") },
                text = {
                    Text("This clears the saved SMB username, host, folder name, and password from this device.")
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showResetSyncConfirmation = false
                            onResetSyncCredentials()
                        },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("Reset")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showResetSyncConfirmation = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

    }
}

@Composable
private fun HeartRateMonitorCard(
    state: HeartRateMonitorState,
    onConnect: () -> Unit,
    onScan: () -> Unit,
    onPairDevice: (String) -> Unit,
    onConnectDevice: (String) -> Unit,
    onDisconnect: () -> Unit
) {
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) onConnect()
    }
    var expanded by remember { mutableStateOf(state.isConnected || state.isConnecting || state.isScanning) }

    val statusSummary = when {
        !state.isBluetoothAvailable -> "Bluetooth not available"
        state.isConnected -> "Connected · ${state.deviceName ?: "monitor"}${state.currentHeartRateBpm?.let { " · $it bpm" } ?: ""}"
        state.isConnecting -> "Connecting…"
        state.isScanning -> "Scanning…"
        else -> "Disconnected"
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Heart-rate Monitor", style = MaterialTheme.typography.titleSmall)
                    Text(
                        statusSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (expanded) "Collapse" else "Expand"
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.statusMessage != null && !state.isConnected) {
                        Text(state.statusMessage, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    Text(
                        "Scan to discover nearby HR sensors. Pair a device first if it does not appear, then connect.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.isConnected || state.isConnecting || state.isScanning) {
                            OutlinedButton(onClick = onDisconnect) { Text("Disconnect") }
                        } else {
                            Button(
                                onClick = {
                                    if (hasHeartRatePermissions(context)) onConnect()
                                    else permissionLauncher.launch(heartRatePermissions())
                                }
                            ) {
                                Text("Quick connect")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                if (hasHeartRatePermissions(context)) onScan()
                                else permissionLauncher.launch(heartRatePermissions())
                            }
                        ) {
                            Text(if (state.isScanning) "Scanning…" else "Scan sensors")
                        }
                        OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }) {
                            Text("System BT")
                        }
                    }

                    if (state.discoveredDevices.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        state.discoveredDevices.forEach { device ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            device.name ?: "Unknown device",
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            device.address,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            if (device.isPaired) "Paired" else "Not paired",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (!device.isPaired) {
                                            OutlinedButton(onClick = { onPairDevice(device.address) }) {
                                                Text("Pair")
                                            }
                                        }
                                        val isConnectedDevice =
                                            state.isConnected && state.deviceAddress == device.address
                                        if (isConnectedDevice) {
                                            OutlinedButton(onClick = onDisconnect) { Text("Disconnect") }
                                        } else {
                                            Button(onClick = { onConnectDevice(device.address) }) {
                                                Text("Connect")
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun heartRatePermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

private fun hasHeartRatePermissions(context: android.content.Context): Boolean =
    heartRatePermissions().all { permission ->
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
