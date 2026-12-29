package com.example.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface QuietZoneDao {
    @Query("SELECT * FROM quiet_zones ORDER BY isCurrentlyInside DESC, isEnabled DESC, createdAt DESC")
    fun observeAll(): Flow<List<QuietZoneEntity>>

    @Query("SELECT * FROM quiet_zones")
    suspend fun getAll(): List<QuietZoneEntity>

    @Query("SELECT * FROM quiet_zones WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): QuietZoneEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(zone: QuietZoneEntity): Long

    @Update
    suspend fun update(zone: QuietZoneEntity)

    @Delete
    suspend fun delete(zone: QuietZoneEntity)

    @Query("DELETE FROM quiet_zones WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE quiet_zones SET isCurrentlyInside = :inside WHERE id = :id")
    suspend fun setInside(id: Long, inside: Boolean)

    @Query("UPDATE quiet_zones SET isCurrentlyInside = 0")
    suspend fun clearAllInside()

    @Query("UPDATE quiet_zones SET zenRuleId = :ruleId WHERE id = :id")
    suspend fun updateZenRuleId(id: Long, ruleId: String?)
}
