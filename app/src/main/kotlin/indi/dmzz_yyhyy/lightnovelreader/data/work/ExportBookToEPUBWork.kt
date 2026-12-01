package indi.dmzz_yyhyy.lightnovelreader.data.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.github.michaelbull.result.andThen
import com.github.michaelbull.result.coroutines.coroutineBinding
import com.github.michaelbull.result.onErr
import com.github.michaelbull.result.onOk
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import indi.dmzz_yyhyy.lightnovelreader.R
import indi.dmzz_yyhyy.lightnovelreader.data.book.BookRepository
import indi.dmzz_yyhyy.lightnovelreader.data.content.ContentComponentRepository
import indi.dmzz_yyhyy.lightnovelreader.data.download.DownloadProgressRepository
import indi.dmzz_yyhyy.lightnovelreader.data.download.DownloadType
import indi.dmzz_yyhyy.lightnovelreader.data.download.MutableDownloadItem
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.LightNovelReaderDatabase
import indi.dmzz_yyhyy.lightnovelreader.data.text.TextProcessingRepository
import indi.dmzz_yyhyy.lightnovelreader.data.web.proxy.ProxyWebBookDataSource
import indi.dmzz_yyhyy.lightnovelreader.ui.book.detail.ExportType
import indi.dmzz_yyhyy.lightnovelreader.utils.DefaultBookCoverRenderer
import indi.dmzz_yyhyy.lightnovelreader.utils.network.ImageDownloader
import io.nightfish.lightnovelreader.api.book.BookInformation
import io.nightfish.lightnovelreader.api.book.BookVolumes
import io.nightfish.lightnovelreader.api.book.ChapterContent
import io.nightfish.lightnovelreader.api.book.ChapterInformation
import io.nightfish.lightnovelreader.api.book.Volume
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.potatoepub.builder.ChapterBuilder
import io.nightfish.potatoepub.builder.EpubBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.dom4j.Element
import java.io.File
import java.io.FileInputStream
import java.time.LocalDateTime

@HiltWorker
class ExportBookToEPUBWork @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val database: LightNovelReaderDatabase,
    private val bookRepository: BookRepository,
    private val textProcessingRepository: TextProcessingRepository,
    private val downloadProgressRepository: DownloadProgressRepository,
    private val contentComponentRepository: ContentComponentRepository
) : CoroutineWorker(appContext, workerParams) {
    companion object {
        fun ofId(id: Identifier.Book): String = "export_to_epub:$id"
        private const val TAG = "ExportEPUB"
    }

    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private var notification: Notification? = null
    private var includeImages = true
    private var imageHeader: Map<String, String> = emptyMap()

    private var totalChapters = 0
    private var processedChapters = 0
    private var currentVolumeTitle = ""
    private var currentChapterTitle = ""

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "BookEpubExport",
                applicationContext.getString(R.string.epub_export_notification_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            )
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun showProgressNotification(bookId: Identifier.Book) {
        notification = NotificationCompat.Builder(applicationContext, "BookEpubExport")
            .setContentTitle(
                applicationContext.getString(
                    R.string.export_book_started,
                    inputData.getString("title") ?: ""
                )
            )
            .setContentText(applicationContext.getString(R.string.epub_export_notification_preparing))
            .setSmallIcon(R.drawable.file_export_24px)
            .setProgress(100, 0, true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        notificationManager.notify(bookId.hashCode(), notification)
    }

    private fun updateFailureNotification(bookId: Identifier.Book? = null) {

        notification = NotificationCompat.Builder(applicationContext, "BookEpubExport")
            .setContentTitle(
                applicationContext.getString(
                    R.string.export_book_started,
                    inputData.getString("title") ?: ""
                )
            )
            .setContentText(applicationContext.getString(R.string.epub_export_notification_failed))
            .setSmallIcon(R.drawable.file_export_24px)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setProgress(0, 0, false)
            .setAutoCancel(true)
            .build()

        notificationManager.notify(bookId?.hashCode() ?: id.hashCode(), notification)
    }

    private fun updateCompletionNotification(bookId: Identifier.Book) {
        notification = NotificationCompat.Builder(applicationContext, "BookEpubExport")
            .setContentTitle(
                applicationContext.getString(
                    R.string.export_book_started,
                    inputData.getString("title") ?: ""
                )
            )
            .setContentText(applicationContext.getString(R.string.epub_export_notification_success))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSmallIcon(R.drawable.file_export_24px)
            .setProgress(0, 0, false)
            .setAutoCancel(true)
            .build()

        notificationManager.notify(bookId.hashCode(), notification)
    }

    private fun buildProgressNotification(
        bookId: Identifier.Book,
        progress: Int,
        stage: String
    ) {
        val text = "$stage $currentVolumeTitle / $currentChapterTitle"

        if (notification == null) {
            notification = NotificationCompat.Builder(applicationContext, "BookEpubExport")
                .setContentTitle(
                    applicationContext.getString(
                        R.string.export_book_started,
                        inputData.getString("title") ?: ""
                    )
                )
                .setSmallIcon(R.drawable.file_export_24px)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
        }

        notification = NotificationCompat.Builder(applicationContext, "BookEpubExport")
            .setContentTitle(
                applicationContext.getString(
                    R.string.export_book_started,
                    inputData.getString("title") ?: ""
                ) + " ($progress%)"
            )
            .setContentText(text)
            .setSmallIcon(R.drawable.file_export_24px)
            .setProgress(100, progress, false)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        notificationManager.notify(bookId.hashCode(), notification)
    }

    private suspend fun resolveLegacyBookId(
        rawBookId: String,
        volumeIds: List<String>,
        title: String?
    ): Identifier.Book? {
        // 旧任务不记录书源。只使用迁移后的本地记录，不用当前选择的书源猜测归属。
        val bookIds = database.dataSourceDao().getAll().map { it.id.child(Identifier::Book, rawBookId) }
        val books = database.bookInformationDao().getByIds(bookIds).filter { book ->
            // 入队时使用的是详情页显示的标题，可能经过简繁转换或格式化。
            title.isNullOrBlank() || book.title == title ||
                textProcessingRepository.processBookInformation { book }.title == title
        }
        if (books.size <= 1 || volumeIds.isEmpty()) return books.singleOrNull()?.id

        val volumesByBook = database.bookVolumesDao().getVolumeEntitiesByBookIds(books.map { it.id })
            .groupBy({ it.bookId }, { it.volumeId.id })
        return books.singleOrNull { volumesByBook[it.id]?.containsAll(volumeIds) == true }?.id
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val tempDir = applicationContext.cacheDir.resolve("epub").resolve(id.toString())
        try {
            export(tempDir)
        } finally {
            // 各卷共用已下载的图片，等整个任务结束后再清理。
            tempDir.deleteRecursively()
        }
    }

    private suspend fun export(tempDir: File): Result {
        createNotificationChannel()
        val rawBookId = inputData.getString("bookId")?.takeIf(String::isNotBlank)
            ?: return Result.failure()
        val exportType = ExportType.entries.firstOrNull { it.name == inputData.getString("exportType") }
            ?: return Result.failure()
        val fileUri = inputData.getString("uri")?.let(Uri::parse) ?: return Result.failure()
        val selectedVolumeRaw = inputData.getString("selectedVolume")
        val legacy = !rawBookId.startsWith("book:")
        val legacyVolumeIds = if (legacy && exportType == ExportType.VOLUMES) {
            selectedVolumeRaw.orEmpty().split(',').filter(String::isNotBlank)
        } else emptyList()
        val bookId = if (legacy) {
            resolveLegacyBookId(rawBookId, legacyVolumeIds, inputData.getString("title"))
        } else {
            runCatching { Identifier.parseAs<Identifier.Book>(rawBookId) }.getOrNull()
                ?.takeUnless { it == Identifier.ALL_BOOKS }
        }
        if (bookId == null) {
            Log.w(TAG, "Cannot resolve EPUB export book identifier: $rawBookId")
            updateFailureNotification()
            return Result.failure()
        }
        val selectedVolumes = if (exportType == ExportType.BOOK) emptySet() else runCatching {
            if (legacy) {
                legacyVolumeIds.map { Identifier.Volume(bookId.namespace, it) }.toSet()
            } else {
                Json.decodeFromString(ListSerializer(Identifier.Volume.Serializer), selectedVolumeRaw.orEmpty()).toSet()
            }
        }.getOrNull()
        if (selectedVolumes == null || (exportType == ExportType.VOLUMES && selectedVolumes.isEmpty()) ||
            selectedVolumes.any { it.namespace != bookId.namespace }
        ) {
            Log.w(TAG, "Invalid EPUB export volume selection for $bookId")
            updateFailureNotification(bookId)
            return Result.failure()
        }
        showProgressNotification(bookId)
        includeImages = inputData.getBoolean("includeImages", true)
        val dataSource = bookRepository.findDataSourceForBook(bookId)
        imageHeader = dataSource?.imageHeader.orEmpty()
        Log.d(TAG, "start export bookId=$bookId type=$exportType includeImages=$includeImages selectedVolume=$selectedVolumes")
        val cover = tempDir.resolve("cover.jpg")
            .also {
                if (it.exists()) it.delete()
            }
        val downloadItem = MutableDownloadItem(
            DownloadType.EPUB_EXPORT,
            bookId,
            bookRepository.getBookInformationFlow(bookId),
            workId = id
        )
        downloadProgressRepository.addExportItem(downloadItem)
        val tasks = mutableListOf<ImageDownloader.Task>()

        bookRepository.getBookInformationFlow(bookId).last()
            .andThen { bookInformation ->
                bookRepository.getBookVolumesFlow(bookId).last()
                    .andThen { bookVolumes ->
                        val bookContentMap = mutableMapOf<Identifier.Chapter, ChapterContent>()
                        downloadItem.progress = 0f
                        val volumesToProcess = when (exportType) {
                            ExportType.BOOK -> bookVolumes.volumes
                            ExportType.VOLUMES -> bookVolumes.volumes.filter { it.volumeId in selectedVolumes }
                        }
                        if (exportType == ExportType.VOLUMES &&
                            (volumesToProcess.isEmpty() || legacy && volumesToProcess.size != selectedVolumes.size)
                        ) {
                            updateFailureNotification(bookId)
                            downloadItem.progress = -1f
                            return Result.failure()
                        }

                        totalChapters = volumesToProcess.sumOf { it.chapters.size }
                        processedChapters = 0
                        coroutineBinding {
                            volumesToProcess.forEach { volume ->
                                currentVolumeTitle = volume.volumeTitle

                                volume.chapters.forEach {
                                    currentChapterTitle = it.title
                                    Log.d(TAG, " - load chapter=${it.title} id=${it.id}")

                                    bookContentMap[it.id] = bookRepository.getChapterContentFlow(
                                        chapterId = it.id,
                                        bookId = bookId,
                                    ).last().bind()

                                    processedChapters++
                                    val progress =
                                        (processedChapters.toFloat() / totalChapters * 50).toInt()
                                    buildProgressNotification(
                                        bookId,
                                        progress,
                                        applicationContext.getString(
                                            R.string.epub_export_notification_stage_chapters,
                                            processedChapters,
                                            totalChapters
                                        )
                                    )
                                    downloadItem.progress = progress / 100f
                                }
                            }
                        }.onOk {
                            return when (exportType) {
                                ExportType.BOOK -> bookToEPUB(
                                    bookInformation,
                                    bookVolumes,
                                    bookContentMap,
                                    tempDir,
                                    tasks,
                                    bookVolumes.volumes.size,
                                    bookId,
                                    downloadItem,
                                    cover,
                                    fileUri
                                )

                                ExportType.VOLUMES -> volumesToEPUB(
                                    selectedVolumes,
                                    bookInformation,
                                    bookVolumes,
                                    bookContentMap,
                                    tempDir,
                                    tasks,
                                    bookVolumes.volumes.size,
                                    bookId,
                                    downloadItem,
                                    cover,
                                    fileUri,
                                    dataSource
                                )
                            }
                        }
                    }
            }.onErr {
                updateFailureNotification(bookId)
                downloadItem.progress = -1f
                return Result.failure()
            }

        return Result.success()
    }

    private suspend fun volumesToEPUB(
        selectedVolume: Set<Identifier.Volume>,
        bookInformation: BookInformation,
        bookVolumes: BookVolumes,
        bookContentMap: MutableMap<Identifier.Chapter, ChapterContent>,
        tempDir: File,
        tasks: MutableList<ImageDownloader.Task>,
        volumesCount: Int,
        bookId: Identifier.Book,
        downloadItem: MutableDownloadItem,
        cover: File,
        fileUri: Uri,
        dataSource: ProxyWebBookDataSource?
    ): Result = withContext(Dispatchers.IO) {
        Log.d(TAG, "export volumes=$selectedVolume")
        val epubMap = mutableMapOf<String, EpubBuilder>()
        if (bookInformation.coverUri == Uri.EMPTY) {
            DefaultBookCoverRenderer.writeTo(
                applicationContext,
                cover,
                bookInformation.title
            )
        }
        for ((currentVolumeIndex, volume) in bookVolumes.volumes.withIndex()) {
            if (!selectedVolume.contains(volume.volumeId)) continue

            Log.d(TAG, "build volume=${volume.volumeTitle}")
            val epub = EpubBuilder().apply {
                title = volume.volumeTitle
                modifier = LocalDateTime.now()
                creator = bookInformation.author
                description = bookInformation.description
                publisher = bookInformation.publishingHouse
                if (currentVolumeIndex == 0) {
                    cover(cover)
                    if (bookInformation.coverUri != Uri.EMPTY) {
                        tasks.add(
                            ImageDownloader.Task(
                                file = cover,
                                uri = bookInformation.coverUri,
                                header = imageHeader
                            ) { finalFile, format ->
                                renameResource(
                                    oldHref = "cover.jpg",
                                    newHref = "cover.${format.extension}",
                                    id = "cover",
                                    file = finalFile,
                                    mediaType = format.mediaType
                                )
                            }
                        )
                    }
                } else {
                    val url = runCatching {
                        dataSource?.getCoverUriInVolume(
                            bookId,
                            volume,
                            bookContentMap,
                            applicationContext
                        )
                    }.getOrNull()
                    if (url == null) {
                        cover(cover)
                    } else {
                        val image = tempDir.resolve(url.hashCode().toString() + ".jpg")
                        cover(image)
                        tasks.add(
                            ImageDownloader.Task(
                                file = image,
                                uri = url,
                                header = imageHeader
                            ) { finalFile, format ->
                                renameResource(
                                    oldHref = "cover.jpg",
                                    newHref = "cover.${format.extension}",
                                    id = "cover",
                                    file = finalFile,
                                    mediaType = format.mediaType
                                )
                            }
                        )
                    }
                }
                val progressForVolume = (30 * currentVolumeIndex) / volumesCount
                downloadItem.progress = (20f + progressForVolume) / 100f
                for (chapterInformation in volume.chapters) {
                    Log.d(TAG, "pack chapter=${chapterInformation.title}")
                    chapter {
                        packChapter(chapterInformation, bookContentMap, tempDir, tasks, this@apply)
                    }
                }
            }
            epubMap[volume.volumeTitle] = epub
        }

        Log.d(TAG, "image tasks size=${tasks.size}")
        val imageDownloader = ImageDownloader(
            context = applicationContext,
            tasks = tasks,
            onProgress = { current, total ->
                val progress = 50 + (current.toFloat() / total * 40).toInt()
                Log.d(TAG, "image download progress=$current/$total")

                buildProgressNotification(
                    bookId,
                    progress,
                    applicationContext.getString(
                        R.string.epub_export_notification_stage_images,
                        current,
                        total
                    )
                )

                downloadItem.progress = progress / 100f
            }
        )

        if (async { imageDownloader.run() }.await() == Result.failure()) {
            downloadItem.progress = -1f
            return@withContext Result.failure()
        }

        val folder = DocumentFile.fromTreeUri(applicationContext, fileUri)
        if (folder == null) {
            downloadItem.progress = -1f
            return@withContext Result.failure()
        }
        for (epub in epubMap.entries) {
            Log.d(TAG, "save epub=${epub.key}")
            val epubUri = folder.createFile(
                "application/epub+zip",
                "${bookInformation.title} ${epub.key}.epub"
            )?.uri
            if (epubUri == null) {
                downloadItem.progress = -1f
                return@withContext Result.failure()
            }
            val result = saveEpub(
                bookId,
                downloadItem,
                tempDir,
                epub.value,
                epubUri
            )
            if (result == Result.failure()) {
                downloadItem.progress = -1f
                return@withContext Result.failure()
            }
        }

        updateCompletionNotification(bookId)
        return@withContext Result.success()
    }

    private suspend fun bookToEPUB(
        bookInformation: BookInformation,
        bookVolumes: BookVolumes,
        bookContentMap: MutableMap<Identifier.Chapter, ChapterContent>,
        tempDir: File,
        tasks: MutableList<ImageDownloader.Task>,
        volumesCount: Int,
        bookId: Identifier.Book,
        downloadItem: MutableDownloadItem,
        cover: File,
        fileUri: Uri
    ): Result = withContext(Dispatchers.IO) {
        Log.d(TAG, "export full book")

        var currentVolumeIndex = 0
        val epub = EpubBuilder().apply {
            title = bookInformation.title
            modifier = LocalDateTime.now()
            creator = bookInformation.author
            description = bookInformation.description
            publisher = bookInformation.publishingHouse

            bookVolumes.volumes.forEach { volume ->
                Log.d(TAG, "pack volume=${volume.volumeTitle}")
                chapter {
                    packVolume(volume, bookContentMap, tempDir, tasks, this@apply)
                }
                currentVolumeIndex++
                val progressForVolume = (30 * currentVolumeIndex) / volumesCount
                downloadItem.progress = (20f + progressForVolume) / 100f
            }
            if (bookInformation.coverUri == Uri.EMPTY) {
                DefaultBookCoverRenderer.writeTo(
                    applicationContext,
                    cover,
                    bookInformation.title
                )
            } else {
                tasks.add(
                    ImageDownloader.Task(
                        file = cover,
                        uri = bookInformation.coverUri,
                        header = imageHeader
                    ) { finalFile, format ->
                        renameResource(
                            oldHref = "cover.jpg",
                            newHref = "cover.${format.extension}",
                            id = "cover",
                            file = finalFile,
                            mediaType = format.mediaType
                        )
                    }
                )
            }
            cover(cover)
        }

        Log.d(TAG, "image tasks size=${tasks.size}")
        val imageDownloader = async {
            ImageDownloader(
                context = applicationContext,
                tasks = tasks,
                onProgress = { current, total ->
                    val progress = (50 + current.toFloat() / total * 40).toInt()
                    buildProgressNotification(
                        bookId,
                        progress,
                        applicationContext.getString(
                            R.string.epub_export_notification_stage_images,
                            current,
                            total
                        )
                    )
                    downloadItem.progress = progress / 100f
                }
            ).run()
        }

        if (imageDownloader.await() == Result.success()) {
            saveEpub(bookId, downloadItem, tempDir, epub, fileUri).also {
                if (it == Result.success()) {
                    Log.d(TAG, "export success")
                    updateCompletionNotification(bookId)
                } else {
                    downloadItem.progress = -1f
                    updateFailureNotification(bookId)
                }
            }
        } else {
            downloadItem.progress = -1f
            updateFailureNotification(bookId)
            Result.failure()
        }
    }

    private fun ChapterBuilder.packVolume(
        volume: Volume,
        bookContentMap: MutableMap<Identifier.Chapter, ChapterContent>,
        tempDir: File,
        tasks: MutableList<ImageDownloader.Task>,
        epubBuilder: EpubBuilder
    ) {
        title(volume.volumeTitle)
        volume.chapters.forEach {
            chapter {
                packChapter(it, bookContentMap, tempDir, tasks, epubBuilder)
            }
        }
    }

    private fun ChapterBuilder.packChapter(
        it: ChapterInformation,
        bookContentMap: MutableMap<Identifier.Chapter, ChapterContent>,
        tempDir: File,
        tasks: MutableList<ImageDownloader.Task>,
        epubBuilder: EpubBuilder
    ) {
        Log.d(TAG, "render chapter=${it.title}")
        title(it.title)
        content {
            contentComponentRepository.forEachComponent(bookContentMap[it.id]!!.content) {
                bodyElement.add(
                    it.toHtmlElement(applicationContext).also { element ->
                        element.parseSrc(tempDir, tasks, epubBuilder, includeImages)
                    }
                )
            }
        }
    }

    private fun Element.parseSrc(
        tempDir: File,
        tasks: MutableList<ImageDownloader.Task>,
        epubBuilder: EpubBuilder,
        includeImages: Boolean
    ) {
        val src = this.attributes().firstOrNull { it.name == "src" }
        if (includeImages && src != null && src.value.runCatching { this.toUri() }.isSuccess) {
            val sourceUri = src.value.toUri()
            val id = src.value.hashCode()
            val image = tempDir.resolve("image_$id.jpg")
            val initialHref = "image/image_$id.jpg"
            src.value = initialHref
            epubBuilder.imgRes(
                href = initialHref,
                id = id.toString(),
                file = image
            )
            tasks.add(
                ImageDownloader.Task(
                    file = image,
                    uri = sourceUri,
                    header = imageHeader
                ) { finalFile, format ->
                    val actualHref = "image/image_$id.${format.extension}"
                    src.value = actualHref
                    epubBuilder.renameResource(
                        oldHref = initialHref,
                        newHref = actualHref,
                        id = id.toString(),
                        file = finalFile,
                        mediaType = format.mediaType
                    )
                }
            )
        } else if (src != null) {
            src.detach()
        }
        this.elements().forEach {
            it.parseSrc(tempDir, tasks, epubBuilder, includeImages)
        }
    }

    private fun saveEpub(
        bookId: Identifier.Book,
        downloadItem: MutableDownloadItem,
        tempDir: File,
        epub: EpubBuilder,
        fileUri: Uri
    ): Result {
        Log.d(TAG, applicationContext.getString(R.string.epub_export_notification_stage_save))
        downloadItem.progress = 0.90f

        val file = tempDir.resolve("epub")
        try {
            epub.build().save(file)
        } catch (e: Exception) {
            Log.d(TAG, "build failed ${e.message}")
            e.printStackTrace()
            updateFailureNotification(bookId)
            downloadItem.progress = -1f
            return Result.failure()
        }
        downloadItem.progress = 0.95f
        applicationContext.contentResolver.openOutputStream(fileUri)
            ?.use { outputStream ->
                FileInputStream(file).use { inputStream ->
                    val buffer = ByteArray(1024 * 1024) // = 1MB
                    var bytesRead: Int
                    var totalBytes = 0L
                    val fileSize = file.length()

                    while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                        outputStream.write(buffer, 0, bytesRead)
                        totalBytes += bytesRead
                        if (fileSize > 0) {
                            val writeProgress = 90 + (totalBytes.toFloat() / fileSize * 10).toInt()
                            buildProgressNotification(
                                bookId,
                                writeProgress,
                                "${totalBytes / 1024}/${fileSize / 1024} KB"
                            )
                            downloadItem.progress = writeProgress / 100f
                        }
                    }
                }
            }
        Log.d(TAG, "save finished")
        return Result.success()
    }
}
