package indi.dmzz_yyhyy.lightnovelreader.ui.home.explore.search

/** Snapshot for editable search suggestions and recent history. */
internal data class ExploreSearchUiState(
    val history: List<String> = emptyList(),
    val suggestions: List<String> = emptyList()
)
