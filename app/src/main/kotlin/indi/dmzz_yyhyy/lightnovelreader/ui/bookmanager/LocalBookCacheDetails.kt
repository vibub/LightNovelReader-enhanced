package indi.dmzz_yyhyy.lightnovelreader.ui.bookmanager

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.michaelbull.result.onErr
import com.github.michaelbull.result.onOk
import com.valentinilk.shimmer.shimmer
import indi.dmzz_yyhyy.lightnovelreader.R
import indi.dmzz_yyhyy.lightnovelreader.data.book.volumeChapterCountText
import indi.dmzz_yyhyy.lightnovelreader.data.storage.LocalBookClearTarget
import indi.dmzz_yyhyy.lightnovelreader.ui.components.BookInformationErrorCover
import indi.dmzz_yyhyy.lightnovelreader.ui.components.Cover
import indi.dmzz_yyhyy.lightnovelreader.ui.components.SectionHeader
import indi.dmzz_yyhyy.lightnovelreader.ui.components.rememberLoadingSkeletonShimmer
import indi.dmzz_yyhyy.lightnovelreader.utils.FileSizeUnit
import indi.dmzz_yyhyy.lightnovelreader.utils.formatSize
import indi.dmzz_yyhyy.lightnovelreader.utils.theme.Anim
import io.nightfish.lightnovelreader.api.identifier.Identifier

@Composable
internal fun LocalBookCacheDetails(
    item: LocalBookItem?,
    onDismiss: () -> Unit,
    onClear: (Identifier.Book, List<LocalBookClearTarget>) -> Unit,
    modifier: Modifier = Modifier,
    onOpenDetail: ((Identifier.Book) -> Unit)? = null
) {
    AnimatedContent(
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 14.dp),
        targetState = item,
        contentKey = { it?.id },
        transitionSpec = {
            (slideInVertically(
                initialOffsetY = { it / 3 },
                animationSpec = tween(250, easing = FastOutSlowInEasing)
            ) + fadeIn(tween(200, easing = FastOutSlowInEasing))) togetherWith
                (slideOutVertically(
                    targetOffsetY = { it / 3 },
                    animationSpec = tween(180, easing = FastOutSlowInEasing)
                ) + fadeOut(tween(150, easing = FastOutSlowInEasing)))
        },
        label = "infoBar"
    ) { displayedItem ->
        if (displayedItem == null) {
            Spacer(Modifier)
        } else {
            var isClearing by remember { mutableStateOf(false) }
            var clearTargets by remember { mutableStateOf(emptyList<LocalBookClearTarget>()) }
            var confirmClear by remember { mutableStateOf(false) }
            val isCurrent = item?.id == displayedItem.id

            fun cancelClear() {
                isClearing = false
                clearTargets = emptyList()
                confirmClear = false
            }

            val onBack: () -> Unit = {
                if (isClearing) cancelClear() else onDismiss()
            }
            BackHandler(enabled = isCurrent, onBack = onBack)

            LocalBookInfoCard(
                item = displayedItem,
                isClearing = isClearing,
                clearTargets = clearTargets,
                onBack = onBack,
                onToggleClearTarget = { target ->
                    clearTargets = if (target in clearTargets) clearTargets - target
                    else clearTargets + target
                },
                onEnterClear = { isClearing = true },
                onCancelClear = ::cancelClear,
                onConfirmClear = { confirmClear = true },
                primaryActionLabel = stringResource(
                    if (onOpenDetail == null) R.string.close else R.string.detail_title
                ),
                onPrimaryAction = {
                    if (onOpenDetail == null) onDismiss() else onOpenDetail(displayedItem.id)
                }
            )

            if (isCurrent && confirmClear) {
                ConfirmClearBookCache(
                    item = displayedItem,
                    targets = clearTargets,
                    onDismiss = { confirmClear = false },
                    onConfirm = {
                        onClear(displayedItem.id, clearTargets)
                        cancelClear()
                        onDismiss()
                    }
                )
            }
        }
    }
}

@Composable
private fun ConfirmClearBookCache(
    item: LocalBookItem,
    targets: List<LocalBookClearTarget>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(
                        R.string.local_book_clear_confirm_content,
                        formatSize(targets.sumOf(item::bytesOf))
                    )
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    targets.forEach { target ->
                        val label = stringResource(target.label)
                        val size = formatSize(item.bytesOf(target))
                        Text("• $label ($size)")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = targets.isNotEmpty()) {
                Text(stringResource(R.string.local_book_clear))
            }
        }
    )
}

private val LocalBookClearTarget.label: Int
    get() = when (this) {
        LocalBookClearTarget.VolumeAndChapterIndex -> R.string.local_book_clear_index
        LocalBookClearTarget.ChapterContent -> R.string.local_book_clear_content
        LocalBookClearTarget.ReadingRecord -> R.string.local_book_clear_reading
    }

@Composable
private fun LocalBookDetailSkeleton() {
    val baseColor = colorScheme.surfaceContainerHighest
    val shimmer = rememberLoadingSkeletonShimmer(
         baseColor = baseColor
    )
    val textShape = RoundedCornerShape(6.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(93.dp)
            .shimmer(shimmer),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(64.dp).height(93.dp).background(baseColor, RoundedCornerShape(8.dp)))
        Spacer(Modifier.width(16.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(Modifier.fillMaxWidth(0.86f).height(34.dp).background(baseColor, textShape))
            Box(Modifier.fillMaxWidth(0.46f).height(18.dp).background(baseColor, textShape))
            Box(Modifier.fillMaxWidth(0.58f).height(18.dp).background(baseColor, textShape))
        }
    }
}

@Composable
private fun LocalBookInfoCard(
    item: LocalBookItem,
    isClearing: Boolean,
    clearTargets: List<LocalBookClearTarget>,
    onBack: () -> Unit,
    onToggleClearTarget: (LocalBookClearTarget) -> Unit,
    onEnterClear: () -> Unit,
    onCancelClear: () -> Unit,
    onConfirmClear: () -> Unit,
    primaryActionLabel: String,
    onPrimaryAction: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 640.dp),
        shape = RoundedCornerShape(20.dp),
        color = colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    colors = IconButtonDefaults.outlinedIconButtonColors()
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.expand_circle_down_24px),
                        contentDescription = stringResource(R.string.close)
                    )
                }
                Text(
                    text = stringResource(R.string.local_book_info_title),
                    style = typography.displayMedium,
                    color = colorScheme.onSurface
                )
                Spacer(Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = typography.titleMedium,
                            fontWeight = FontWeight.W600
                        )
                        Text(
                            text = it.author,
                            style = typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = colorScheme.primary
                        )
                        Text(
                            text = volumeChapterCountText(item.volumeCount, item.chapterCount),
                            style = typography.bodyMedium,
                            color = colorScheme.secondary
                        )
                    }
                }?.onErr {
                    BookInformationErrorCover(
                        width = 64.dp,
                        height = 93.dp,
                        errorMessage = stringResource(R.string.error_data_source_generic)
                    )
                    Spacer(Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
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
                    }
                } ?: LocalBookDetailSkeleton()
            }
            AnimatedContent(
                targetState = isClearing,
                transitionSpec = {
                    Anim.fadeEnter() togetherWith Anim.fadeExit()
                },
                label = "LocalBookInfoContent"
            ) { clearing ->
                if (!clearing) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LocalBookInfoRow(
                            stringResource(R.string.local_book_info_book_information),
                            formatSize(
                                size = item.bookInformationBytes,
                                minUnit = FileSizeUnit.KB
                            )
                        )
                        LocalBookInfoRow(
                            stringResource(R.string.local_book_info_volume_index),
                            formatSize(
                                size = item.volumeBytes,
                                minUnit = FileSizeUnit.KB
                            )
                        )
                        LocalBookInfoRow(
                            stringResource(R.string.local_book_info_chapter_information),
                            formatSize(
                                size = item.chapterInformationBytes,
                                minUnit = FileSizeUnit.KB
                            )
                        )
                        LocalBookInfoRow(
                            stringResource(R.string.local_book_info_chapter_content),
                            formatSize(
                                size = item.chapterContentBytes + item.offlineContentBytes,
                                minUnit = FileSizeUnit.KB
                            )
                        )
                        LocalBookInfoRow(
                            stringResource(R.string.local_book_info_reading_record),
                            formatSize(
                                size = item.readingRecordBytes,
                                minUnit = FileSizeUnit.KB
                            )
                        )
                        HorizontalDivider(Modifier.padding(vertical = 3.dp))
                        LocalBookInfoRow(
                            stringResource(R.string.local_book_info_total),
                            formatSize(item.size),
                            emphasized = true
                        )
                    }
                } else {

                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        SectionHeader(
                            modifier = Modifier.padding(bottom = 8.dp),
                            text = stringResource(R.string.local_book_clear_options)
                        )
                        LocalBookClearTarget.entries.forEachIndexed { index, target ->
                            val interactionSource = remember { MutableInteractionSource() }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(
                                        interactionSource = interactionSource,
                                        onClick = { onToggleClearTarget(target) }
                                    )
                            ) {
                                Column(
                                    modifier = Modifier
                                        .padding(vertical = 4.dp)
                                        .weight(1f)
                                ) {
                                    Text(
                                        text = stringResource(target.label),
                                        style = typography.bodyLarge,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = formatSize(item.bytesOf(target)),
                                        style = typography.bodyMedium
                                    )
                                }
                                Checkbox(
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                    checked = target in clearTargets,
                                    onCheckedChange = { onToggleClearTarget(target) },
                                    interactionSource = interactionSource
                                )
                            }
                            if (index != LocalBookClearTarget.entries.size - 1) {
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isClearing) {
                    OutlinedButton(
                        onClick = onCancelClear,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(stringResource(R.string.cancel))
                    }

                    Button(
                        onClick = onConfirmClear,
                        enabled = clearTargets.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colorScheme.error,
                            contentColor = colorScheme.onError
                        )
                    ) {
                        Text(stringResource(R.string.local_book_clear))
                    }
                } else {
                    OutlinedButton(
                        onClick = onEnterClear,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(stringResource(R.string.local_book_clear))
                    }

                    Button(
                        onClick = onPrimaryAction,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colorScheme.primary,
                            contentColor = colorScheme.onPrimary
                        )
                    ) {
                        Text(primaryActionLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalBookInfoRow(
    label: String,
    value: String,
    emphasized: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = if (emphasized) typography.titleSmall else typography.bodyMedium,
            fontWeight = if (emphasized) FontWeight.W600 else null
        )
        Text(
            text = value,
            style = if (emphasized) typography.titleSmall else typography.bodyMedium,
            fontWeight = if (emphasized) FontWeight.W600 else null
        )
    }
}
