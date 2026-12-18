package com.xledit.app.presentation.export

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import com.xledit.app.domain.model.ExportFormat
import com.xledit.app.domain.model.ExportOptions
import com.xledit.app.domain.model.ExportScope
import com.xledit.app.domain.model.PdfOptions
import com.xledit.app.domain.model.PdfOrientation

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(
    sheetCount: Int,
    defaultCsvBom: Boolean,
    initialFormat: ExportFormat = ExportFormat.XLSX,
    onSaveToDevice: (ExportOptions) -> Unit,
    onShare: (ExportOptions) -> Unit,
    onUploadToGoogleSheets: (applyFilterAndSort: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var format by remember { mutableStateOf(initialFormat) }
    var scope by remember(format) {
        mutableStateOf(
            if (format == ExportFormat.XLSX && sheetCount > 1) ExportScope.ALL_SHEETS
            else ExportScope.CURRENT_SHEET
        )
    }
    var applyFilterAndSort by remember { mutableStateOf(false) }
    var csvBom by remember(defaultCsvBom) { mutableStateOf(defaultCsvBom) }
    var csvRaw by remember { mutableStateOf(false) }

    var pdfOrientation by remember { mutableStateOf(PdfOrientation.PORTRAIT) }
    var pdfRowNumbers by remember { mutableStateOf(false) }
    var pdfRepeatHeader by remember { mutableStateOf(true) }
    var pdfHighlights by remember { mutableStateOf(true) }
    var pdfFontSize by remember { mutableStateOf<Float?>(null) }

    fun buildOptions(): ExportOptions = ExportOptions(
        format = format,
        scope = if (format == ExportFormat.CSV) ExportScope.CURRENT_SHEET else scope,
        applyFilterAndSort = applyFilterAndSort,
        csvIncludeBom = csvBom,
        csvRawValues = csvRaw,
        pdfOptions = PdfOptions(
            orientation = pdfOrientation,
            includeRowNumbers = pdfRowNumbers,
            repeatHeaderRow = pdfRepeatHeader,
            fontSizePt = pdfFontSize,
            includeHighlights = pdfHighlights
        )
    )

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Export & share", style = MaterialTheme.typography.titleLarge)

            val formats = ExportFormat.entries
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                formats.forEachIndexed { idx, fmt ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(idx, formats.size),
                        selected = format == fmt,
                        onClick = { format = fmt },
                        label = { Text(fmt.name) }
                    )
                }
            }

            if (sheetCount > 1 && format != ExportFormat.CSV) {
                Text("Scope", style = MaterialTheme.typography.labelLarge)
                val scopes = ExportScope.entries
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    scopes.forEachIndexed { idx, sc ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(idx, scopes.size),
                            selected = scope == sc,
                            onClick = { scope = sc },
                            label = {
                                Text(if (sc == ExportScope.ALL_SHEETS) "All sheets" else "Current sheet")
                            }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Apply current filter & sort", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = applyFilterAndSort, onCheckedChange = { applyFilterAndSort = it })
            }

            if (format == ExportFormat.CSV) {
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Include UTF-8 BOM (Excel-friendly)", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = csvBom, onCheckedChange = { csvBom = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Raw values (ignore formatting)", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = csvRaw, onCheckedChange = { csvRaw = it })
                }
            }

            if (format == ExportFormat.PDF) {
                HorizontalDivider()
                Text("PDF layout (A4 auto-fit)", style = MaterialTheme.typography.labelLarge)
                val orientations = PdfOrientation.entries
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    orientations.forEachIndexed { idx, ori ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(idx, orientations.size),
                            selected = pdfOrientation == ori,
                            onClick = { pdfOrientation = ori },
                            label = {
                                Text(if (ori == PdfOrientation.PORTRAIT) "Portrait" else "Landscape")
                            }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Include row numbers", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = pdfRowNumbers, onCheckedChange = { pdfRowNumbers = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Repeat header row on every page", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = pdfRepeatHeader, onCheckedChange = { pdfRepeatHeader = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Include highlight & text colours", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = pdfHighlights, onCheckedChange = { pdfHighlights = it })
                }
                val fontChoices: List<Pair<String, Float?>> = listOf("Auto" to null, "7 pt" to 7f, "9 pt" to 9f, "11 pt" to 11f)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    fontChoices.forEachIndexed { idx, (lbl, size) ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(idx, fontChoices.size),
                            selected = pdfFontSize == size,
                            onClick = { pdfFontSize = size },
                            label = { Text(lbl) }
                        )
                    }
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        onSaveToDevice(buildOptions())
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save to device")
                }
                FilledTonalButton(
                    onClick = {
                        onShare(buildOptions())
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.IosShare, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share")
                }
            }

            if (format == ExportFormat.XLSX) {
                OutlinedButton(
                    onClick = {
                        onUploadToGoogleSheets(applyFilterAndSort)
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Upload to Google Sheets")
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}
