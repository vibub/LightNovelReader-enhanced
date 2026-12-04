package indi.dmzz_yyhyy.lightnovelreader.data.local.room.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.ColumnInfo
import indi.dmzz_yyhyy.lightnovelreader.data.local.backup.BackupGroup
import indi.dmzz_yyhyy.lightnovelreader.data.local.backup.BackupTable
import io.nightfish.lightnovelreader.api.identifier.Identifier

@Entity(tableName = "chapter_information", primaryKeys = ["book_id", "id"], indices = [Index("id")])
@BackupTable(BackupGroup.CACHE, "id", Identifier.Chapter.TYPE)
data class ChapterInformationEntity(
    val id: Identifier.Chapter,
    val title: String,
    @ColumnInfo(name = "book_id")
    val bookId: Identifier.Book = unscopedCacheBook(id.namespace)
) : Mergeable<ChapterInformationEntity> {
    override fun merge(new: ChapterInformationEntity): ChapterInformationEntity = new
}
