package indi.dmzz_yyhyy.lightnovelreader.ui.home.explore.expanded

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.LinovelibConstants
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.ui.LinovelibFilterLoader
import indi.dmzz_yyhyy.lightnovelreader.ui.LocalNavigator
import indi.dmzz_yyhyy.lightnovelreader.ui.book.detail.navigateToBookDetailDestination
import indi.dmzz_yyhyy.lightnovelreader.ui.dialog.navigateToAddBookToBookshelfDialog
import indi.dmzz_yyhyy.lightnovelreader.ui.home.explore.ExploreUiState
import indi.dmzz_yyhyy.lightnovelreader.ui.home.explore.ExploreViewModel
import indi.dmzz_yyhyy.lightnovelreader.ui.home.explore.search.navigateToSearchDestination
import indi.dmzz_yyhyy.lightnovelreader.ui.navigation.NavEntryScope
import indi.dmzz_yyhyy.lightnovelreader.ui.navigation.Navigator
import indi.dmzz_yyhyy.lightnovelreader.utils.activityHiltViewModel
import io.nightfish.lightnovelreader.api.Route

fun NavEntryScope.exploreExpandDestination() {
    entry<Route.Main.Explore.Expanded> { entry ->
        val navigator = LocalNavigator.current
        val exploreViewModel = activityHiltViewModel<ExploreViewModel>()
        val viewModel = hiltViewModel<ExpandedPageViewModel>()
        val exploreUiState = exploreViewModel.uiState
        val isLinovelib = exploreUiState.sourceId == LinovelibConstants.SOURCE_ID
        val expandedExploreUiState = remember(exploreUiState, isLinovelib) {
            if (isLinovelib) {
                // 筛选结果不受探索首页的连接探测状态影响。
                object : ExploreUiState by exploreUiState {
                    override val isOffLine: Boolean = false
                }
            } else exploreUiState
        }
        LaunchedEffect(entry.expandedPageDataSourceId) { viewModel.open(entry.expandedPageDataSourceId) }
        Box(Modifier.fillMaxSize()) {
            ExpandedPageScreen(
                exploreUiState = expandedExploreUiState,
                viewModel = viewModel,
                checkConnection = exploreViewModel::refresh,
                onClickBack = {
                    viewModel.clearPage()
                    navigator.popBackStack()
                },
                onClickBook = navigator::navigateToBookDetailDestination,
                onClickExpand = navigator::navigateToExploreExpandDestination,
                onClickSearch = navigator::navigateToSearchDestination,
                addToBookshelf = { navigator.navigateToAddBookToBookshelfDialog(it) }
            )
            LinovelibFilterLoader(
                request = viewModel.uiState.webRequest,
                onPageReady = viewModel::acceptLinovelibFilterPage,
                onFailure = viewModel::failLinovelibFilterRequest
            )
        }
    }
}

fun Navigator.navigateToExploreExpandDestination(expandedPageDataSourceId: String) {
    navigate(Route.Main.Explore.Expanded(expandedPageDataSourceId))
}
