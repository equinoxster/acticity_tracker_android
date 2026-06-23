package fi.okko.training_calculator.regime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MenuAnchorType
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import fi.okko.training_calculator.data.RegimeSlotKind

@Composable
fun RegimeCreateScreen(
    uiState: RegimeUiState,
    onNameChanged: (String) -> Unit,
    onTotalLoopsChanged: (String) -> Unit,
    onLoopGapChanged: (String) -> Unit,
    onAddSlot: () -> Unit,
    onRemoveSlot: (Int) -> Unit,
    onMoveSlotUp: (Int) -> Unit,
    onMoveSlotDown: (Int) -> Unit,
    onSlotKindChanged: (Int, RegimeSlotKind) -> Unit,
    onSlotTemplateChanged: (Int, Long) -> Unit,
    onSlotGapChanged: (Int, String) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    onConfirmOverwrite: () -> Unit,
    onDismissOverwrite: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = if (uiState.editingRegimeTemplateId == null) "New regime" else "Edit regime",
            style = androidx.compose.material3.MaterialTheme.typography.titleLarge
        )

        OutlinedTextField(
            value = uiState.editorName,
            onValueChange = onNameChanged,
            label = { Text("Regime name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = uiState.editorTotalLoops,
                onValueChange = onTotalLoopsChanged,
                label = { Text("Loops") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = uiState.editorLoopGapDays,
                onValueChange = onLoopGapChanged,
                label = { Text("Days between loops") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
        }

        Text("Workouts", fontWeight = FontWeight.SemiBold)

        uiState.editorSlots.forEachIndexed { index, slot ->
            RegimeSlotEditorRow(
                index = index,
                slotCount = uiState.editorSlots.size,
                slot = slot,
                strengthTemplates = uiState.strengthTemplates.map { it.id to it.name },
                hiitTemplates = uiState.hiitTemplates.map { it.id to it.name },
                onKindChanged = { onSlotKindChanged(index, it) },
                onTemplateChanged = { onSlotTemplateChanged(index, it) },
                onGapChanged = { onSlotGapChanged(index, it) },
                onMoveUp = { onMoveSlotUp(index) },
                onMoveDown = { onMoveSlotDown(index) },
                onRemove = { onRemoveSlot(index) }
            )
        }

        OutlinedButton(onClick = onAddSlot, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Add workout")
        }

        Spacer(Modifier.height(4.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("Cancel") }
            Button(
                onClick = onSave,
                enabled = uiState.editorName.isNotBlank() && uiState.editorSlots.isNotEmpty(),
                modifier = Modifier.weight(1f)
            ) { Text("Save") }
        }

        Spacer(Modifier.height(24.dp))
    }

    uiState.pendingOverwriteName?.let { name ->
        AlertDialog(
            onDismissRequest = onDismissOverwrite,
            title = { Text("Overwrite regime?") },
            text = { Text("A regime named \"$name\" already exists. Overwrite it?") },
            confirmButton = { TextButton(onClick = onConfirmOverwrite) { Text("Overwrite") } },
            dismissButton = { TextButton(onClick = onDismissOverwrite) { Text("Cancel") } }
        )
    }
}

@Composable
private fun RegimeSlotEditorRow(
    index: Int,
    slotCount: Int,
    slot: RegimeSlotDraft,
    strengthTemplates: List<Pair<Long, String>>,
    hiitTemplates: List<Pair<Long, String>>,
    onKindChanged: (RegimeSlotKind) -> Unit,
    onTemplateChanged: (Long) -> Unit,
    onGapChanged: (String) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Workout ${index + 1}", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = onMoveUp, enabled = index > 0) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up")
                }
                IconButton(onClick = onMoveDown, enabled = index < slotCount - 1) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move down")
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove")
                }
            }

            val kinds = listOf(RegimeSlotKind.STRENGTH to "Strength", RegimeSlotKind.HIIT to "HIIT")
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                kinds.forEachIndexed { i, (kind, label) ->
                    SegmentedButton(
                        selected = slot.kind == kind,
                        onClick = { onKindChanged(kind) },
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = kinds.size)
                    ) { Text(label) }
                }
            }

            val templates = if (slot.kind == RegimeSlotKind.HIIT) hiitTemplates else strengthTemplates
            RegimeTemplatePicker(
                templates = templates,
                selectedTemplateId = slot.templateId,
                onSelect = onTemplateChanged
            )

            if (index == 0) {
                OutlinedTextField(
                    value = "0",
                    onValueChange = {},
                    enabled = false,
                    readOnly = true,
                    label = { Text("Starts on the regime start day") },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                OutlinedTextField(
                    value = slot.gapDays,
                    onValueChange = onGapChanged,
                    label = { Text("Days after previous workout") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RegimeTemplatePicker(
    templates: List<Pair<Long, String>>,
    selectedTemplateId: Long?,
    onSelect: (Long) -> Unit
) {
    val selectedName = templates.firstOrNull { it.first == selectedTemplateId }?.second ?: ""
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (templates.isNotEmpty()) expanded = it }
    ) {
        OutlinedTextField(
            value = selectedName,
            onValueChange = {},
            readOnly = true,
            label = { Text("Template") },
            placeholder = { Text(if (templates.isEmpty()) "No templates yet" else "Select template") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            enabled = templates.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = templates.isNotEmpty())
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            templates.forEach { (id, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        expanded = false
                        onSelect(id)
                    }
                )
            }
        }
    }
}
