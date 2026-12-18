package com.xledit.app.presentation.table

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xledit.app.core.util.ColumnRef
import com.xledit.app.core.util.DateSerial
import com.xledit.app.domain.model.ColumnFormat
import com.xledit.app.domain.model.DateFilterOp
import com.xledit.app.domain.model.FilterRule
import com.xledit.app.domain.model.FilterSpec
import com.xledit.app.domain.model.FormatType
import com.xledit.app.domain.model.NumberFilterOp
import com.xledit.app.domain.model.SortDirection
import com.xledit.app.domain.model.SortSpec
import com.xledit.app.domain.model.TextFilterOp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterSheet(
    colIndex: Int,
    columnTitle: String,
    columnFormat: ColumnFormat?,
    currentFilter: FilterSpec?,
    currentSort: SortSpec?,
    uniqueValuesWithCounts: Pair<List<Pair<String, Int>>, Boolean>,
    onApply: (FilterSpec?, SortSpec?) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val (allValues, truncated) = uniqueValuesWithCounts
    val nonBlankValues = remember(allValues) { allValues.filter { it.first.isNotEmpty() } }
    val blankCount = remember(allValues) { allValues.firstOrNull { it.first.isEmpty() }?.second ?: 0 }

    var pendingSortDir by remember(colIndex, currentSort) {
        mutableStateOf(if (currentSort?.columnIndex == colIndex) currentSort.direction else null)
    }
    var search by remember { mutableStateOf("") }
    var selectedValues by remember(colIndex, currentFilter) {
        mutableStateOf(
            currentFilter?.selectedDisplayValues ?: nonBlankValues.map { it.first }.toSet()
        )
    }
    var includeBlanks by remember(colIndex, currentFilter) {
        mutableStateOf(currentFilter?.includeBlanks ?: true)
    }

    val defaultRuleTab = when {
        currentFilter?.rule is FilterRule.NumberRule -> 1
        currentFilter?.rule is FilterRule.DateRule -> 2
        columnFormat?.type == FormatType.INTEGER -> 1
        columnFormat?.type == FormatType.DATE -> 2
        columnFormat?.type == FormatType.CUSTOM &&
            !columnFormat.customPattern.isNullOrBlank() &&
            DateSerial.isDatePattern(columnFormat.customPattern) -> 2
        else -> 0
    }
    var ruleTab by remember { mutableIntStateOf(defaultRuleTab) }

    // Text rule state
    var textOp by remember {
        mutableStateOf((currentFilter?.rule as? FilterRule.TextRule)?.op ?: TextFilterOp.CONTAINS)
    }
    var textQuery by remember {
        mutableStateOf((currentFilter?.rule as? FilterRule.TextRule)?.query.orEmpty())
    }

    // Number rule state
    var numOp by remember {
        mutableStateOf((currentFilter?.rule as? FilterRule.NumberRule)?.op ?: NumberFilterOp.GREATER_THAN)
    }
    var numA by remember {
        mutableStateOf((currentFilter?.rule as? FilterRule.NumberRule)?.a?.toString().orEmpty())
    }
    var numB by remember {
        mutableStateOf((currentFilter?.rule as? FilterRule.NumberRule)?.b?.toString().orEmpty())
    }

    // Date rule state
    var dateOp by remember {
        mutableStateOf((currentFilter?.rule as? FilterRule.DateRule)?.op ?: DateFilterOp.TODAY)
    }
    var dateA by remember {
        mutableStateOf(
            (currentFilter?.rule as? FilterRule.DateRule)?.startEpochDay?.let {
                java.time.LocalDate.ofEpochDay(it).toString()
            }.orEmpty()
        )
    }
    var dateB by remember {
        mutableStateOf(
            (currentFilter?.rule as? FilterRule.DateRule)?.endEpochDay?.let {
                java.time.LocalDate.ofEpochDay(it).toString()
            }.orEmpty()
        )
    }

    val visibleList = remember(allValues, search) {
        if (search.isBlank()) allValues
        else allValues.filter { (v, _) ->
            if (v.isEmpty()) "(blanks)".contains(search, ignoreCase = true)
            else v.contains(search, ignoreCase = true)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = columnTitle.ifBlank { "Column ${ColumnRef.indexToLetters(colIndex)}" },
                style = MaterialTheme.typography.titleLarge
            )

            // Sort controls
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = pendingSortDir == SortDirection.ASC,
                    onClick = {
                        pendingSortDir = if (pendingSortDir == SortDirection.ASC) null else SortDirection.ASC
                    },
                    label = { Text("A → Z") },
                    leadingIcon = { Icon(Icons.Outlined.ArrowUpward, contentDescription = null) }
                )
                FilterChip(
                    selected = pendingSortDir == SortDirection.DESC,
                    onClick = {
                        pendingSortDir = if (pendingSortDir == SortDirection.DESC) null else SortDirection.DESC
                    },
                    label = { Text("Z → A") },
                    leadingIcon = { Icon(Icons.Outlined.ArrowDownward, contentDescription = null) }
                )
                if (pendingSortDir != null) {
                    FilterChip(
                        selected = false,
                        onClick = { pendingSortDir = null },
                        label = { Text("Clear sort") },
                        leadingIcon = { Icon(Icons.Outlined.Clear, contentDescription = null) }
                    )
                }
            }

            HorizontalDivider()

            // Type-aware condition rule
            TabRow(selectedTabIndex = ruleTab) {
                Tab(selected = ruleTab == 0, onClick = { ruleTab = 0 }, text = { Text("Text") })
                Tab(selected = ruleTab == 1, onClick = { ruleTab = 1 }, text = { Text("Number") })
                Tab(selected = ruleTab == 2, onClick = { ruleTab = 2 }, text = { Text("Date") })
            }

            when (ruleTab) {
                0 -> TextRuleEditor(
                    op = textOp,
                    query = textQuery,
                    onOpChange = { textOp = it },
                    onQueryChange = { textQuery = it }
                )
                1 -> NumberRuleEditor(
                    op = numOp,
                    a = numA,
                    b = numB,
                    onOpChange = { numOp = it },
                    onAChange = { numA = it },
                    onBChange = { numB = it }
                )
                2 -> DateRuleEditor(
                    op = dateOp,
                    a = dateA,
                    b = dateB,
                    onOpChange = { dateOp = it },
                    onAChange = { dateA = it },
                    onBChange = { dateB = it }
                )
            }

            HorizontalDivider()

            // Value checklist
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Values", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        selectedValues = nonBlankValues.map { it.first }.toSet()
                        includeBlanks = true
                    }) { Text("Select all") }
                    TextButton(onClick = {
                        selectedValues = emptySet()
                        includeBlanks = false
                    }) { Text("Clear") }
                }
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search values…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (truncated) {
                Text(
                    "Showing first 5,000 distinct values — refine search to narrow.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
            ) {
                items(visibleList, key = { it.first }) { (value, count) ->
                    val isBlank = value.isEmpty()
                    val checked = if (isBlank) includeBlanks else value in selectedValues
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (isBlank) includeBlanks = !includeBlanks
                                else {
                                    selectedValues = if (checked) selectedValues - value else selectedValues + value
                                }
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { next ->
                                if (isBlank) includeBlanks = next
                                else selectedValues = if (next) selectedValues + value else selectedValues - value
                            }
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isBlank) "(Blanks)" else value,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "$count",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val nextSort = if (currentSort?.columnIndex == colIndex) null else currentSort
                        onApply(null, nextSort)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Reset")
                }
                Button(
                    onClick = {
                        val allNonBlankSelected = selectedValues.size == nonBlankValues.size
                        val effectiveSet = if (allNonBlankSelected) null else selectedValues

                        val builtRule: FilterRule? = when (ruleTab) {
                            0 -> if (textQuery.isNotBlank()) FilterRule.TextRule(textOp, textQuery) else null
                            1 -> {
                                val aVal = numA.trim().toDoubleOrNull()
                                val bVal = numB.trim().toDoubleOrNull()
                                if (aVal != null) FilterRule.NumberRule(numOp, aVal, bVal) else null
                            }
                            else -> {
                                when (dateOp) {
                                    DateFilterOp.TODAY,
                                    DateFilterOp.THIS_WEEK,
                                    DateFilterOp.THIS_MONTH,
                                    DateFilterOp.THIS_YEAR -> FilterRule.DateRule(dateOp)
                                    DateFilterOp.BEFORE,
                                    DateFilterOp.AFTER -> {
                                        val d1 = DateSerial.parseUserDate(dateA)?.toEpochDay()
                                        if (d1 != null) FilterRule.DateRule(dateOp, d1) else null
                                    }
                                    DateFilterOp.BETWEEN -> {
                                        val d1 = DateSerial.parseUserDate(dateA)?.toEpochDay()
                                        val d2 = DateSerial.parseUserDate(dateB)?.toEpochDay()
                                        if (d1 != null && d2 != null) FilterRule.DateRule(dateOp, d1, d2) else null
                                    }
                                }
                            }
                        }

                        val filterSpec = if (effectiveSet == null && (blankCount == 0 || includeBlanks) && builtRule == null) {
                            null
                        } else {
                            FilterSpec(
                                selectedDisplayValues = effectiveSet,
                                includeBlanks = includeBlanks,
                                rule = builtRule
                            )
                        }

                        val nextSort = when (val dir = pendingSortDir) {
                            null -> if (currentSort?.columnIndex == colIndex) null else currentSort
                            else -> SortSpec(colIndex, dir)
                        }
                        onApply(filterSpec, nextSort)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Apply")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TextRuleEditor(
    op: TextFilterOp,
    query: String,
    onOpChange: (TextFilterOp) -> Unit,
    onQueryChange: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val labels = mapOf(
        TextFilterOp.CONTAINS to "Contains",
        TextFilterOp.DOES_NOT_CONTAIN to "Does not contain",
        TextFilterOp.EQUALS to "Equals",
        TextFilterOp.BEGINS_WITH to "Begins with",
        TextFilterOp.ENDS_WITH to "Ends with"
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it },
            modifier = Modifier.weight(1f)
        ) {
            OutlinedTextField(
                value = labels[op] ?: "",
                onValueChange = {},
                readOnly = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                TextFilterOp.entries.forEach { item ->
                    DropdownMenuItem(
                        text = { Text(labels[item] ?: item.name) },
                        onClick = { onOpChange(item); expanded = false }
                    )
                }
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            label = { Text("Text") },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NumberRuleEditor(
    op: NumberFilterOp,
    a: String,
    b: String,
    onOpChange: (NumberFilterOp) -> Unit,
    onAChange: (String) -> Unit,
    onBChange: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val labels = mapOf(
        NumberFilterOp.EQUALS to "=",
        NumberFilterOp.NOT_EQUALS to "≠",
        NumberFilterOp.GREATER_THAN to ">",
        NumberFilterOp.GREATER_OR_EQUAL to "≥",
        NumberFilterOp.LESS_THAN to "<",
        NumberFilterOp.LESS_OR_EQUAL to "≤",
        NumberFilterOp.BETWEEN to "Between",
        NumberFilterOp.TOP_N to "Top N"
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = it },
                modifier = Modifier.weight(1f)
            ) {
                OutlinedTextField(
                    value = labels[op] ?: "",
                    onValueChange = {},
                    readOnly = true,
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                    modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    NumberFilterOp.entries.forEach { item ->
                        DropdownMenuItem(
                            text = { Text(labels[item] ?: item.name) },
                            onClick = { onOpChange(item); expanded = false }
                        )
                    }
                }
            }
            OutlinedTextField(
                value = a,
                onValueChange = onAChange,
                label = { Text(if (op == NumberFilterOp.TOP_N) "N" else "Value") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        if (op == NumberFilterOp.BETWEEN) {
            OutlinedTextField(
                value = b,
                onValueChange = onBChange,
                label = { Text("And") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRuleEditor(
    op: DateFilterOp,
    a: String,
    b: String,
    onOpChange: (DateFilterOp) -> Unit,
    onAChange: (String) -> Unit,
    onBChange: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val labels = mapOf(
        DateFilterOp.BEFORE to "Before",
        DateFilterOp.AFTER to "After",
        DateFilterOp.BETWEEN to "Between",
        DateFilterOp.TODAY to "Today",
        DateFilterOp.THIS_WEEK to "This week",
        DateFilterOp.THIS_MONTH to "This month",
        DateFilterOp.THIS_YEAR to "This year"
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it },
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = labels[op] ?: "",
                onValueChange = {},
                readOnly = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DateFilterOp.entries.forEach { item ->
                    DropdownMenuItem(
                        text = { Text(labels[item] ?: item.name) },
                        onClick = { onOpChange(item); expanded = false }
                    )
                }
            }
        }
        if (op == DateFilterOp.BEFORE || op == DateFilterOp.AFTER || op == DateFilterOp.BETWEEN) {
            OutlinedTextField(
                value = a,
                onValueChange = onAChange,
                label = { Text("Date (yyyy-MM-dd)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (op == DateFilterOp.BETWEEN) {
            OutlinedTextField(
                value = b,
                onValueChange = onBChange,
                label = { Text("End date (yyyy-MM-dd)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
