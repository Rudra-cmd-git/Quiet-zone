package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ZoneEventDao {
    @Query("SELECT * FROM zone_events ORDER BY timestamp DESC LIMIT 200")
    fun observeRecent(): Flow<List<ZoneEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: ZoneEventEntity)

    @Query("DELETE FROM zone_events")
    suspend fun clearAll()
}
