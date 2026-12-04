package indi.dmzz_yyhyy.lightnovelreader.ui.book.detail

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.github.michaelbull.result.getError
import com.github.michaelbull.result.getOr
import com.github.michaelbull.result.getOrElse
import com.github.michaelbull.result.map
import com.github.michaelbull.result.onErr
import com.github.michaelbull.result.onOk
import com.valentinilk.shimmer.shimmer
import indi.dmzz_yyhyy.lightnovelreader.R
import indi.dmzz_yyhyy.lightnovelreader.data.book.get
import indi.dmzz_yyhyy.lightnovelreader.data.download.ChapterDownloadState
import indi.dmzz_yyhyy.lightnovelreader.data.download.ChapterDownloadStatus
import indi.dmzz_yyhyy.lightnovelreader.data.download.DownloadItem
import indi.dmzz_yyhyy.lightnovelreader.data.storage.LocalBookClearTarget
import indi.dmzz_yyhyy.lightnovelreader.ui.LocalNavigator
import indi.dmzz_yyhyy.lightnovelreader.ui.bookmanager.LocalBookCacheDetails
import indi.dmzz_yyhyy.lightnovelreader.ui.bookmanager.LocalBookItem
import indi.dmzz_yyhyy.lightnovelreader.ui.components.Cover
import indi.dmzz_yyhyy.lightnovelreader.ui.components.ErrorPage
import indi.dmzz_yyhyy.lightnovelreader.ui.components.LnrSnackbar
import indi.dmzz_yyhyy.lightnovelreader.ui.components.Loading
import indi.dmzz_yyhyy.lightnovelreader.ui.components.SwitchChip
import indi.dmzz_yyhyy.lightnovelreader.ui.components.rememberLoadingSkeletonShimmer
import indi.dmzz_yyhyy.lightnovelreader.ui.home.bookshelf.home.BookStatusIcon
import indi.dmzz_yyhyy.lightnovelreader.ui.home.settings.textformatting.rules.navigateToSettingsTextFormattingRulesDestination
import indi.dmzz_yyhyy.lightnovelreader.utils.DefaultBookCoverRenderer
import indi.dmzz_yyhyy.lightnovelreader.utils.LocalClaimSnackbarHost
import indi.dmzz_yyhyy.lightnovelreader.utils.LocalSnackbarHost
import indi.dmzz_yyhyy.lightnovelreader.utils.fadeInOnce
import indi.dmzz_yyhyy.lightnovelreader.utils.fadingEdge
import indi.dmzz_yyhyy.lightnovelreader.utils.formatDate
import indi.dmzz_yyhyy.lightnovelreader.utils.isScrollingUp
import indi.dmzz_yyhyy.lightnovelreader.utils.showSnackbar
import io.nightfish.lightnovelreader.api.book.BookInformation
import io.nightfish.lightnovelreader.api.book.ChapterInformation
import io.nightfish.lightnovelreader.api.book.Volume
import io.nightfish.lightnovelreader.api.error.WebRequestError
import io.nightfish.lightnovelreader.api.identifier.Identifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    uiState: DetailUiState,
    onClickExportToEpub: (ExportSettings) -> Unit,
    onClickBackButton: () -> Unit,
    onClickChapter: (Identifier.Chapter) -> Unit,
    onClickReadFromStart: () -> Unit,
    onClickContinueReading: () -> Unit,
    onStartCache: (Identifier.Book, List<Identifier.Chapter>, Boolean) -> Unit,
    onClearCachedChapters: (Identifier.Book, List<Identifier.Chapter>) -> Unit,
    onLoadCacheDetails: suspend () -> LocalBookItem?,
    onClearBookCache: (Identifier.Book, List<LocalBookClearTarget>) -> Unit,
    onRetryChapter: (Identifier.Chapter) -> Unit,
    requestAddBookToBookshelf: (Identifier.Book) -> Unit,
    onClickTag: (Identifier.Tag) -> Unit,
    getTagName: @Composable (Identifier.Tag) -> String,
    onClickCover: (Uri) -> Unit,
    onClickMarkAsRead: () -> Unit,
    onMarkChaptersAsRead: (List<Identifier.Chapter>) -> Unit,
    onMarkReadThrough: (List<Identifier.Chapter>) -> Unit,
    onRetryBookInformation: () -> Unit,
    onRetryBookVolumes: () -> Unit,
    onClickWebView: (() -> Unit)? = null,
    onMatchLinovelibBookmark: (Identifier.Chapter) -> Unit = {}
) {
    val navigator = LocalNavigator.current
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val snackbarHostState = LocalSnackbarHost.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val exportBottomSheetState =
        rememberBottomSheetState(initialValue = SheetValue.PartiallyExpanded)
    val infoBottomSheetState = rememberBottomSheetState(initialValue = SheetValue.Expanded)

    var showExportBottomSheet by remember { mutableStateOf(false) }
    var showInfoBottomSheet by remember { mutableStateOf(false) }
    var showCacheDetails by remember { mutableStateOf(false) }
    var cacheDetailsItem by remember { mutableStateOf<LocalBookItem?>(null) }
    var showBookmarkMatchDialog by remember { mutableStateOf(false) }
    var showDownloadConfirmation by remember { mutableStateOf(false) }
    var showClearCacheConfirmation by remember { mutableStateOf(false) }
    var downloadSelectionMode by remember { mutableStateOf(false) }
    var forceRefreshDownload by remember { mutableStateOf(false) }
    var selectedChapterIds by remember { mutableStateOf<Set<Identifier.Chapter>>(emptySet()) }
    var exportSettings by remember { mutableStateOf(ExportSettings()) }
    var isBookInformationRetryEnabled by remember { mutableStateOf(true) }
    var isBookVolumesRetryEnabled by remember { mutableStateOf(true) }
    var reverseContents by rememberSaveable { mutableStateOf(false) }
    var chapterToLocate by remember { mutableStateOf<Identifier.Chapter?>(null) }

    fun openCacheDetails() {
        showCacheDetails = true
    }

    fun dismissCacheDetails() {
        showCacheDetails = false
        cacheDetailsItem = null
    }

    if (showCacheDetails) {
        val loadFailedMessage = stringResource(R.string.load_failed)
        LaunchedEffect(Unit) {
            val item = onLoadCacheDetails()
            if (item != null) {
                cacheDetailsItem = item
            } else {
                dismissCacheDetails()
                showSnackbar(
                    coroutineScope = coroutineScope,
                    hostState = snackbarHostState,
                    message = loadFailedMessage
                ) { }
            }
        }
    }
    BackHandler(enabled = showCacheDetails && cacheDetailsItem == null, onBack = ::dismissCacheDetails)

    val allChapterIds = uiState.bookVolumes?.component1()?.volumes.orEmpty()
        .flatMap { it.chapters }
        .map { it.id }
    val completedChapterCount = allChapterIds.count { chapterId ->
        uiState.chapterDownloadStates[chapterId]?.status == ChapterDownloadStatus.COMPLETED
    }

    fun selectAllUnfinishedChapters() {
        selectedChapterIds = allChapterIds.filter { chapterId ->
            uiState.chapterDownloadStates[chapterId]?.status != ChapterDownloadStatus.COMPLETED
        }.toSet()
    }

    fun openDownloadSelection(initialChapterIds: Set<Identifier.Chapter>? = null) {
        dismissCacheDetails()
        val chapters = uiState.bookVolumes?.component1()?.volumes.orEmpty()
            .flatMap { it.chapters }
        val availableChapterIds = chapters.map { it.id }.toSet()
        selectedChapterIds = initialChapterIds?.intersect(availableChapterIds)
            ?: chapters
                .filter {
                    uiState.chapterDownloadStates[it.id]?.status != ChapterDownloadStatus.COMPLETED
                }
                .map { it.id }
                .toSet()
        forceRefreshDownload = false
        downloadSelectionMode = true
    }

    val lazyListState = rememberLazyListState()
    val volumesEmpty = uiState.bookVolumes == null || uiState.bookVolumes?.isErr == true
    val selectedCachedCount = selectedChapterIds.count {
        uiState.chapterDownloadStates[it]?.isAvailableOffline == true
    }
    var downloadCardHeight by remember { mutableIntStateOf(0) }
    val downloadContentBottomPadding: Dp = if (downloadSelectionMode) {
        with(LocalDensity.current) { downloadCardHeight.toDp() } + 48.dp
    } else {
        0.dp
    }

    val isCollapsed by remember {
        derivedStateOf {
            val visibleItems = lazyListState.layoutInfo.visibleItemsInfo
            if (visibleItems.isEmpty()) false
            else visibleItems.none { it.index == 0 }
        }
    }

    val claim = LocalClaimSnackbarHost.current

    DisposableEffect(Unit) {
        claim(true)
        onDispose { claim(false) }
    }

    val scrollingUp by lazyListState.isScrollingUp()
    val fabVisible by remember(uiState.bookVolumes, lazyListState, downloadSelectionMode) {
        derivedStateOf {
            val hasVolumes = uiState.bookVolumes?.isErr == false
            val allowByDirection = !lazyListState.isScrollInProgress || scrollingUp
            val canGoForward = lazyListState.canScrollForward

            !downloadSelectionMode && !showCacheDetails && hasVolumes && canGoForward && allowByDirection
        }
    }


    val isStartReading = !hasReadingRecord(uiState.userReadingData?.lastReadChapterId)
    val fabTextRes = if (isStartReading) R.string.start_reading else R.string.continue_reading

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp)
            ) {
                val targetBottomPad = if (fabVisible) 90.dp else 32.dp
                val snackbarBottomPad by animateDpAsState(
                    targetValue = targetBottomPad,
                    animationSpec = tween(250, easing = FastOutSlowInEasing),
                    label = "snackbarBottomPad"
                )

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = snackbarBottomPad)
                ) { data ->
                    LnrSnackbar(data)
                }

                Box(modifier = Modifier.align(Alignment.BottomEnd)) {
                    AnimatedVisibility(
                        visible = fabVisible,
                        enter = slideInVertically(
                            initialOffsetY = { it / 4 },
                            animationSpec = tween(250, easing = FastOutSlowInEasing)
                        ) + fadeIn(tween(200, easing = FastOutSlowInEasing)),
                        exit = slideOutVertically(
                            targetOffsetY = { it / 4 },
                            animationSpec = tween(200, easing = FastOutSlowInEasing)
                        ) + fadeOut(tween(150, easing = FastOutSlowInEasing))
                    ) {
                        Row(
                            modifier = Modifier.padding(end = 28.dp, bottom = 28.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!isStartReading) {
                                FilledTonalIconButton(
                                    modifier = Modifier.size(56.dp),
                                    enabled = uiState.userReadingData?.lastReadChapterId in allChapterIds,
                                    onClick = {
                                        chapterToLocate = uiState.userReadingData?.lastReadChapterId
                                    }
                                ) {
                                    Icon(
                                        painterResource(R.drawable.target_24px),
                                        contentDescription = stringResource(R.string.detail_locate_last_read)
                                    )
                                }
                            }
                            ExtendedFloatingActionButton(
                                onClick = {
                                    if (isStartReading) onClickReadFromStart() else onClickContinueReading()
                                },
                                icon = { Icon(painterResource(R.drawable.filled_menu_book_24px), null) },
                                text = { Text(stringResource(fabTextRes)) }
                            )
                        }
                    }
                }
            }
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
            TopBar(
                title = uiState.bookInformation?.map { it.title }?.getOrElse { "" } ?: "",
                readingProgress = uiState.userReadingData?.readingProgress ?: 0f,
                volumesEmpty = volumesEmpty,
                onClickBackButton = if (showCacheDetails) ::dismissCacheDetails else onClickBackButton,
                onClickExport = { showExportBottomSheet = true },
                onClickTextFormatting = {
                    uiState.bookInformation?.onOk {
                        navigator.navigateToSettingsTextFormattingRulesDestination(
                            it.id
                        )
                    }?.onErr {
                        Toast.makeText(context, it.message, Toast.LENGTH_SHORT).show()
                    }
                },
                onClickMarkAsRead = onClickMarkAsRead,
                onClickCacheDetails = if (downloadSelectionMode) null else ::openCacheDetails,
                reverseContents = reverseContents,
                onToggleReverseContents = { reverseContents = !reverseContents },
                scrollBehavior = scrollBehavior,
                isCollapsed = isCollapsed
            )

            // 只对初始加载状态做动画，避免网络刷新时重建详情列表并丢失滚动位置。
            Crossfade(
                targetState = uiState.bookInformation?.component1() == null,
                animationSpec = tween(300),
                label = "DetailScreenCrossfade"
            ) { showSkeleton ->
                if (showSkeleton) {
                    DetailContentSkeleton(
                        Modifier
                            .fillMaxSize()
                            .background(colorScheme.surface),
                        webRequestError = uiState.bookInformation?.getError(),
                        onRetry = onRetryBookInformation,
                        isRetryEnabled = isBookInformationRetryEnabled
                    )
                } else {
                    uiState.bookInformation?.component1()?.let { bookInformation ->
                        DetailContent(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(colorScheme.surface),
                            bottomContentPadding = if (cacheDetailsItem != null) 320.dp
                            else downloadContentBottomPadding,
                            uiState = uiState,
                            bookInformation = bookInformation,
                            onClickChapter = onClickChapter,
                            lazyListState = lazyListState,
                            reverseContents = reverseContents,
                            chapterToLocate = chapterToLocate,
                            onLocateChapter = { chapterToLocate = it },
                            onChapterLocated = { chapterToLocate = null },
                            cacheBook = { _ -> openDownloadSelection() },
                            onDownloadChapters = { chapterIds ->
                                onStartCache(bookInformation.id, chapterIds, false)
                            },
                            onOpenDownloadSelection = { initialChapterIds ->
                                openDownloadSelection(initialChapterIds)
                            },
                            onMarkChaptersAsRead = onMarkChaptersAsRead,
                            onMarkReadThrough = onMarkReadThrough,
                            downloadSelectionMode = downloadSelectionMode,
                            selectedChapterIds = selectedChapterIds,
                            onToggleChapterSelection = { chapterId ->
                                selectedChapterIds = if (chapterId in selectedChapterIds) {
                                    selectedChapterIds - chapterId
                                } else {
                                    selectedChapterIds + chapterId
                                }
                            },
                            onToggleVolumeSelection = { chapterIds ->
                                selectedChapterIds = if (chapterIds.all { it in selectedChapterIds }) {
                                    selectedChapterIds - chapterIds.toSet()
                                } else {
                                    selectedChapterIds + chapterIds
                                }
                            },
                            onRetryChapter = onRetryChapter,
                            requestAddBookToBookshelf = requestAddBookToBookshelf,
                            onClickTag = onClickTag,
                            getTagName = getTagName,
                            onClickCover = onClickCover,
                            onClickShowInfo = { showInfoBottomSheet = true },
                            onClickWebView = onClickWebView,
                            onClickUnresolvedBookmark = { showBookmarkMatchDialog = true },
                            onRetryBookVolumes = onRetryBookVolumes,
                            isBookVolumesRetryEnabled = isBookVolumesRetryEnabled
                        )
                    }
                }
            }
        }

        AnimatedContent(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            targetState = downloadSelectionMode,
            transitionSpec = {
                (
                    slideInVertically(
                        initialOffsetY = { it / 3 },
                        animationSpec = tween(250, easing = FastOutSlowInEasing)
                    ) + fadeIn(tween(200, easing = FastOutSlowInEasing))
                    ) togetherWith (
                    slideOutVertically(
                        targetOffsetY = { it / 3 },
                        animationSpec = tween(180, easing = FastOutSlowInEasing)
                    ) + fadeOut(tween(150, easing = FastOutSlowInEasing))
                    )
            },
            label = "downloadSelectionCard"
        ) { selecting ->
            if (selecting) {
                DownloadSelectionBottomBar(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { downloadCardHeight = it.height },
                    completedChapterCount = completedChapterCount,
                    selectedCount = selectedChapterIds.size,
                    selectedCachedCount = selectedCachedCount,
                    totalCount = allChapterIds.size,
                    forceRefresh = forceRefreshDownload,
                    onToggleForceRefresh = { forceRefreshDownload = !forceRefreshDownload },
                    onCancel = {
                        downloadSelectionMode = false
                        selectedChapterIds = emptySet()
                    },
                    onConfirm = {
                        if (selectedChapterIds.isNotEmpty()) showDownloadConfirmation = true
                    },
                    onSelectAllUnfinished = ::selectAllUnfinishedChapters,
                    onSelectAll = { selectedChapterIds = allChapterIds.toSet() },
                    onClearSelection = { selectedChapterIds = emptySet() },
                    onClearCache = {
                        if (selectedCachedCount > 0) showClearCacheConfirmation = true
                    }
                )
            } else {
                Spacer(Modifier)
            }
        }

            LocalBookCacheDetails(
                modifier = Modifier.align(Alignment.BottomCenter),
                item = cacheDetailsItem,
                onDismiss = ::dismissCacheDetails,
                onClear = onClearBookCache
            )
        }

        if (showExportBottomSheet) {
            uiState.bookVolumes?.onOk { bookVolumes ->
                ExportBottomSheet(
                    sheetState = exportBottomSheetState,
                    bookVolumes = bookVolumes,
                    settings = exportSettings,
                    onSettingsChange = { exportSettings = it },
                    onDismissRequest = { showExportBottomSheet = false },
                    onClickExport = onClickExportToEpub
                )
            }
        }
        // ModalBottomSheet 本身是独立的 Dialog 窗口，不能用 AnimatedVisibility 包裹：
        // 那样只会推迟窗口移除，期间透明的全屏弹窗会吞掉所有点击和返回操作。
        if (showInfoBottomSheet) {
            uiState.bookInformation?.onOk { bookInformation ->
                BookInfoBottomSheet(
                    bookInformation = bookInformation,
                    getTagName = getTagName,
                    bookVolumes = uiState.bookVolumes?.getOr(null),
                    sheetState = infoBottomSheetState,
                    onDismissRequest = { showInfoBottomSheet = false }
                )
            }
        }

        if (showBookmarkMatchDialog) {
            uiState.bookVolumes?.onOk { bookVolumes ->
                LinovelibBookmarkMatchDialog(
                    bookmarkTitle = uiState.bookmarkUiState.chapterTitle,
                    bookVolumes = bookVolumes,
                    onDismissRequest = { showBookmarkMatchDialog = false },
                    onClickChapter = { chapterId ->
                        onMatchLinovelibBookmark(chapterId)
                        showBookmarkMatchDialog = false
                    }
                )
            }
        }

        if (showDownloadConfirmation) {
            AlertDialog(
                onDismissRequest = { showDownloadConfirmation = false },
                title = { Text(stringResource(R.string.download_confirm_title)) },
                text = {
                    Text(
                        stringResource(
                            R.string.download_confirm_content,
                            selectedChapterIds.size,
                            selectedCachedCount
                        )
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            uiState.bookInformation?.component1()?.id?.let { bookId ->
                                onStartCache(
                                    bookId,
                                    selectedChapterIds.toList(),
                                    forceRefreshDownload
                                )
                            }
                            showDownloadConfirmation = false
                            downloadSelectionMode = false
                            selectedChapterIds = emptySet()
                        }
                    ) {
                        Text(stringResource(R.string.download_start))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDownloadConfirmation = false }) {
                        Text(stringResource(R.string.download_cancel))
                    }
                }
            )
        }

        if (showClearCacheConfirmation) {
            AlertDialog(
                onDismissRequest = { showClearCacheConfirmation = false },
                title = { Text(stringResource(R.string.download_clear_cache)) },
                text = {
                    Text(
                        stringResource(
                            R.string.download_clear_confirm_content,
                            selectedCachedCount
                        )
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            uiState.bookInformation?.component1()?.id?.let { bookId ->
                                onClearCachedChapters(
                                    bookId,
                                    selectedChapterIds.filter {
                                        uiState.chapterDownloadStates[it]?.isAvailableOffline == true
                                    }
                                )
                            }
                            showClearCacheConfirmation = false
                            downloadSelectionMode = false
                            selectedChapterIds = emptySet()
                        }
                    ) {
                        Text(stringResource(R.string.confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showClearCacheConfirmation = false }) {
                        Text(stringResource(R.string.download_cancel))
                    }
                }
            )
        }
    }
}


@Composable
private fun DetailContentSkeleton(
    modifier: Modifier = Modifier,
    webRequestError: WebRequestError? = null,
    onRetry: () -> Unit = {},
    isRetryEnabled: Boolean = true
) {
    val cornerShape = RoundedCornerShape(6.dp)
    val cornerShapeLarge = RoundedCornerShape(8.dp)
    val baseColor = colorScheme.surfaceContainerLow
    val shimmer = rememberLoadingSkeletonShimmer()

    Box(modifier = modifier) {
        Column(
            modifier = if (webRequestError == null) Modifier.shimmer(shimmer) else Modifier,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Top),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(188.dp)
                    .padding(horizontal = itemHorizontalPadding, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 122.dp, height = 178.dp)
                        .clip(cornerShapeLarge)
                        .background(baseColor)
                )
                Column(
                    modifier = Modifier.padding(start = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    repeat(3) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.8f)
                                .height(20.dp)
                                .clip(cornerShape)
                                .background(baseColor)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .width(64.dp)
                            .height(32.dp)
                            .clip(RoundedCornerShape(50))
                            .background(baseColor)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(90.dp)
                            .padding(vertical = itemVerticalPadding)
                            .clip(cornerShapeLarge)
                            .background(baseColor)
                    )
                }
            }

            if (webRequestError == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.4f)
                            .height(24.dp)
                            .clip(cornerShape)
                            .background(baseColor)
                    )
                    Spacer(Modifier.height(10.dp))
                    repeat(4) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(18.dp)
                                .clip(cornerShape)
                                .background(baseColor)
                        )
                    }
                }
            }
        }

        webRequestError?.let { error ->
            DetailBookInformationErrorOverlay(
                modifier = Modifier.fillMaxSize(),
                title = error.title.ifEmpty { stringResource(R.string.error_book_title) },
                message = error.message.ifEmpty { stringResource(R.string.error_book_info) },
                onRetry = onRetry,
                isRetryEnabled = isRetryEnabled
            )
        }
    }
}

@Composable
private fun DetailBookInformationErrorOverlay(
    modifier: Modifier = Modifier,
    title: String,
    message: String,
    onRetry: () -> Unit,
    isRetryEnabled: Boolean
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, colorScheme.background)
                        )
                    )
            )
            ErrorPage(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colorScheme.background)
                    .padding(vertical = 20.dp),
                title = title,
                message = message,
                onRetry = onRetry,
                isRetryEnabled = isRetryEnabled
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(colorScheme.background, Color.Transparent)
                        )
                    )
            )
        }
    }
}

private val itemHorizontalPadding = 18.dp
private val itemVerticalPadding = 8.dp

private data class DetailContentsItem(
    val volume: Volume,
    val chapter: ChapterInformation? = null
) {
    val key: String
        get() = chapter?.let { "chapter:${volume.volumeId}:${it.id}" }
            ?: "volume:${volume.volumeId}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailContent(
    modifier: Modifier = Modifier,
    bottomContentPadding: Dp = 0.dp,
    uiState: DetailUiState,
    bookInformation: BookInformation,
    lazyListState: LazyListState,
    reverseContents: Boolean,
    chapterToLocate: Identifier.Chapter?,
    onLocateChapter: (Identifier.Chapter) -> Unit,
    onChapterLocated: () -> Unit,
    onClickChapter: (Identifier.Chapter) -> Unit,
    cacheBook: (Identifier.Book) -> Unit,
    onDownloadChapters: (List<Identifier.Chapter>) -> Unit,
    onOpenDownloadSelection: (Set<Identifier.Chapter>) -> Unit,
    onMarkChaptersAsRead: (List<Identifier.Chapter>) -> Unit,
    onMarkReadThrough: (List<Identifier.Chapter>) -> Unit,
    downloadSelectionMode: Boolean,
    selectedChapterIds: Set<Identifier.Chapter>,
    onToggleChapterSelection: (Identifier.Chapter) -> Unit,
    onToggleVolumeSelection: (List<Identifier.Chapter>) -> Unit,
    onRetryChapter: (Identifier.Chapter) -> Unit,
    requestAddBookToBookshelf: (Identifier.Book) -> Unit,
    onClickTag: (Identifier.Tag) -> Unit,
    getTagName: @Composable (Identifier.Tag) -> String,
    onClickCover: (Uri) -> Unit,
    onClickShowInfo: () -> Unit,
    onClickWebView: (() -> Unit)?,
    onClickUnresolvedBookmark: () -> Unit,
    onRetryBookVolumes: () -> Unit,
    isBookVolumesRetryEnabled: Boolean
) {
    val context = LocalContext.current
    var hideReadChapters by remember { mutableStateOf(false) }
    var expandedVolumes by rememberSaveable { mutableStateOf<Map<Identifier.Volume, Boolean>>(emptyMap()) }
    val volumes = uiState.bookVolumes?.component1()?.volumes.orEmpty()
    val readIds = remember(uiState.userReadingData?.maxChapterReadingProgressMap) {
        uiState.userReadingData?.maxChapterReadingProgressMap
            ?.filterValues { it >= 1f }?.keys.orEmpty()
    }
    val allChapterIds = remember(volumes) {
        volumes.flatMap { it.chapters }.map { it.id }
    }
    val displayedVolumes = remember(volumes, reverseContents) {
        if (reverseContents) volumes.asReversed() else volumes
    }
    fun isVolumeExpanded(volume: Volume): Boolean = expandedVolumes[volume.volumeId]
        ?: (volume.chapters.any { it.id !in readIds } || volumes.size > 8)

    val contentsItems = remember(
        displayedVolumes, expandedVolumes, readIds, hideReadChapters, downloadSelectionMode,
        reverseContents
    ) {
        buildList {
            displayedVolumes.forEach { volume ->
                add(DetailContentsItem(volume))
                if (isVolumeExpanded(volume)) {
                    val chapters = if (reverseContents) volume.chapters.asReversed() else volume.chapters
                    chapters.forEach { chapter ->
                        if (downloadSelectionMode || !hideReadChapters || chapter.id !in readIds) {
                            add(DetailContentsItem(volume, chapter))
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(volumes) {
        val initialExpandedVolumes = volumes
            .filter { it.volumeId !in expandedVolumes }
            .associate { it.volumeId to isVolumeExpanded(it) }
        expandedVolumes = expandedVolumes + initialExpandedVolumes
    }
    val hasBookmark = uiState.isLinovelibSource && uiState.bookmarkUiState.chapterTitle.isNotBlank()
    val contentsFadeSpec = remember { tween<Float>(durationMillis = 180) }
    val contentsPlacementSpec = remember {
        tween<IntOffset>(durationMillis = 250, easing = FastOutSlowInEasing)
    }
    val animateContentsChanges = chapterToLocate == null
    val deferred = 6
    val framesPerStep = 2
    var visible by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (visible < deferred) {
            repeat(framesPerStep) { withFrameNanos { } }
            visible += 1
        }
    }

    LaunchedEffect(
        chapterToLocate, visible, contentsItems, hasBookmark, hideReadChapters, uiState.bookVolumes
    ) {
        val chapterId = chapterToLocate ?: return@LaunchedEffect
        if (visible < deferred || uiState.bookVolumes == null) return@LaunchedEffect
        val volume = volumes.firstOrNull { volume -> volume.chapters.any { it.id == chapterId } }
        if (volume == null) {
            Toast.makeText(context, R.string.detail_locate_chapter_unavailable, Toast.LENGTH_SHORT).show()
            onChapterLocated()
            return@LaunchedEffect
        }
        if (hideReadChapters || !isVolumeExpanded(volume)) {
            hideReadChapters = false
            expandedVolumes = expandedVolumes + (volume.volumeId to true)
            return@LaunchedEffect
        }
        val chapterIndex = contentsItems.indexOfFirst { it.chapter?.id == chapterId }
        if (chapterIndex >= 0) {
            // 目录前依次为封面、标签、快捷操作、可选书签、简介和目录标题。
            val headerCount = 5 + if (hasBookmark) 1 else 0
            lazyListState.scrollToItem(headerCount + chapterIndex)
            onChapterLocated()
        }
    }

    val totalChapterCount = uiState.bookVolumes?.component1()?.volumes
        ?.sumOf { it.chapters.size }
        ?: 0
    val completedChapterCount = uiState.bookVolumes?.component1()?.volumes
        ?.flatMap { it.chapters }
        ?.count {
            uiState.chapterDownloadStates[it.id]?.status == ChapterDownloadStatus.COMPLETED
        }
        ?: 0

    LazyColumn(
        state = lazyListState,
        modifier = modifier,
        contentPadding = PaddingValues(bottom = bottomContentPadding)
    ) {
        if (visible >= 1) item(key = "book") {
            BookCardBlock(
                bookInformation = bookInformation,
                modifier = Modifier
                    .fadeInOnce("book")
                    .graphicsLayer {
                        translationY = lazyListState.firstVisibleItemScrollOffset * 0.5f
                    }
                    .fillMaxWidth(),
                onClickCover = onClickCover
            )
        }

        if (visible >= 2) item(key = "tags") {
            TagsBlock(
                modifier = Modifier.fadeInOnce("tags"),
                bookInformation = bookInformation,
                onClickTag = onClickTag,
                getTagName = getTagName
            )
        }

        if (visible >= 3) item(key = "operations") {
            QuickOperationsBlock(
                modifier = Modifier.fadeInOnce("op"),
                isInBookshelf = uiState.isInBookshelf,
                isCached = uiState.isCached,
                cachedChapterCount = completedChapterCount,
                totalChapterCount = totalChapterCount,
                downloadItem = uiState.downloadItem,
                onClickAddToBookShelf = { requestAddBookToBookshelf(bookInformation.id) },
                onClickCache = { cacheBook(bookInformation.id) },
                onClickShowInfo = onClickShowInfo,
                onClickWebView = onClickWebView
            )
        }

        if (visible >= 4 && hasBookmark) item(key = "linovelib-bookmark") {
            LinovelibBookmarkBlock(
                modifier = Modifier.fadeInOnce("linovelib-bookmark"),
                bookmarkUiState = uiState.bookmarkUiState,
                onClick = {
                    uiState.bookmarkUiState.chapterId
                        ?.let(onClickChapter)
                        ?: onClickUnresolvedBookmark()
                },
                onLongClick = {
                    uiState.bookmarkUiState.chapterId
                        ?.let(onLocateChapter)
                        ?: onClickUnresolvedBookmark()
                }
            )
        }

        if (visible >= 4) item(key = "intro") {
            IntroBlock(
                modifier = Modifier.fadeInOnce("intro"),
                description = bookInformation.description
            )
        }

        if (visible >= 5) item(key = "contents") {
            Row(
                modifier = Modifier
                    .fadeInOnce("contents")
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.detail_contents),
                    style = typography.displayMedium,
                    fontWeight = FontWeight.W600
                )
                Spacer(Modifier.width(12.dp))
                SwitchChip(
                    label = stringResource(R.string.hide_read),
                    selected = hideReadChapters,
                    onClick = { hideReadChapters = !hideReadChapters }
                )
            }
        }

        if (visible >= 6) {
            uiState.bookVolumes?.onOk {
                items(
                    items = contentsItems,
                    key = { it.key },
                    contentType = { if (it.chapter == null) "volume" else "chapter" }
                ) { item ->
                    val volume = item.volume
                    val chapter = item.chapter
                    // 使用懒列表原生动画，避免为整卷高度过渡组合、测量所有章节。
                    val itemModifier = Modifier.animateItem(
                        fadeInSpec = if (animateContentsChanges && chapter != null) contentsFadeSpec else null,
                        placementSpec = if (animateContentsChanges) contentsPlacementSpec else null,
                        fadeOutSpec = if (animateContentsChanges && chapter != null) contentsFadeSpec else null
                    )
                    if (chapter == null) {
                        VolumeItem(
                            modifier = itemModifier.fadeInOnce(volume.volumeId),
                            volume = volume,
                            allChapterIds = allChapterIds,
                            hideReadChapters = hideReadChapters,
                            readCompletedChapterIds = readIds,
                            onDownloadChapters = onDownloadChapters,
                            onOpenDownloadSelection = onOpenDownloadSelection,
                            onMarkChaptersAsRead = onMarkChaptersAsRead,
                            onMarkReadThrough = onMarkReadThrough,
                            downloadStates = uiState.chapterDownloadStates,
                            selectionMode = downloadSelectionMode,
                            selectedChapterIds = selectedChapterIds,
                            onToggleVolumeSelection = onToggleVolumeSelection,
                            expanded = isVolumeExpanded(volume),
                            onToggleExpanded = {
                                expandedVolumes = expandedVolumes +
                                    (volume.volumeId to !isVolumeExpanded(volume))
                            }
                        )
                    } else {
                        ChapterItem(
                            modifier = itemModifier,
                            chapter = chapter,
                            onDownload = { onDownloadChapters(listOf(chapter.id)) },
                            onMarkAsRead = { onMarkChaptersAsRead(listOf(chapter.id)) },
                            onMarkReadThrough = {
                                val chapterIndex = allChapterIds.indexOf(chapter.id)
                                onMarkReadThrough(allChapterIds.take(chapterIndex + 1))
                            },
                            onMultiSelect = { onOpenDownloadSelection(setOf(chapter.id)) },
                            isRead = chapter.id in readIds,
                            isLastRead = chapter.id == uiState.userReadingData?.lastReadChapterId,
                            isBookmarked = chapter.id == uiState.bookmarkUiState.chapterId,
                            downloadState = uiState.chapterDownloadStates[chapter.id]
                                ?: ChapterDownloadState(ChapterDownloadStatus.NOT_DOWNLOADED),
                            selectionMode = downloadSelectionMode,
                            isSelected = chapter.id in selectedChapterIds,
                            onToggleSelection = { onToggleChapterSelection(chapter.id) },
                            onRetry = { onRetryChapter(chapter.id) },
                            onClick = { onClickChapter(chapter.id) }
                        )
                    }
                }
            }?.onErr { error ->
                item(key = "volumes-error") {
                    ErrorPage(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp),
                        title = error.title.ifEmpty { stringResource(R.string.error_book_volumes_unavailable_generic) },
                        message = error.message.ifEmpty { stringResource(R.string.error_book_info) },
                        onRetry = onRetryBookVolumes,
                        isRetryEnabled = isBookVolumesRetryEnabled
                    )
                }
            } ?: item(key = "volumes-loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Loading()
                }
            }
        }

        item(key = "bottom-spacer") {
            Spacer(Modifier.height(48.dp))
        }
    }
}

@Composable
private fun DownloadSelectionBottomBar(
    modifier: Modifier = Modifier,
    completedChapterCount: Int,
    selectedCount: Int,
    selectedCachedCount: Int,
    totalCount: Int,
    forceRefresh: Boolean,
    onToggleForceRefresh: () -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    onSelectAllUnfinished: () -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onClearCache: () -> Unit
) {
    val controlRowHeight = 48.dp
    Surface(
        modifier = modifier.widthIn(max = 640.dp),
        shape = RoundedCornerShape(20.dp),
        color = colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onCancel,
                    colors = IconButtonDefaults.outlinedIconButtonColors()
                ) {
                    Icon(
                        painter = painterResource(R.drawable.expand_circle_down_24px),
                        contentDescription = stringResource(R.string.download_cancel)
                    )
                }
                Text(
                    text = stringResource(R.string.local_book_info_title),
                    style = typography.displayMedium,
                    color = colorScheme.onSurface,
                    fontWeight = FontWeight.W600
                )
            }


            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DownloadSelectionInfoRow(
                    label = stringResource(R.string.download_select_mode),
                    value = stringResource(R.string.download_selected_count, selectedCount) +
                        " / $totalCount"
                )
                DownloadSelectionInfoRow(
                    label = stringResource(
                        R.string.download_progress_summary,
                        completedChapterCount,
                        totalCount
                    ),
                    value = stringResource(
                        R.string.download_selected_cached_count,
                        selectedCachedCount
                    )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(controlRowHeight)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TextButton(onClick = onSelectAllUnfinished) {
                    Text(stringResource(R.string.download_select_all))
                }
                TextButton(onClick = onSelectAll) {
                    Text(stringResource(R.string.download_select_everything))
                }
                TextButton(onClick = onClearSelection) {
                    Text(stringResource(R.string.download_select_none))
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(controlRowHeight),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SwitchChip(
                    label = stringResource(R.string.download_refresh_completed),
                    selected = forceRefresh,
                    onClick = onToggleForceRefresh
                )
                Spacer(Modifier.weight(1f))
                TextButton(
                    enabled = selectedCachedCount > 0,
                    onClick = onClearCache
                ) {
                    Text(stringResource(R.string.download_clear_cache))
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(controlRowHeight),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(stringResource(R.string.download_cancel))
                }
                Button(
                    onClick = onConfirm,
                    enabled = selectedCount > 0,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(stringResource(R.string.download_start))
                }
            }
        }
    }
}

@Composable
private fun DownloadSelectionInfoRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = typography.bodyMedium
        )
        Text(
            text = value,
            style = typography.bodyMedium,
            color = colorScheme.secondary
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(
    title: String,
    readingProgress: Float,
    volumesEmpty: Boolean,
    onClickBackButton: () -> Unit,
    onClickExport: () -> Unit,
    onClickTextFormatting: () -> Unit,
    onClickMarkAsRead: () -> Unit,
    onClickCacheDetails: (() -> Unit)?,
    reverseContents: Boolean,
    onToggleReverseContents: () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior,
    isCollapsed: Boolean
) {
    val titleProgress by animateFloatAsState(
        targetValue = if (isCollapsed) 1f else 0f,
        animationSpec = tween(300, easing = FastOutSlowInEasing),
        label = "titleProgress"
    )

    val barAlpha by animateFloatAsState(
        targetValue = if (isCollapsed) 1f else 0f,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "barAlpha"
    )

    val barProgress by animateFloatAsState(
        targetValue = readingProgress.coerceIn(0f, 1f),
        animationSpec = tween(300, easing = FastOutSlowInEasing),
        label = "barProgress"
    )

    Box {
        TopAppBar(
            title = {
                val offset = 16.dp
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = stringResource(R.string.detail_title),
                        maxLines = 1,
                        style = typography.displayLarge,
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    x = 0,
                                    y = (-offset * titleProgress).toPx().toInt()
                                )
                            }
                            .graphicsLayer { alpha = 1f - titleProgress }
                    )
                    Text(
                        text = title,
                        maxLines = 1,
                        style = typography.displayLarge,
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .offset {
                                IntOffset(
                                    x = 0,
                                    y = (offset * (1f - titleProgress)).toPx().toInt()
                                )
                            }
                            .graphicsLayer { alpha = titleProgress }
                    )
                }
            },
            navigationIcon = {
                IconButton(onClick = onClickBackButton) {
                    Icon(
                        painterResource(id = R.drawable.arrow_back_24px),
                        contentDescription = "back"
                    )
                }
            },
            actions = {
                TopBarActions(
                    volumesEmpty = volumesEmpty,
                    onClickExport = onClickExport,
                    onClickTextFormatting = onClickTextFormatting,
                    onClickMarkAsRead = onClickMarkAsRead,
                    onClickCacheDetails = onClickCacheDetails,
                    reverseContents = reverseContents,
                    onToggleReverseContents = onToggleReverseContents
                )
            },
            scrollBehavior = scrollBehavior
        )

        Box(
            Modifier
                .matchParentSize()
        ) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .alpha(barAlpha)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(colorScheme.surfaceVariant)
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(barProgress)
                        .background(colorScheme.primary)
                )
            }
        }
    }
}

@Composable
private fun TopBarActions(
    volumesEmpty: Boolean,
    onClickExport: () -> Unit,
    onClickTextFormatting: () -> Unit,
    onClickMarkAsRead: () -> Unit,
    onClickCacheDetails: (() -> Unit)?,
    reverseContents: Boolean,
    onToggleReverseContents: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    IconButton(enabled = !volumesEmpty, onClick = onClickExport) {
        Icon(painterResource(id = R.drawable.file_export_24px), contentDescription = "export")
    }
    IconButton(enabled = !volumesEmpty, onClick = onClickTextFormatting) {
        Icon(painterResource(id = R.drawable.find_replace_24px), contentDescription = "formatting")
    }
    Box {
        IconButton(onClick = { menuExpanded = true }) {
            Icon(painterResource(id = R.drawable.more_vert_24px), contentDescription = "more")
        }
        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            DropdownMenuItem(
                enabled = !volumesEmpty,
                text = {
                    Text(
                        stringResource(
                            if (reverseContents) R.string.detail_sort_original
                            else R.string.detail_sort_reverse
                        ),
                        style = typography.bodyLarge
                    )
                },
                leadingIcon = { Icon(painterResource(R.drawable.sort_24px), null) },
                onClick = {
                    menuExpanded = false
                    onToggleReverseContents()
                }
            )
            DropdownMenuItem(
                enabled = !volumesEmpty,
                text = {
                    Text(
                        stringResource(R.string.mark_as_read),
                        style = typography.bodyLarge
                    )
                },
                onClick = {
                    menuExpanded = false
                    onClickMarkAsRead()
                }
            )
            DropdownMenuItem(
                enabled = onClickCacheDetails != null,
                text = { Text(stringResource(R.string.detail_cache_details), style = typography.bodyLarge) },
                onClick = {
                    menuExpanded = false
                    onClickCacheDetails?.invoke()
                }
            )
        }
    }
}


@Composable
private fun BookCardBlock(
    bookInformation: BookInformation,
    modifier: Modifier,
    onClickCover: (Uri) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val updateText = if (bookInformation.isComplete) {
        stringResource(R.string.book_completed)
    } else {
        stringResource(
            R.string.book_info_update_date,
            formatDate(bookInformation.lastUpdated.toLocalDate())
        )
    }
    val wordCountText = bookInformation.wordCount.get()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(188.dp)
            .padding(horizontal = itemHorizontalPadding, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .wrapContentSize()
                .clickable(
                    onClick = {
                        if (bookInformation.coverUri == Uri.EMPTY) {
                            coroutineScope.launch {
                                val uri = withContext(Dispatchers.IO) {
                                    DefaultBookCoverRenderer.cacheUri(
                                        context,
                                        bookInformation.title
                                    )
                                }
                                onClickCover(uri)
                            }
                        } else {
                            onClickCover(bookInformation.coverUri)
                        }
                    }
                )
        ) {
            Cover(
                height = 178.dp,
                width = 122.dp,
                uri = bookInformation.coverUri,
                title = bookInformation.title,
                rounded = 8.dp
            )
        }
        Column(
            modifier = Modifier
                .padding(start = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = bookInformation.title,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.W600,
                style = typography.displayMedium,
                modifier = Modifier.padding(vertical = 4.dp)
            )
            if (bookInformation.subtitle.isNotEmpty()) {
                Text(
                    text = bookInformation.subtitle,
                    maxLines = 2,
                    color = colorScheme.secondary,
                    style = typography.bodyMedium
                )
            }
            Text(
                text = bookInformation.author,
                maxLines = 1,
                fontWeight = FontWeight.W600,
                color = colorScheme.primary,
                style = typography.bodyLarge
            )
            Column {
                InfoRow(
                    icon = { BookStatusIcon(bookInformation.isComplete) },
                    text = updateText
                )
                Spacer(Modifier.height(2.dp))
                InfoRow(
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.text_snippet_24px),
                            contentDescription = null,
                            tint = colorScheme.outline,
                            modifier = Modifier
                                .size(16.dp)
                                .padding(top = 2.dp)
                        )
                    },
                    text = wordCountText
                )
            }
        }
    }
}

@Composable
private fun InfoRow(
    icon: @Composable () -> Unit,
    text: String
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon()
        Text(
            text = text,
            maxLines = 1,
            style = typography.labelMedium,
            color = colorScheme.secondary
        )
    }
}


@Composable
private fun TagsBlock(
    modifier: Modifier,
    bookInformation: BookInformation,
    onClickTag: (Identifier.Tag) -> Unit,
    getTagName: @Composable (Identifier.Tag) -> String
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(colorScheme.surface)
            .horizontalScroll(rememberScrollState())
            .padding(vertical = itemVerticalPadding, horizontal = itemHorizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (bookInformation.publishingHouse.isNotEmpty()) {
            SuggestionChip(
                label = { Text(bookInformation.publishingHouse) },
                onClick = {}
            )
        }

        bookInformation.tags.forEach { tag ->
            SuggestionChip(
                label = { Text(getTagName(tag)) },
                onClick = { onClickTag(tag) }
            )
        }
    }
}


@Composable
fun QuickOperationButton(
    icon: Painter,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        modifier = modifier
            .heightIn(min = 72.dp)
            .fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(
            containerColor = colorScheme.surfaceContainerLow
        ),
        shape = RoundedCornerShape(0.dp),
        onClick = onClick
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                modifier = Modifier.size(18.dp),
                painter = icon,
                contentDescription = null,
                tint = colorScheme.primary
            )
            Text(
                text = title,
                color = colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Clip,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun QuickOperationsBlock(
    modifier: Modifier,
    isInBookshelf: Boolean,
    isCached: Boolean,
    cachedChapterCount: Int,
    totalChapterCount: Int,
    downloadItem: DownloadItem?,
    onClickAddToBookShelf: () -> Unit,
    onClickCache: () -> Unit,
    onClickShowInfo: () -> Unit,
    onClickWebView: (() -> Unit)?
) {
    val bookmark = painterResource(R.drawable.bookmark_add_24px)
    val filledBookmark = painterResource(R.drawable.filled_bookmark_add_24px)
    val cloud = painterResource(R.drawable.cloud_download_24px)
    val filledCloud = painterResource(R.drawable.filled_cloud_download_24px)
    val info = painterResource(R.drawable.info_24px)
    val openInNew = painterResource(R.drawable.open_in_new_24px)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(colorScheme.surface)
            .padding(horizontal = itemHorizontalPadding, vertical = itemVerticalPadding)
            .clip(RoundedCornerShape(16.dp)),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isInBookshelf) {
            QuickOperationButton(
                icon = filledBookmark,
                title = stringResource(R.string.activity_collections),
                onClick = onClickAddToBookShelf,
                modifier = Modifier.weight(1f)
            )
        } else {
            QuickOperationButton(
                icon = bookmark,
                title = stringResource(R.string.add_to_bookshelf),
                onClick = onClickAddToBookShelf,
                modifier = Modifier.weight(1f)
            )
        }

        val isDownloading = downloadItem?.progress?.let { it >= 0f && it < 1f } == true
        QuickOperationButton(
            icon = if (isCached || cachedChapterCount > 0) filledCloud else cloud,
            title = when {
                isDownloading -> "${(downloadItem.progress * 100).toInt()}%"
                isCached -> stringResource(R.string.cached)
                cachedChapterCount > 0 -> stringResource(
                    R.string.download_progress_summary,
                    cachedChapterCount,
                    totalChapterCount
                )
                else -> stringResource(R.string.cached_false)
            },
            onClick = onClickCache,
            modifier = Modifier.weight(1f)
        )

        QuickOperationButton(
            icon = info,
            title = stringResource(R.string.action_show_info),
            onClick = onClickShowInfo,
            modifier = Modifier.weight(1f)
        )

        if (onClickWebView != null) {
            QuickOperationButton(
                icon = openInNew,
                title = stringResource(R.string.linovelib_web_book_title),
                onClick = onClickWebView,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun LinovelibBookmarkBlock(
    modifier: Modifier,
    bookmarkUiState: DetailBookmarkUiState,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = itemHorizontalPadding, vertical = itemVerticalPadding)
            .clip(RoundedCornerShape(16.dp))
            .background(colorScheme.surfaceContainerLow)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = stringResource(R.string.detail_locate_bookmark)
            )
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            modifier = Modifier.size(24.dp),
            painter = painterResource(R.drawable.star_24px),
            tint = colorScheme.primary,
            contentDescription = null
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.linovelib_saved_bookmark),
                style = typography.labelMedium,
                color = colorScheme.primary,
                fontWeight = FontWeight.W600
            )
            Text(
                text = bookmarkUiState.chapterTitle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = typography.bodyLarge,
                color = colorScheme.onSurface
            )
            if (bookmarkUiState.chapterId == null) {
                Text(
                    text = stringResource(R.string.linovelib_bookmark_unresolved),
                    style = typography.labelSmall,
                    color = colorScheme.secondary
                )
                Text(
                    text = stringResource(R.string.linovelib_bookmark_manual_match_hint),
                    style = typography.labelSmall,
                    color = colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun LinovelibBookmarkMatchDialog(
    bookmarkTitle: String,
    bookVolumes: io.nightfish.lightnovelreader.api.book.BookVolumes,
    onDismissRequest: () -> Unit,
    onClickChapter: (Identifier.Chapter) -> Unit
) {
    val chapters = remember(bookVolumes) {
        bookVolumes.volumes.flatMap { it.chapters }
    }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(stringResource(R.string.linovelib_bookmark_match_title))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(
                        R.string.linovelib_bookmark_match_remote_title,
                        bookmarkTitle
                    ),
                    style = typography.bodyMedium
                )
                if (chapters.isEmpty()) {
                    Text(stringResource(R.string.linovelib_bookmark_match_empty_catalog))
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                        items(chapters, key = { it.id }) { chapter ->
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { onClickChapter(chapter.id) }
                            ) {
                                Text(
                                    modifier = Modifier.fillMaxWidth(),
                                    text = chapter.title,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun IntroBlock(
    modifier: Modifier,
    description: String
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val overflowed = remember(description) { description.length > 220 }

    val fadingBrush = remember {
        Brush.verticalGradient(
            0.7f to Color.White,
            1f to Color.Transparent
        )
    }
    val whiteBrush = remember {
        Brush.verticalGradient(listOf(Color.White, Color.White))
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = itemHorizontalPadding, vertical = itemVerticalPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            modifier = Modifier.padding(vertical = 16.dp),
            text = stringResource(R.string.detail_introduction),
            style = typography.displayMedium,
            fontWeight = FontWeight.W600
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize()
                .fadingEdge(
                    if (!expanded && overflowed) fadingBrush else whiteBrush
                )
        ) {
            Text(
                text = description,
                style = typography.bodyLarge,
                maxLines = if (!expanded && overflowed) 4 else Int.MAX_VALUE,
                color = colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (overflowed) {
            val rotation by animateFloatAsState(if (expanded) 0f else 180f)
            TextButton(
                modifier = Modifier.align(Alignment.End),
                onClick = { expanded = !expanded },
                colors = ButtonDefaults.textButtonColors(containerColor = Color.Transparent)
            ) {
                Icon(
                    painter = painterResource(R.drawable.keyboard_arrow_up_24px),
                    contentDescription = null,
                    modifier = Modifier.rotate(rotation),
                    tint = colorScheme.primary
                )
                Text(
                    text = if (expanded)
                        stringResource(R.string.collapse)
                    else
                        stringResource(R.string.expand),
                    color = colorScheme.primary
                )
            }
        } else {
            Spacer(Modifier.height(10.dp))
        }
    }
}

private fun downloadStatusLabel(status: ChapterDownloadStatus): Int = when (status) {
    ChapterDownloadStatus.NOT_DOWNLOADED -> R.string.download_state_not_downloaded
    ChapterDownloadStatus.QUEUED -> R.string.download_state_queued
    ChapterDownloadStatus.DOWNLOADING -> R.string.download_state_downloading
    ChapterDownloadStatus.COMPLETED -> R.string.download_state_completed
    ChapterDownloadStatus.PARTIAL -> R.string.download_state_partial
    ChapterDownloadStatus.FAILED -> R.string.download_state_failed
}

private fun downloadStatusIcon(status: ChapterDownloadStatus): Int = when (status) {
    ChapterDownloadStatus.NOT_DOWNLOADED -> R.drawable.cloud_download_24px
    ChapterDownloadStatus.QUEUED -> R.drawable.hourglass_top_24px
    ChapterDownloadStatus.DOWNLOADING -> R.drawable.downloading_24px
    ChapterDownloadStatus.COMPLETED -> R.drawable.done_all_24px
    ChapterDownloadStatus.PARTIAL -> R.drawable.error_24px
    ChapterDownloadStatus.FAILED -> R.drawable.error_24px
}

@Composable
private fun VolumeExpandIcon(
    visible: Boolean,
    rotation: Float
) {
    Box(
        modifier = Modifier.size(48.dp),
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = tween(180)) +
                    slideInHorizontally(
                        animationSpec = tween(180),
                        initialOffsetX = { it / 4 }
                    ),
            exit = fadeOut(animationSpec = tween(140)) +
                    slideOutHorizontally(
                        animationSpec = tween(140),
                        targetOffsetX = { it / 4 }
                    )
        ) {
            Icon(
                modifier = Modifier
                    .size(16.dp)
                    .rotate(rotation),
                painter = painterResource(id = R.drawable.arrow_forward_ios_24px),
                contentDescription = null
            )
        }
    }
}

@Composable
private fun VolumeItem(
    modifier: Modifier,
    volume: Volume,
    allChapterIds: List<Identifier.Chapter>,
    hideReadChapters: Boolean = false,
    readCompletedChapterIds: Set<Identifier.Chapter>,
    onDownloadChapters: (List<Identifier.Chapter>) -> Unit,
    onOpenDownloadSelection: (Set<Identifier.Chapter>) -> Unit,
    onMarkChaptersAsRead: (List<Identifier.Chapter>) -> Unit,
    onMarkReadThrough: (List<Identifier.Chapter>) -> Unit,
    downloadStates: Map<Identifier.Chapter, ChapterDownloadState>,
    selectionMode: Boolean,
    selectedChapterIds: Set<Identifier.Chapter>,
    onToggleVolumeSelection: (List<Identifier.Chapter>) -> Unit,
    expanded: Boolean,
    onToggleExpanded: () -> Unit
) {
    val readIds = readCompletedChapterIds
    val (readCount, totalCount) = remember(volume, readIds) {
        val count = volume.chapters.count { it.id in readIds }
        count to volume.chapters.size
    }
    val completedDownloadCount = volume.chapters.count {
        downloadStates[it.id]?.status == ChapterDownloadStatus.COMPLETED
    }
    val selectedCount = volume.chapters.count { it.id in selectedChapterIds }
    val volumeChapterIds = volume.chapters.map { it.id }
    val volumeLastChapterIndex = allChapterIds.indexOfLast { it in volumeChapterIds }
    val chapterIdsThroughVolume = if (volumeLastChapterIndex >= 0) {
        allChapterIds.take(volumeLastChapterIndex + 1)
    } else {
        volumeChapterIds
    }
    val isFullyRead = readCount >= totalCount
    var actionMenuExpanded by remember { mutableStateOf(false) }
    val rotation by animateFloatAsState(targetValue = if (expanded) 90f else 0f, animationSpec = tween(200))

    Column(
        modifier = modifier.fillMaxWidth()
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (selectionMode && totalCount > 0 && selectedCount == totalCount) {
                            colorScheme.secondaryContainer
                        } else {
                            Color.Transparent
                        }
                    )
                    .then(
                        if (selectionMode) {
                            Modifier
                        } else {
                            Modifier.combinedClickable(
                                onClick = onToggleExpanded,
                                onLongClick = { actionMenuExpanded = true }
                            )
                        }
                    )
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (selectionMode) {
                                Modifier.clickable {
                                    onToggleVolumeSelection(volumeChapterIds)
                                }
                            } else {
                                Modifier
                            }
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(5f)
                            .padding(vertical = 12.dp)
                    ) {
                        Text(
                            text = volume.volumeTitle,
                            style = typography.titleMedium,
                            color = if (isFullyRead) colorScheme.secondary
                            else colorScheme.onSurface
                        )
                        val volumeStatsText = (if (isFullyRead) {
                            stringResource(R.string.info_reading_finished)
                        } else {
                            stringResource(R.string.info_reading_progress, readCount, totalCount)
                        }) + " · " + stringResource(
                            R.string.download_progress_summary,
                            completedDownloadCount,
                            totalCount
                        )
                        val selectedCountText = if (selectionMode && selectedCount > 0) {
                            " · " + stringResource(R.string.download_selected_count, selectedCount)
                        } else {
                            ""
                        }
                        Text(
                            text = volumeStatsText + selectedCountText,
                            style = typography.titleSmall,
                            fontWeight = FontWeight.Normal,
                            color = colorScheme.secondary
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (!selectionMode) {
                        VolumeExpandIcon(
                            visible = !hideReadChapters || !isFullyRead,
                            rotation = rotation
                        )
                    }
                }
                if (selectionMode) {
                    IconButton(onClick = onToggleExpanded) {
                        Icon(
                            modifier = Modifier
                                .size(16.dp)
                                .rotate(rotation),
                            painter = painterResource(id = R.drawable.arrow_forward_ios_24px),
                            contentDescription = null
                        )
                    }
                }
            }
            DetailItemActionMenu(
                expanded = actionMenuExpanded,
                isVolume = true,
                onDismiss = { actionMenuExpanded = false },
                onDownload = { onDownloadChapters(volumeChapterIds) },
                onMarkAsRead = { onMarkChaptersAsRead(volumeChapterIds) },
                onMarkReadThrough = { onMarkReadThrough(chapterIdsThroughVolume) },
                onMultiSelect = { onOpenDownloadSelection(volumeChapterIds.toSet()) }
            )
        }
    }
}

@Composable
private fun DetailItemActionMenu(
    expanded: Boolean,
    isVolume: Boolean,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onMarkAsRead: () -> Unit,
    onMarkReadThrough: () -> Unit,
    onMultiSelect: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(
                        if (isVolume) {
                            R.string.detail_volume_action_download
                        } else {
                            R.string.detail_chapter_action_download
                        }
                    )
                )
            },
            onClick = {
                onDismiss()
                onDownload()
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.detail_action_mark_as_read)) },
            onClick = {
                onDismiss()
                onMarkAsRead()
            }
        )
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(
                        if (isVolume) {
                            R.string.detail_action_mark_read_through_volume
                        } else {
                            R.string.detail_action_mark_read_through_chapter
                        }
                    )
                )
            },
            onClick = {
                onDismiss()
                onMarkReadThrough()
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.detail_action_multi_select)) },
            onClick = {
                onDismiss()
                onMultiSelect()
            }
        )
    }
}

@Composable
private fun ChapterItem(
    modifier: Modifier = Modifier,
    chapter: ChapterInformation,
    isRead: Boolean,
    isLastRead: Boolean,
    isBookmarked: Boolean,
    downloadState: ChapterDownloadState,
    selectionMode: Boolean,
    isSelected: Boolean,
    onToggleSelection: () -> Unit,
    onRetry: () -> Unit,
    onClick: () -> Unit,
    onDownload: () -> Unit,
    onMarkAsRead: () -> Unit,
    onMarkReadThrough: () -> Unit,
    onMultiSelect: () -> Unit
) {
    var actionMenuExpanded by remember { mutableStateOf(false) }
    val status = downloadState.status
    val statusLabel = stringResource(downloadStatusLabel(status))
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selectionMode && isSelected) colorScheme.secondaryContainer
                else Color.Transparent
            )
            .combinedClickable(
                onClick = if (selectionMode) onToggleSelection else onClick,
                onLongClick = { if (!selectionMode) actionMenuExpanded = true }
            )
            .padding(vertical = 12.dp)
            .padding(start = 32.dp, end = 20.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = chapter.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = typography.titleMedium,
                    fontWeight = if (isRead) FontWeight.Normal else FontWeight.W600,
                    color = if (isRead) colorScheme.secondary
                    else colorScheme.onSurface
                )
                if (isLastRead) {
                    Text(
                        text = stringResource(R.string.last_read),
                        maxLines = 1,
                        style = typography.titleSmall,
                        fontWeight = FontWeight.Normal,
                        color = colorScheme.primary
                    )
                }
                if (isBookmarked) {
                    Text(
                        text = stringResource(R.string.linovelib_saved_bookmark),
                        maxLines = 1,
                        style = typography.titleSmall,
                        fontWeight = FontWeight.Normal,
                        color = colorScheme.tertiary
                    )
                }
                if (status != ChapterDownloadStatus.NOT_DOWNLOADED &&
                    status != ChapterDownloadStatus.COMPLETED
                ) {
                    Text(
                        text = statusLabel,
                        maxLines = 1,
                        style = typography.labelMedium,
                        color = if (status == ChapterDownloadStatus.FAILED ||
                            status == ChapterDownloadStatus.PARTIAL
                        ) colorScheme.error else colorScheme.primary
                    )
                }
            }
            if (isLastRead) {
                Icon(
                    modifier = Modifier
                        .padding(start = 12.dp)
                        .size(24.dp),
                    painter = painterResource(R.drawable.target_24px),
                    tint = colorScheme.primary,
                    contentDescription = "last_read"
                )
            }
            if (isBookmarked) {
                Icon(
                    modifier = Modifier
                        .padding(start = 12.dp)
                        .size(24.dp),
                    painter = painterResource(R.drawable.star_24px),
                    tint = colorScheme.tertiary,
                    contentDescription = "linovelib_bookmark"
                )
            }
            if (!selectionMode &&
                (status == ChapterDownloadStatus.FAILED || status == ChapterDownloadStatus.PARTIAL)
            ) {
                IconButton(onClick = onRetry) {
                    Icon(
                        painter = painterResource(R.drawable.autorenew_24px),
                        contentDescription = stringResource(R.string.download_retry),
                        tint = colorScheme.error
                    )
                }
            } else {
                Icon(
                    modifier = Modifier
                        .padding(start = 12.dp)
                        .size(22.dp),
                    painter = painterResource(downloadStatusIcon(status)),
                    contentDescription = statusLabel,
                    tint = if (status == ChapterDownloadStatus.FAILED ||
                        status == ChapterDownloadStatus.PARTIAL
                    ) colorScheme.error else colorScheme.primary
                )
            }
        }
        DetailItemActionMenu(
            expanded = actionMenuExpanded,
            isVolume = false,
            onDismiss = { actionMenuExpanded = false },
            onDownload = onDownload,
            onMarkAsRead = onMarkAsRead,
            onMarkReadThrough = onMarkReadThrough,
            onMultiSelect = onMultiSelect
        )
    }
}
