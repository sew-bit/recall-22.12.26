package com.recall.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

// Never insert topics with OnConflictStrategy.REPLACE: it deletes the old row first.

@Dao
interface SystemDao {
    @Query("SELECT * FROM systems ORDER BY sort_order")
    fun observeAll(): Flow<List<SystemEntity>>

    @Query(
        """SELECT s.id AS id, s.name AS name,
        COUNT(CASE WHEN t.kind='TOPIC' AND t.archived_at IS NULL THEN 1 END) AS topics,
        COUNT(CASE WHEN t.kind='SUBTOPIC' AND t.archived_at IS NULL THEN 1 END) AS subtopics,
        COUNT(CASE WHEN t.kind='QUICK' AND t.archived_at IS NULL THEN 1 END) AS quick
        FROM systems s LEFT JOIN topics t ON t.system_id = s.id
        GROUP BY s.id ORDER BY s.sort_order"""
    )
    fun observeCounts(): Flow<List<SystemCounts>>

    @Query("SELECT * FROM systems")
    suspend fun getAll(): List<SystemEntity>

    @Query("SELECT * FROM systems WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findByName(name: String): SystemEntity?

    @Query("SELECT COALESCE(MAX(sort_order), 0) FROM systems")
    suspend fun maxSortOrder(): Int

    @Insert
    suspend fun insert(system: SystemEntity)

    @Query("DELETE FROM systems WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("DELETE FROM systems")
    suspend fun deleteAll()
}

@Dao
interface TopicDao {
    @Query("SELECT * FROM topics")
    fun observeAll(): Flow<List<TopicEntity>>

    @Query("SELECT * FROM topics")
    suspend fun getAll(): List<TopicEntity>

    @Query("SELECT * FROM topics WHERE id = :id")
    fun observeById(id: String): Flow<TopicEntity?>

    @Query("SELECT * FROM topics WHERE id = :id")
    suspend fun getById(id: String): TopicEntity?

    @Query(
        """SELECT * FROM topics WHERE system_id = :systemId AND kind = 'TOPIC'
        AND (archived_at IS NULL OR EXISTS(SELECT 1 FROM topics c
             WHERE c.parent_id = topics.id AND c.archived_at IS NULL))
        ORDER BY title"""
    )
    fun observeSystemTopics(systemId: String): Flow<List<TopicEntity>>

    @Query("SELECT * FROM topics WHERE parent_id = :parentId AND archived_at IS NULL ORDER BY title")
    fun observeChildren(parentId: String): Flow<List<TopicEntity>>

    @Query("SELECT * FROM topics WHERE kind = 'QUICK' AND archived_at IS NULL ORDER BY title")
    fun observeQuick(): Flow<List<TopicEntity>>

    @Query("SELECT * FROM topics WHERE archived_at IS NOT NULL ORDER BY archived_at DESC")
    fun observeArchived(): Flow<List<TopicEntity>>

    @Query("SELECT * FROM topics WHERE title LIKE '%' || :q || '%' ORDER BY title")
    fun search(q: String): Flow<List<TopicEntity>>

    @Query(
        """SELECT COUNT(CASE WHEN archived_at IS NULL THEN 1 END) AS active,
        COUNT(archived_at) AS archived FROM topics WHERE system_id = :systemId"""
    )
    suspend fun countBySystem(systemId: String): RefCounts

    @Query(
        """SELECT COUNT(CASE WHEN archived_at IS NULL THEN 1 END) AS active,
        COUNT(archived_at) AS archived FROM topics WHERE parent_id = :parentId"""
    )
    suspend fun countByParent(parentId: String): RefCounts

    @Insert
    suspend fun insert(topic: TopicEntity)

    @Update
    suspend fun update(topic: TopicEntity)

    @Query("UPDATE topics SET rung = :rung, next_due = :nextDue WHERE id = :id")
    suspend fun updateSchedule(id: String, rung: Int, nextDue: String)

    @Query("UPDATE topics SET archived_at = :archivedAt WHERE id = :id")
    suspend fun setArchivedAt(id: String, archivedAt: Long?)

    @Query("UPDATE topics SET system_id = :systemId WHERE parent_id = :parentId AND kind = 'SUBTOPIC'")
    suspend fun moveSubtopics(parentId: String, systemId: String)

    @Query("DELETE FROM topics WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("DELETE FROM topics WHERE parent_id IS NOT NULL")
    suspend fun deleteAllChildren()

    @Query("DELETE FROM topics")
    suspend fun deleteAllRemaining()
}

@Dao
interface ReviewDao {
    @Insert
    suspend fun insert(review: ReviewEntity)

    @Query("DELETE FROM reviews WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("SELECT EXISTS(SELECT 1 FROM reviews WHERE id = :id)")
    suspend fun exists(id: String): Boolean

    @Query("SELECT * FROM reviews WHERE topic_id = :topicId ORDER BY done_at DESC LIMIT 10")
    fun observeRecent(topicId: String): Flow<List<ReviewEntity>>

    @Query("SELECT COUNT(*) FROM reviews WHERE topic_id = :topicId")
    fun observeTotal(topicId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM reviews WHERE topic_id = :topicId AND action = 'DONE'")
    fun observeRepetitions(topicId: String): Flow<Int>

    @Query(
        """SELECT topic_id FROM reviews WHERE action = 'DONE'
        AND done_at >= :from AND done_at < :until ORDER BY done_at"""
    )
    fun observeDoneTopicIds(from: Long, until: Long): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM reviews WHERE action = 'DONE' AND done_at >= :from AND done_at < :until")
    suspend fun countDone(from: Long, until: Long): Int

    @Query("SELECT topic_id AS topicId, MIN(done_at) AS firstAt FROM reviews GROUP BY topic_id")
    suspend fun firstReviews(): List<FirstReview>

    @Query("SELECT * FROM reviews")
    fun observeAll(): Flow<List<ReviewEntity>>

    @Query("SELECT * FROM reviews")
    suspend fun getAll(): List<ReviewEntity>

    @Query("DELETE FROM reviews")
    suspend fun deleteAll()
}

@Dao
interface DailyStatDao {
    @Query("SELECT * FROM daily_stats WHERE date = :date")
    suspend fun get(date: String): DailyStatEntity?

    @Query("SELECT * FROM daily_stats WHERE date < :date ORDER BY date DESC LIMIT 1")
    suspend fun latestBefore(date: String): DailyStatEntity?

    @Query("SELECT * FROM daily_stats WHERE date BETWEEN :from AND :to ORDER BY date")
    fun observeRange(from: String, to: String): Flow<List<DailyStatEntity>>

    @Query("SELECT * FROM daily_stats")
    suspend fun getAll(): List<DailyStatEntity>

    @Upsert
    suspend fun upsert(stat: DailyStatEntity)

    @Query("DELETE FROM daily_stats")
    suspend fun deleteAll()
}

@Dao
interface SettingDao {
    @Query("SELECT value FROM settings WHERE `key` = :key")
    fun observe(key: String): Flow<String?>

    @Query("SELECT value FROM settings WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Query("SELECT * FROM settings")
    suspend fun getAll(): List<SettingEntity>

    @Upsert
    suspend fun put(setting: SettingEntity)

    @Query("DELETE FROM settings")
    suspend fun deleteAll()
}
