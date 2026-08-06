package com.yayacash.engine.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.yayacash.engine.hooks.AutoHookEntity

@Dao
interface AutoHookDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(hook: AutoHookEntity): Long

    @Query("SELECT * FROM auto_hooks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AutoHookEntity?

    @Query("SELECT * FROM auto_hooks WHERE status = 'ACTIVE' ORDER BY createdAt ASC")
    suspend fun getActive(): List<AutoHookEntity>

    @Query("""
        SELECT * FROM auto_hooks 
        WHERE status = 'ACTIVE' 
          AND (packageName IS NULL OR packageName = :pkg)
        ORDER BY createdAt ASC
    """)
    suspend fun getActiveForPackage(pkg: String): List<AutoHookEntity>

    @Query("""
        UPDATE auto_hooks 
        SET status = :status, executedAt = :executedAt, errorMessage = :error, retryCount = retryCount + 1
        WHERE id = :id
    """)
    suspend fun updateStatus(id: String, status: String, executedAt: Long?, error: String?)

    @Query("SELECT * FROM auto_hooks ORDER BY createdAt DESC LIMIT :limit")
    suspend fun listRecent(limit: Int = 50): List<AutoHookEntity>

    @Query("DELETE FROM auto_hooks WHERE id = :id")
    suspend fun delete(id: String): Int

    @Query("""
        UPDATE auto_hooks 
        SET status = 'EXPIRED' 
        WHERE status = 'ACTIVE' AND expiresAt < :now
    """)
    suspend fun expireStale(now: Long): Int
}
