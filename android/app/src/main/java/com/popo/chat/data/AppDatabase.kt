package com.popo.chat.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(msg: MessageEntity)

    @Query("SELECT * FROM messages WHERE conversation = :conversation ORDER BY timestamp ASC")
    fun observeConversation(conversation: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversation = :conversation ORDER BY timestamp ASC LIMIT :limit")
    suspend fun getMessages(conversation: String, limit: Int): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE msgId = :msgId LIMIT 1")
    suspend fun getById(msgId: String): MessageEntity?

    @Query("SELECT * FROM messages ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatestAny(): MessageEntity?

    @Query("SELECT * FROM messages WHERE conversation = :conversation ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatest(conversation: String): MessageEntity?

    @Query(
        "SELECT * FROM messages WHERE (content LIKE '%' || :q || '%' OR senderName LIKE '%' || :q || '%') " +
            "AND (:conversation IS NULL OR conversation = :conversation) ORDER BY timestamp ASC"
    )
    suspend fun search(q: String, conversation: String?): List<MessageEntity>

    @Query("DELETE FROM messages WHERE conversation = :conversation")
    suspend fun clearConversation(conversation: String)

    @Query("DELETE FROM messages")
    suspend fun clearAll()

    @Query("SELECT * FROM messages")
    suspend fun all(): List<MessageEntity>
}

@Dao
interface PendingMessageDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(pending: PendingMessageEntity)

    @Query("SELECT * FROM pendingMessages ORDER BY timestamp ASC")
    suspend fun getAll(): List<PendingMessageEntity>

    @Query("DELETE FROM pendingMessages WHERE msgId = :msgId")
    suspend fun remove(msgId: String)
}

@Database(entities = [MessageEntity::class, PendingMessageEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun pendingMessageDao(): PendingMessageDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "popo_chat.db"
                ).build().also { instance = it }
            }
    }
}
