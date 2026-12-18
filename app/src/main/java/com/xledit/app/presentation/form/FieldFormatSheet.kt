package com.xledit.app.presentation.form

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.xledit.app.core.util.CellFormatter
import com.xledit.app.core.util.Colors
import com.xledit.app.core.util.DateSerial
import com.xledit.app.domain.model.Cell
import com.xledit.app.domain.model.ColumnFormat
import com.xledit.app.domain.model.FormatType
import com.xledit.app.presentation.components.ColorPickerRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FieldFormatSheet(
    colIndex: Int,
    columnName: String,
    sampleCell: Cell,
    currentFormat: ColumnFormat?,
    date1904: Boolean,
    onApply: (ColumnFormat?) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val initialType = currentFormat?.type?.let {
        if (it == FormatType.AUTO) FormatType.TEXT else it
    } ?: FormatType.TEXT

    var selectedType by remember(colIndex) { mutableStateOf(initialType) }
    var datePattern by remember(colIndex) {
        mutableStateOf(currentFormat?.datePattern ?: "dd-MMM-yy")
    }
    var thousandsSep by remember(colIndex) {
        mutableStateOf(currentFormat?.useThousandsSeparator ?: false)
    }
    var customPattern by remember(colIndex) {
        mutableStateOf(currentFormat?.customPattern.orEmpty())
    }
    var textColorArgb by remember(colIndex) {
        mutableStateOf(currentFormat?.textColorArgb)
    }
    var highlightArgb by remember(colIndex) {
        mutableStateOf(currentFormat?.highlightArgb)
    }

    val customError = if (selectedType == FormatType.CUSTOM) {
        CellFormatter.validateCustomPattern(customPattern)
    } else null

    val draftFormat = ColumnFormat(
        type = selectedType,
        datePattern = datePattern,
        customPattern = customPattern.takeIf { it.isNotBlank() },
        useThousandsSeparator = thousandsSep,
        textColorArgb = textColorArgb,
        highlightArgb = highlightArgb
    )
    val preview = CellFormatter.formatCell(
        cell = sampleCell,
        format = draftFormat,
        isDataRow = true,
        date1904 = date1904
    )

    val effectiveFg = textColorArgb ?: MaterialTheme.colorScheme.onSurface.toArgb()
    val effectiveBg = highlightArgb ?: MaterialTheme.colorScheme.surfaceContainerLow.toArgb()
    val contrast = Colors.contrastRatio(effectiveFg, effectiveBg)
    val lowContrast = (textColorArgb != null || highlightArgb != null) && contrast < 3.0

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Format column: $columnName", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Applies to the whole column (rows below the header)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val types = listOf(FormatType.TEXT, FormatType.INTEGER, FormatType.DATE, FormatType.CUSTOM)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                types.forEachIndexed { idx, t ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(idx, types.size),
                        selected = selectedType == t,
                        onClick = { selectedType = t },
                        label = {
                            Text(
                                when (t) {
                                    FormatType.TEXT -> "Text"
                                    FormatType.INTEGER -> "Integer"
                                    FormatType.DATE -> "Date"
                                    FormatType.CUSTOM -> "Custom"
                                    FormatType.AUTO -> "Auto"
                                }
                            )
                        }
                    )
                }
            }

            when (selectedType) {
                FormatType.DATE -> {
                    var dropdownOpen by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = dropdownOpen,
                        onExpandedChange = { dropdownOpen = it },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = datePattern,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Date pattern") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(dropdownOpen) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        )
                        ExposedDropdownMenu(
                            expanded = dropdownOpen,
                            onDismissRequest = { dropdownOpen = false }
                        ) {
                            DateSerial.DATE_PRESETS.forEach { preset ->
                                DropdownMenuItem(
                                    text = { Text(preset) },
                                    onClick = {
                                        datePattern = preset
                                        dropdownOpen = false
                                    }
                                )
                            }
                        }
                    }
                }
                FormatType.INTEGER -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Thousands separator (1,000)", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = thousandsSep, onCheckedChange = { thousandsSep = it })
                    }
                }
                FormatType.CUSTOM -> {
                    OutlinedTextField(
                        value = customPattern,
                        onValueChange = { customPattern = it },
                        label = { Text("Pattern (e.g. 0.00, #,##0.0, dd-MMM-yy)") },
                        singleLine = true,
                        isError = customPattern.isNotEmpty() && customError != null,
                        supportingText = {
                            if (customError != null) Text(customError)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                else -> Unit
            }

            // Live preview chip
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(effectiveBg))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Preview: ${preview.text.ifEmpty { "Sample text" }}",
                    color = Color(effectiveFg),
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            HorizontalDivider()

            ColorPickerRow(
                title = "Text colour",
                swatches = Colors.textSwatches,
                selectedArgb = textColorArgb,
                onSelect = { textColorArgb = it }
            )

            ColorPickerRow(
                title = "Highlight colour",
                swatches = Colors.highlightSwatches,
                selectedArgb = highlightArgb,
                onSelect = { highlightArgb = it }
            )

            if (lowContrast) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        "Low colour contrast (${String.format("%.1f", contrast)}:1). Consider a higher-contrast pair.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onApply(null)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Reset format")
                }
                Button(
                    enabled = customError == null,
                    onClick = {
                        onApply(draftFormat)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Apply to column")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
