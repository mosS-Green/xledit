package com.xledit.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class SortDirection {
    ASC,
    DESC
}

@Serializable
data class SortSpec(
    val columnIndex: Int,
    val direction: SortDirection
)

@Serializable
enum class TextFilterOp {
    CONTAINS,
    DOES_NOT_CONTAIN,
    EQUALS,
    BEGINS_WITH,
    ENDS_WITH
}

@Serializable
enum class NumberFilterOp {
    EQUALS,
    NOT_EQUALS,
    GREATER_THAN,
    GREATER_OR_EQUAL,
    LESS_THAN,
    LESS_OR_EQUAL,
    BETWEEN,
    TOP_N
}

@Serializable
enum class DateFilterOp {
    BEFORE,
    AFTER,
    BETWEEN,
    TODAY,
    THIS_WEEK,
    THIS_MONTH,
    THIS_YEAR
}

@Serializable
sealed interface FilterRule {
    @Serializable
    data class TextRule(val op: TextFilterOp, val query: String) : FilterRule

    @Serializable
    data class NumberRule(val op: NumberFilterOp, val a: Double, val b: Double? = null) : FilterRule

    @Serializable
    data class DateRule(val op: DateFilterOp, val startEpochDay: Long? = null, val endEpochDay: Long? = null) : FilterRule
}

@Serializable
data class FilterSpec(
    /** Null means all distinct values allowed (unless [rule] is set). */
    val selectedDisplayValues: Set<String>? = null,
    val includeBlanks: Boolean = true,
    val rule: FilterRule? = null
)

data class FilteredSheetResult(
    val tableVisibleRowIds: List<Long>,
    val formVisibleRowIds: List<Long>,
    val totalDataRows: Int,
    val visibleDataRows: Int,
    val idToIndex: Map<Long, Int>
)
