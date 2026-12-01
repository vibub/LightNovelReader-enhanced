package indi.dmzz_yyhyy.lightnovelreader.ui.home.explore.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.LinovelibConstants
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.ui.LinovelibSearchLoader
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.ui.LinovelibWebBookScreen
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.ui.LinovelibWebSearchScreen
import indi.dmzz_yyhyy.lightnovelreader.ui.LocalNavigator
import indi.dmzz_yyhyy.lightnovelreader.ui.book.detail.navigateToBookDetailDestination
import indi.dmzz_yyhyy.lightnovelreader.ui.dialog.navigateToAddBookToBookshelfDialog
import indi.dmzz_yyhyy.lightnovelreader.ui.home.explore.ExploreUiState
import indi.dmzz_yyhyy.lightnovelreader.ui.home.explore.ExploreViewModel
import indi.dmzz_yyhyy.lightnovelreader.ui.navigation.NavEntryScope
import indi.dmzz_yyhyy.lightnovelreader.ui.navigation.Navigator
import indi.dmzz_yyhyy.lightnovelreader.utils.activityHiltViewModel
import io.nightfish.lightnovelreader.api.Route

fun NavEntryScope.exploreSearchDestination() {
    entry<Route.Main.Explore.Search> {
        val navigator = LocalNavigator.current
        val exploreViewModel = activityHiltViewModel<ExploreViewModel>()
        val searchViewModel = hiltViewModel<ExploreSearchViewModel>()
        val exploreUiState = exploreViewModel.uiState
        val isActive = navigator.currentRoute == Route.Main.Explore.Search
        val isLinovelib = searchViewModel.usesLinovelibWebSearch
        val webRequest = searchViewModel.webSearchRequest.takeIf { isActive && isLinovelib }
        var verificationBrowserOpen by remember(webRequest?.id) { mutableStateOf(false) }
        val searchExploreUiState = remember(exploreUiState, isLinovelib) {
            if (isLinovelib) object : ExploreUiState by exploreUiState {
                override val isOffLine: Boolean = false
            } else exploreUiState
        }
        Box(Modifier.fillMaxSize()) {
            ExploreSearchScreen(
                exploreUiState = searchExploreUiState,
                viewModel = searchViewModel,
                isActive = isActive && !verificationBrowserOpen,
                isLinovelib = isLinovelib,
                checkConnection = {
                    val keyword = searchViewModel.submittedKeyword
                    if (isLinovelib && keyword != null) searchViewModel.search(keyword)
                    else exploreViewModel.refresh()
                },
                onBack = { navigator.popBackStack() },
                onOpenBook = navigator::navigateToBookDetailDestination,
                addToBookshelf = { navigator.navigateToAddBookToBookshelfDialog(it) },
                openLinovelibWebSearch = navigator::navigateToLinovelibWebSearchDestination,
                modifier = if (verificationBrowserOpen) Modifier.clearAndSetSemantics { hideFromAccessibility() }
                    else Modifier
            )
            if (webRequest != null) {
                key(webRequest.id) {
                    LinovelibSearchLoader(
                        request = webRequest,
                        onVerificationBrowserOpened = { verificationBrowserOpen = true },
                        onPageReady = searchViewModel::acceptWebPage,
                        onBookDetected = searchViewModel::acceptWebBook,
                        onFailure = searchViewModel::failWebPage
                    )
                }
            }
        }
    }
    entry<Route.Main.Explore.LinovelibWebSearch> { route ->
        val navigator = LocalNavigator.current
        LinovelibWebSearchScreen(
            keyword = route.keyword,
            onClickBack = { navigator.popBackStack() },
            onBookDetected = { navigator.navigateToBookDetailDestination(LinovelibConstants.bookIdentifier(it)) }
        )
    }
    entry<Route.Main.Explore.LinovelibWebBook> { route ->
        val navigator = LocalNavigator.current
        LinovelibWebBookScreen(
            bookId = route.bookId,
            chapterId = route.chapterId,
            onClickBack = { navigator.popBackStack() }
        )
    }
}

fun Navigator.navigateToSearchDestination() {
    navigate(Route.Main.Explore.Search)
}

fun Navigator.navigateToLinovelibWebSearchDestination(keyword: String) {
    navigate(Route.Main.Explore.LinovelibWebSearch(keyword))
}

fun Navigator.navigateToLinovelibWebBookDestination(bookId: String, chapterId: String = "") {
    navigate(Route.Main.Explore.LinovelibWebBook(bookId, chapterId))
}
