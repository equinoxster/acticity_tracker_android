package fi.okko.training_calculator.ui.common

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager

/** Search text is transient; only choosing a result changes the caller's selected move. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> SearchableMovePicker(
    label: String,
    options: List<T>,
    selected: T?,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = "Type to search moves",
    enabled: Boolean = options.isNotEmpty()
) {
    val selectedLabel = selected?.let(optionLabel).orEmpty()
    var query by remember(selectedLabel) { mutableStateOf<String?>(null) }
    var expanded by remember(selectedLabel) { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val matches = options.filter { optionLabel(it).contains(query.orEmpty().trim(), ignoreCase = true) }

    fun dismiss() {
        expanded = false
        query = null
        focusManager.clearFocus()
    }

    ExposedDropdownMenuBox(
        expanded = expanded && enabled,
        onExpandedChange = {
            if (enabled) {
                if (it) {
                    query = ""
                    expanded = true
                } else dismiss()
            }
        }
    ) {
        OutlinedTextField(
            value = query ?: selectedLabel,
            onValueChange = { query = it; expanded = true },
            label = { Text(label) },
            placeholder = placeholder?.let { { Text(it) } },
            singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            enabled = enabled,
            modifier = modifier.fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, enabled = enabled)
                .onFocusChanged {
                    if (it.isFocused && enabled) {
                        query = ""
                    } else if (!it.isFocused) {
                        query = null
                        expanded = false
                    }
                }
        )
        ExposedDropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { dismiss() }
        ) {
            if (matches.isEmpty()) {
                DropdownMenuItem(text = { Text("No matching moves") }, onClick = {}, enabled = false)
            }
            matches.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    onClick = {
                        dismiss()
                        onSelect(option)
                    }
                )
            }
        }
    }
}
