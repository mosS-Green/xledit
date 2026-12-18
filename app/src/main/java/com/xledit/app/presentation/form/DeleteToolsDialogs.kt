package com.xledit.app.presentation.form

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xledit.app.core.util.RangeParseResult
import com.xledit.app.core.util.RangeSpec
import com.xledit.app.domain.model.Sheet

@Composable
fun DeleteRangeDialog(
    isColumn: Boolean,
    sheet: Sheet,
    hasFormulas: Boolean,
    onConfirm: (indices: List<Int>) -> Unit,
    onDismiss: () -> Unit
) {
    var input by rememberSaveable(isColumn) { mutableStateOf("") }
    var confirmFormulaStep by remember { mutableStateOf(false) }

    val maxCount = if (isColumn) sheet.colCount else sheet.rows.size
    val parsed = remember(input, maxCount, isColumn) {
        if (input.isBlank()) null
        else RangeSpec.parse(input, maxCount = maxCount, allowLetters = isColumn)
    }

    val validResult = parsed as? RangeParseResult.Valid
    val errorText = (parsed as? RangeParseResult.Invalid)?.message

    val touchesHeader = remember(validResult, sheet.header, isColumn) {
        val indices = validResult?.indices ?: return@remember false
        val h = sheet.header ?: return@remember false
        if (isColumn) {
            h.titleCol in indices || (h.headStartCol..h.headEndCol).all { it in indices }
        } else {
            h.headRowIndex in indices
        }
    }

    val deletesAllColumns = isColumn && validResult != null && validResult.indices.size >= sheet.colCount

    if (confirmFormulaStep && validResult != null) {
        AlertDialog(
            onDismissRequest = { confirmFormulaStep = false },
            title = { Text("Convert formulas to values?") },
            text = {
                Text("Formulas in this sheet will be turned into their current values before deleting.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    onClick = {
                        confirmFormulaStep = false
                        onConfirm(validResult.indices)
                    }
                ) {
                    Text("Convert & delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmFormulaStep = false }) { Text("Cancel") }
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isColumn) "Delete columns" else "Delete rows") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = {
                        Text(if (isColumn) "Columns (e.g. C, B:D, 2,4-6)" else "Rows (e.g. 5, 3-9, 2,4,6-8)")
                    },
                    singleLine = true,
                    isError = errorText != null || deletesAllColumns,
                    supportingText = {
                        when {
                            errorText != null -> Text(errorText)
                            deletesAllColumns -> Text("Cannot delete every column in the sheet.")
                            validResult != null -> {
                                val summary = RangeSpec.summarize(validResult.indices, isColumn)
                                val warn = validResult.clampedWarning?.let { "\n$it" }.orEmpty()
                                Text("This will delete $summary$warn")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                if (touchesHeader) {
                    Text(
                        text = if (isColumn) {
                            "Warning: this removes the Form title column. Form view setup will be cleared."
                        } else {
                            "Warning: this includes the header row. Header configuration will be cleared."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = validResult != null && !deletesAllColumns,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                onClick = {
                    val indices = validResult?.indices ?: return@Button
                    if (hasFormulas) {
                        confirmFormulaStep = true
                    } else {
                        onConfirm(indices)
                    }
                }
            ) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
