package indi.dmzz_yyhyy.lightnovelreader.ui.bookmanager

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarDefaults.VibrantFloatingActionButton
import androidx.compose.material3.FloatingToolbarHorizontalFabPosition
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.valentinilk.shimmer.shimmer
import indi.dmzz_yyhyy.lightnovelreader.ui.components.rememberLoadingSkeletonShimmer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.michaelbull.result.onErr
import com.github.michaelbull.result.onOk
import indi.dmzz_yyhyy.lightnovelreader.R
import indi.dmzz_yyhyy.lightnovelreader.ui.components.Cover
import indi.dmzz_yyhyy.lightnovelreader.ui.components.BookInformationErrorCover
import indi.dmzz_yyhyy.lightnovelreader.ui.components.EmptyPage
import indi.dmzz_yyhyy.lightnovelreader.ui.home.bookshelf.home.TagChip
import indi.dmzz_yyhyy.lightnovelreader.utils.formTime
import indi.dmzz_yyhyy.lightnovelreader.utils.formatSize
import kotlin.math.roundToInt

@Composable
fun LocalBookManagerContent(
    uiState: LocalBookManagerUiState
) {
    var deleteDialogVisible by remember { mutableStateOf(false) }
    var infoItem by remember { mutableStateOf<LocalBookItem?>(null) }
    var indexOnlyCollapsed by rememberSaveable { mutableStateOf(true) }
    val list = when (uiState.sort) {
        LocalBookSort.Size -> uiState.bookList.sortedBy { it.size }
        LocalBookSort.LastRead -> uiState.bookList.sortedBy { it.lastReadTime }
        LocalBookSort.ChapterCount -> uiState.bookList.sortedBy { it.chapterCount }
    }.let {
        if (uiState.sortReverse) it.reversed() else it
    }
    val contentList = remember(list) { list.filter(LocalBookItem::hasChapterContent) }
    val indexOnlyList = remember(list) { list.filterNot(LocalBookItem::hasChapterContent) }
    val shownInfoItem = remember(uiState.bookList, infoItem) {
        infoItem?.let { current ->
            uiState.bookList.firstOrNull { it.id == current.id } ?: current
        }
    }
    LaunchedEffect(uiState.isSelecting) {
        if (uiState.isSelecting) infoItem = null
    }
    if (uiState.isLoading && uiState.bookList.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 48.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator()
        }
        return
    }
    if (uiState.bookList.isEmpty()) {
        EmptyPage(
            modifier = Modifier.navigationBarsPadding(),
            icon = painterResource(id = R.drawable.menu_book_24px),
            title = stringResource(R.string.book_manager_empty_title),
            description = stringResource(R.string.book_manager_empty_description)
        )
        return
    }
    if (deleteDialogVisible) {
        AlertDialog(
            onDismissRequest = { deleteDialogVisible = false },
            title = { Text(stringResource(R.string.book_manager_delete_cache_title)) },
            text = { Text(stringResource(R.string.book_manager_delete_cache_content)) },
            dismissButton = {
                TextButton(onClick = { deleteDialogVisible = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteDialogVisible = false
                        uiState.deleteSelected()
                    },
                    enabled = uiState.selectedIds.isNotEmpty() && !uiState.isDeleting
                ) {
                    Text(
                        if (uiState.isDeleting) stringResource(R.string.processing)
                        else stringResource(R.string.confirm)
                    )
                }
            }
        )
    }
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = 4.dp,
                bottom = when {
                    uiState.isSelecting -> 96.dp
                    shownInfoItem != null -> 320.dp
                    else -> 0.dp
                }
            )
        ) {
            if (contentList.isNotEmpty()) {
                item {
                    Text(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        text = stringResource(R.string.local_books),
                        style = typography.bodyLarge,
                        fontWeight = FontWeight.W600
                    )
                }
            }
            items(
                items = contentList,
                key = { "book_${it.id}" }
            ) { item ->
                LocalBookRow(
                    modifier = Modifier.animateItem(),
                    item = item,
                    uiState = uiState,
                    onToggleInfo = {
                        infoItem = if (infoItem?.id == item.id) null else item
                    }
                )
            }
            if (indexOnlyList.isNotEmpty()) {
                stickyHeader(key = "index_only_header") {
                    CollapseHeader(
                        icon = painterResource(R.drawable.menu_book_24px),
                        title = stringResource(
                            R.string.book_manager_group_index_only,
                            indexOnlyList.size
                        ),
                        expanded = !indexOnlyCollapsed,
                        onToggleExpand = { indexOnlyCollapsed = !indexOnlyCollapsed }
                    )
                }
                if (!indexOnlyCollapsed) {
                    items(
                        items = indexOnlyList,
                        key = { "index_only_${it.id}" }
                    ) { item ->
                        LocalBookRow(
                            modifier = Modifier.animateItem(),
                            item = item,
                            uiState = uiState,
                            onToggleInfo = {
                                infoItem = if (infoItem?.id == item.id) null else item
                            }
                        )
                    }
                }
                item {
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
        LocalBookCacheDetails(
            modifier = Modifier.align(Alignment.BottomCenter),
            item = shownInfoItem,
            onDismiss = { infoItem = null },
            onClear = uiState.clearBookData,
            onOpenDetail = uiState.openBookDetailScreen
        )
        AnimatedVisibility(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 14.dp),
            visible = uiState.isSelecting,
            enter = slideInVertically(
                initialOffsetY = { it / 4 },
                animationSpec = tween(250, easing = FastOutSlowInEasing)
            ) + fadeIn(tween(200, easing = FastOutSlowInEasing)),
            exit = slideOutVertically(
                targetOffsetY = { it / 4 },
                animationSpec = tween(200, easing = FastOutSlowInEasing)
            ) + fadeOut(tween(150, easing = FastOutSlowInEasing))
        ) {
            val vibrantColors = FloatingToolbarDefaults.vibrantFloatingToolbarColors()

            HorizontalFloatingToolbar(
                expanded = true,
                floatingActionButtonPosition = FloatingToolbarHorizontalFabPosition.Start,
                floatingActionButton = {
                    VibrantFloatingActionButton(
                        onClick = uiState.exitSelection
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.close_24px),
                            contentDescription = "close"
                        )
                    }
                },
                colors = vibrantColors,
                content = {
                    IconButton(uiState.selectAll) {
                        Icon(
                            painter = painterResource(id = R.drawable.select_all_24px),
                            contentDescription = "select_all"
                        )
                    }
                    IconButton({ deleteDialogVisible = true }) {
                        Icon(
                            painter = painterResource(id = R.drawable.delete_forever_24px),
                            contentDescription = "delete"
                        )
                    }
                }
            )
        }
    }
}

@Composable
internal fun CollapseHeader(
    icon: Painter,
    title: String,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colorScheme.background)
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onToggleExpand)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            modifier = Modifier.width(20.dp),
            painter = icon,
            contentDescription = null,
            tint = colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = typography.titleSmall,
            fontWeight = FontWeight.W600
        )
        val rotation by animateFloatAsState(if (expanded) 0f else 180f, label = "rotation")
        Icon(
            modifier = Modifier.graphicsLayer { rotationZ = rotation },
            painter = painterResource(R.drawable.keyboard_arrow_up_24px),
            contentDescription = null,
            tint = colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LocalBookListItemSkeleton() {
    val shimmer = rememberLoadingSkeletonShimmer()
    val baseColor = colorScheme.surfaceContainerLow
    val roundCorner = RoundedCornerShape(4.dp)

    Row(
        modifier = Modifier.fillMaxWidth().height(93.dp).shimmer(shimmer),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(64.dp).height(93.dp).background(baseColor, RoundedCornerShape(8.dp)))
        Spacer(Modifier.width(16.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(Modifier.fillMaxWidth(0.85f).height(24.dp).background(baseColor, roundCorner))
            Box(Modifier.fillMaxWidth(0.4f).height(16.dp).background(baseColor, roundCorner))
            Box(Modifier.fillMaxWidth(0.3f).height(16.dp).background(baseColor, roundCorner))
        }
    }
}

@Composable
private fun LocalBookRow(
    modifier: Modifier = Modifier,
    item: LocalBookItem,
    uiState: LocalBookManagerUiState,
    onToggleInfo: () -> Unit
) {
    val progress by animateFloatAsState(
        targetValue = if (uiState.isSelecting) 1f else 0f,
        animationSpec = tween(
            durationMillis = 220,
            easing = FastOutSlowInEasing
        ),
        label = "selectionProgress"
    )

    val roundedCorner = RoundedCornerShape(10.dp)
    val sideSlotWidth = 48.dp
    val density = LocalDensity.current
    val sideSlotPx = with(density) { sideSlotWidth.roundToPx() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(roundedCorner)
            .combinedClickable(
                onClick = {
                    if (uiState.isSelecting) {
                        uiState.toggleSelect(item.id)
                    } else {
                        uiState.openBookDetailScreen(item.id)
                    }
                },
                onLongClick = {
                    uiState.enterSelection(item.id)
                }
            )
            .padding(vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = sideSlotWidth)
                .offset {
                    IntOffset(
                        x = (sideSlotPx * progress).roundToInt(),
                        y = 0
                    )
                },
            verticalAlignment = Alignment.CenterVertically
        ) {
            val result by item.bookInformationFlow.collectAsStateWithLifecycle(null)
            result?.onOk {
                Cover(
                    width = 64.dp,
                    height = 93.dp,
                    uri = it.coverUri,
                    title = it.title
                )

                Spacer(Modifier.width(16.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = it.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = typography.titleMedium,
                        fontWeight = FontWeight.W600
                    )
                    Text(
                        text = formatSize(item.size),
                        style = typography.bodyMedium,
                        color = colorScheme.secondary
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TagChip(painterResource(R.drawable.update_24px))
                        Text(
                            text = if (item.lastReadTime != null) formTime(item.lastReadTime)
                            else stringResource(R.string.book_manager_no_local_reading_record),
                            style = typography.bodyMedium,
                            color = colorScheme.secondary
                        )
                    }
                }
            }?.onErr { error ->
                BookInformationErrorCover(
                    width = 64.dp,
                    height = 93.dp,
                    errorMessage = error.message.ifEmpty { stringResource(R.string.error_data_source_generic) }
                )
                Spacer(Modifier.width(16.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.error_book_title),
                        style = typography.titleMedium,
                        fontWeight = FontWeight.W600,
                        color = colorScheme.onBackground
                    )
                    Text(
                        text = stringResource(R.string.error_book_info),
                        style = typography.bodyMedium,
                        color = colorScheme.secondary
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = formatSize(item.size),
                            style = typography.bodyMedium,
                            color = colorScheme.secondary
                        )
                        TagChip(painterResource(R.drawable.update_24px))
                        Text(
                            text = if (item.lastReadTime != null) formTime(item.lastReadTime)
                            else stringResource(R.string.book_manager_no_local_reading_record),
                            style = typography.bodyMedium,
                            color = colorScheme.secondary
                        )
                    }
                }
            } ?: LocalBookListItemSkeleton()
        }

        if (progress > 0.001f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(sideSlotWidth),
                contentAlignment = Alignment.Center
            ) {
                Checkbox(
                    checked = item.id in uiState.selectedIds,
                    onCheckedChange = {
                        uiState.toggleSelect(item.id)
                    },
                    modifier = Modifier.graphicsLayer {
                        alpha = progress
                        scaleX = 0.85f + 0.15f * progress
                        scaleY = 0.85f + 0.15f * progress
                        translationX = -sideSlotPx * 0.35f * (1f - progress)
                    }
                )
            }
        }

        if (progress < 0.999f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(sideSlotWidth),
                contentAlignment = Alignment.Center
            ) {
                IconButton(
                    onClick = onToggleInfo,
                    modifier = Modifier.graphicsLayer {
                        val p = 1f - progress
                        alpha = p
                        scaleX = 0.85f + 0.15f * p
                        scaleY = 0.85f + 0.15f * p
                        translationX = sideSlotPx * 0.35f * progress
                    }
                ) {
                    Icon(
                        painter = painterResource(R.drawable.info_24px),
                        tint = colorScheme.onSurfaceVariant,
                        contentDescription = "info"
                    )
                }
            }
        }
    }
}
