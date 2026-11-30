package indi.dmzz_yyhyy.lightnovelreader.ui.home.explore.expanded

import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.explore.LinovelibFilterWebRequest
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.web.explore.ExploreExpandedPage
import io.nightfish.lightnovelreader.api.web.explore.filter.Filter
import io.nightfish.lightnovelreader.api.web.explore.filter.FilterValues

internal data class ExpandedPageUiState(
    val page: ExploreExpandedPage? = null,
    val filterDefinitions: List<Filter<*>> = emptyList(),
    val filters: FilterValues = FilterValues(),
    val bookshelfIds: Set<Identifier.Book> = emptySet(),
    val webRequest: LinovelibFilterWebRequest? = null
)
