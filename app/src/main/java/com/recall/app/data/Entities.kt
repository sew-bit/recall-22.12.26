package com.recall.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.recall.app.scheduler.Kind
import com.recall.app.scheduler.ReviewAction

// Room cannot declare CHECK constraints; Repository enforces them.

@Entity(tableName = "systems", indices = [Index(value = ["name"], unique = true)])
data class SystemEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int
)

@Entity(
    tableName = "topics",
    foreignKeys = [
        ForeignKey(
            entity = SystemEntity::class,
            parentColumns = ["id"],
            childColumns = ["system_id"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = TopicEntity::class,
            parentColumns = ["id"],
            childColumns = ["parent_id"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index("next_due"), Index("parent_id"), Index("system_id")]
)
data class TopicEntity(
    @PrimaryKey val id: String,
    val kind: Kind,
    val title: String,
    @ColumnInfo(name = "system_id") val systemId: String?,
    @ColumnInfo(name = "parent_id") val parentId: String?,
    val note: String?,
    @ColumnInfo(defaultValue = "1") val rung: Int,
    @ColumnInfo(name = "next_due") val nextDue: String,
    @ColumnInfo(name = "archived_at") val archivedAt: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

@Entity(
    tableName = "reviews",
    foreignKeys = [
        ForeignKey(
            entity = TopicEntity::class,
            parentColumns = ["id"],
            childColumns = ["topic_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("topic_id"), Index("done_at")]
)
data class ReviewEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "topic_id") val topicId: String,
    val action: ReviewAction,
    @ColumnInfo(name = "from_rung") val fromRung: Int?,
    @ColumnInfo(name = "due_date") val dueDate: String,
    @ColumnInfo(name = "done_at") val doneAt: Long
)

@Entity(tableName = "daily_stats")
data class DailyStatEntity(
    @PrimaryKey val date: String,
    val planned: Int,
    val done: Int,
    @ColumnInfo(name = "overdue_end") val overdueEnd: Int,
    @ColumnInfo(name = "new_started") val newStarted: Int
)

@Entity(tableName = "settings")
data class SettingEntity(
    @PrimaryKey val key: String,
    val value: String
)

data class SystemCounts(
    val id: String,
    val name: String,
    val topics: Int,
    val subtopics: Int,
    val quick: Int
)

data class RefCounts(val active: Int, val archived: Int)

data class FirstReview(val topicId: String, val firstAt: Long)
