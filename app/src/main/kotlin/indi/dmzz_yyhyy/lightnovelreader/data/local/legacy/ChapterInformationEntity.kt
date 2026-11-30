package indi.dmzz_yyhyy.lightnovelreader.data.local.legacy

import kotlinx.serialization.Serializable

@Serializable
data class ChapterInformationEntity(

    val id: String,
    val title: String,
    val bookId: String = "",
    val sourceId: Int = -1
)
