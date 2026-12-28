package ru.er_log.dictate.core.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Room DAO for [RecognitionEvent] persistence and aggregation queries.
 */
@Dao
public interface RecognitionEventDao {

    /**
     * Inserts a [RecognitionEvent] and returns the new row ID.
     */
    @Insert
    public suspend fun insert(event: RecognitionEvent): Long

    @Query("""
        SELECT * FROM RecognitionEvent
        WHERE timestampUtcMs >= :start AND timestampUtcMs < :end AND words > 0
    """)
    public fun eventsBetween(start: Long, end: Long): Flow<List<RecognitionEvent>>
}
