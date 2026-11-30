package indi.dmzz_yyhyy.lightnovelreader.ui.components

import android.content.Context
import android.net.Uri
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.imageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.crossfade
import coil3.request.transformations
import coil3.size.Dimension
import coil3.size.Size
import indi.dmzz_yyhyy.lightnovelreader.BuildConfig
import indi.dmzz_yyhyy.lightnovelreader.R
import indi.dmzz_yyhyy.lightnovelreader.data.image.ImageTransPostProcessingViewModel
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.net.linovelibUserMessage
import indi.dmzz_yyhyy.lightnovelreader.utils.network.UserAgentGenerator
import io.nightfish.lightnovelreader.api.content.component.WriteMode
import io.nightfish.lightnovelreader.api.image.ImagePostProcessingPipeline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val DEBUG_READER_IMAGE = false
private const val READER_IMAGE_LOG_TAG = "ReaderImageDbg"

internal object ReaderImageHeightCache {
    private const val MAX_READER_IMAGE_HEIGHT_CACHE_SIZE = 512
    private val cache = LruCache<String, Int>(MAX_READER_IMAGE_HEIGHT_CACHE_SIZE)

    private fun key(imageUri: String, widthPx: Int): String = "$widthPx:$imageUri"

    fun get(imageUri: String, widthPx: Int): Int? = synchronized(cache) {
        cache.get(key(imageUri, widthPx.coerceAtLeast(1)))
    }

    fun put(imageUri: String, widthPx: Int, heightPx: Int) {
        if (heightPx <= 0) return
        val key = key(imageUri, widthPx.coerceAtLeast(1))
        synchronized(cache) {
            if (cache.get(key) != heightPx) cache.put(key, heightPx)
        }
    }
}

@Suppress("SimplifyBooleanWithConstants")
private inline fun debugImageLog(message: () -> String) {
    if (BuildConfig.DEBUG && DEBUG_READER_IMAGE) Log.d(READER_IMAGE_LOG_TAG, message())
}

internal fun scaledReaderImageHeightPx(targetWidthPx: Int, sourceWidthPx: Int, sourceHeightPx: Int): Int? {
    if (targetWidthPx <= 0 || sourceWidthPx <= 0 || sourceHeightPx <= 0) return null
    return (targetWidthPx.toLong() * sourceHeightPx / sourceWidthPx).toInt().coerceAtLeast(1)
}

internal suspend fun preloadReaderImageHeight(
    context: Context,
    imageUri: Uri,
    widthPx: Int,
    header: Map<String, String> = emptyMap()
): Int? = withContext(Dispatchers.IO) {
    val targetWidthPx = widthPx.coerceAtLeast(1)
    val imageUriString = imageUri.toString()
    ReaderImageHeightCache.get(imageUriString, targetWidthPx)?.let { return@withContext it }
    val result = runCatching {
        val request = ImageRequest.Builder(context)
            .data(imageUri)
            .size(Size(targetWidthPx, Dimension.Undefined))
            .crossfade(false)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .interceptorCoroutineContext(Dispatchers.IO)
            .httpHeaders(NetworkHeaders.Builder().apply {
                header.forEach { (key, value) -> add(key, value) }
                if (header.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                    add("User-Agent", UserAgentGenerator.generate())
                }
            }.build())
            .build()
        context.imageLoader.execute(request)
    }.getOrElse { throwable ->
        if (throwable is CancellationException) throw throwable
        debugImageLog { "preloadFailed uri=${imageUri.shortForLog()} error=${throwable.localizedMessage}" }
        return@withContext null
    }
    when (result) {
        is SuccessResult -> {
            val heightPx = scaledReaderImageHeightPx(targetWidthPx, result.image.width, result.image.height)
                ?: return@withContext null
            ReaderImageHeightCache.put(imageUriString, targetWidthPx, heightPx)
            debugImageLog { "preloadSuccess uri=${imageUri.shortForLog()} height=$heightPx" }
            heightPx
        }
        is ErrorResult -> {
            debugImageLog { "preloadError uri=${imageUri.shortForLog()} error=${result.throwable.localizedMessage}" }
            null
        }
    }
}

private fun Uri.shortForLog(): String {
    val value = toString()
    return if (value.length <= 96) value else value.take(72) + "..." + value.takeLast(16)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ZoomableImage(
    imageUri: Uri,
    modifier: Modifier = Modifier,
    onViewImage: () -> Unit,
    placeholderHeight: Dp = 200.dp,
    header: Map<String, String>,
    orientation: WriteMode = WriteMode.Horizontal
) {
    val displayMetrics = LocalResources.current.displayMetrics
    val screenWidthPx = displayMetrics.widthPixels.coerceAtLeast(1)
    val screenHeightPx = displayMetrics.heightPixels.coerceAtLeast(1)
    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val crossSizePx = when (orientation) {
            WriteMode.Horizontal -> constraints.maxWidth.takeIf { constraints.hasBoundedWidth && it > 0 } ?: screenWidthPx
            WriteMode.VerticalLTR, WriteMode.VerticalRTL -> constraints.maxHeight
                .takeIf { constraints.hasBoundedHeight && it > 0 } ?: screenHeightPx
        }
        ZoomableImageContent(imageUri, onViewImage, placeholderHeight, header, orientation, crossSizePx, screenWidthPx)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ZoomableImageContent(
    imageUri: Uri,
    onViewImage: () -> Unit,
    placeholderHeight: Dp,
    header: Map<String, String>,
    orientation: WriteMode,
    crossSizePx: Int,
    preloadWidthPx: Int
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val imageUriString = remember(imageUri) { imageUri.toString() }
    var retryKey by remember { mutableIntStateOf(0) }
    var lastError by remember { mutableStateOf<String?>(null) }
    val imageTransPostProcessingViewModel = hiltViewModel<ImageTransPostProcessingViewModel>()
    val cachedImageHeightPx = remember(imageUriString, crossSizePx, orientation, preloadWidthPx) {
        if (orientation != WriteMode.Horizontal) null else ReaderImageHeightCache.get(imageUriString, crossSizePx)
            ?: ReaderImageHeightCache.get(imageUriString, preloadWidthPx)?.let { height ->
                scaledReaderImageHeightPx(crossSizePx, preloadWidthPx, height)
            }
    }
    val reservedMainSize = cachedImageHeightPx?.takeIf { it > 0 }?.let { with(density) { it.toDp() } }
        ?: placeholderHeight
    val request = remember(imageUri, header, retryKey, crossSizePx, orientation) {
        val transformations = imageTransPostProcessingViewModel.imageTransPostProcessingManager
            .getCoil3Transformations(ImagePostProcessingPipeline.imageComponent, imageUri)
        ImageRequest.Builder(context)
            .data(imageUri)
            .size(when (orientation) {
                WriteMode.Horizontal -> Size(crossSizePx, Dimension.Undefined)
                WriteMode.VerticalLTR, WriteMode.VerticalRTL -> Size(Dimension.Undefined, crossSizePx)
            })
            .transformations(transformations)
            .crossfade(false)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .interceptorCoroutineContext(Dispatchers.Default)
            .listener(
                onSuccess = { _, _ -> lastError = null },
                onError = { _, result ->
                    lastError = result.throwable.linovelibUserMessage(context.resources)
                        ?: context.resources.getString(R.string.image_load_failed)
                }
            )
            .httpHeaders(NetworkHeaders.Builder().apply {
                header.forEach { (key, value) -> add(key, value) }
                if (header.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                    add("User-Agent", UserAgentGenerator.generate())
                }
            }.build())
            .build()
    }
    val painter = key(retryKey) { rememberAsyncImagePainter(model = request) }
    val state by painter.state.collectAsState()
    if (DEBUG_READER_IMAGE) {
        LaunchedEffect(state::class.simpleName, retryKey) {
            debugImageLog { "state uri=${imageUri.shortForLog()} retry=$retryKey state=${state::class.simpleName}" }
        }
    }
    val placeholderModifier = when (orientation) {
        WriteMode.Horizontal -> Modifier.fillParentAxis(width = true, size = reservedMainSize)
        WriteMode.VerticalLTR, WriteMode.VerticalRTL -> Modifier.fillParentAxis(width = false, size = placeholderHeight)
    }
    Box(contentAlignment = Alignment.Center) {
        when (state) {
            is AsyncImagePainter.State.Success -> {
                val success = state as AsyncImagePainter.State.Success
                val imageMainSizePx = when (orientation) {
                    WriteMode.Horizontal -> scaledReaderImageHeightPx(crossSizePx, success.result.image.width, success.result.image.height)
                    WriteMode.VerticalLTR, WriteMode.VerticalRTL -> scaledReaderImageHeightPx(crossSizePx, success.result.image.height, success.result.image.width)
                }
                val imageMainSize = imageMainSizePx?.let { with(density) { it.toDp() } } ?: reservedMainSize
                val imageModifier = when (orientation) {
                    WriteMode.Horizontal -> Modifier.width(with(density) { crossSizePx.toDp() }).height(imageMainSize)
                    WriteMode.VerticalLTR, WriteMode.VerticalRTL -> Modifier.width(imageMainSize).height(with(density) { crossSizePx.toDp() })
                }.pointerInput(onViewImage) {
                    awaitPointerEventScope {
                        val longPressMillis = 380L
                        val twoFingerTapMaxMillis = 280L
                        val slop = viewConfiguration.touchSlop
                        while (true) {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val t0 = down.uptimeMillis
                            var twoFingerClick = false
                            val starts = linkedMapOf(down.id to down.position)
                            var maxMove = 0f
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                pressed.forEach { change ->
                                    if (!starts.containsKey(change.id)) starts[change.id] = change.position
                                    val start = starts.getValue(change.id)
                                    maxMove = maxOf(maxMove, kotlin.math.hypot(change.position.x - start.x, change.position.y - start.y))
                                }
                                if (!twoFingerClick && pressed.size >= 2) twoFingerClick = true
                                if (!twoFingerClick) {
                                    val now = event.changes.firstOrNull { it.id == down.id }?.uptimeMillis ?: t0
                                    if (now - t0 >= longPressMillis && maxMove <= slop) {
                                        event.changes.forEach { it.consume() }
                                        onViewImage()
                                        break
                                    }
                                }
                                if (pressed.isEmpty()) {
                                    val elapsed = (event.changes.maxOfOrNull { it.uptimeMillis } ?: t0) - t0
                                    if (twoFingerClick && elapsed <= twoFingerTapMaxMillis && maxMove <= slop) {
                                        event.changes.forEach { it.consume() }
                                        onViewImage()
                                    }
                                    break
                                }
                            }
                        }
                    }
                }.onGloballyPositioned {
                    if (orientation == WriteMode.Horizontal) {
                        val heightPx = imageMainSizePx ?: it.size.height
                        if (heightPx > 0) ReaderImageHeightCache.put(imageUriString, crossSizePx, heightPx)
                    }
                }
                Image(
                    painter = success.painter,
                    contentDescription = null,
                    contentScale = when (orientation) {
                        WriteMode.Horizontal -> ContentScale.FillWidth
                        WriteMode.VerticalLTR, WriteMode.VerticalRTL -> ContentScale.FillHeight
                    },
                    modifier = imageModifier.align(Alignment.Center)
                )
            }
            is AsyncImagePainter.State.Error -> Column(
                modifier = placeholderModifier.padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.release_alert_24px),
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = colorScheme.secondary
                )
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.image_load_failed), style = typography.labelLarge)
                lastError?.let { Text(it, style = typography.labelMedium, color = colorScheme.error) }
                Spacer(Modifier.height(8.dp))
                Button(onClick = { retryKey++; lastError = null }) { Text(stringResource(R.string.retry)) }
            }
            else -> Box(placeholderModifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
}

private fun Modifier.fillParentAxis(width: Boolean, size: Dp): Modifier = if (width) {
    this.fillMaxWidth().height(size)
} else {
    this.width(size).fillMaxHeight()
}
