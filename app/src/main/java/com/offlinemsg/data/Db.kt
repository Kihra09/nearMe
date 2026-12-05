package com.offlinemsg.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE messages ADD COLUMN myReaction TEXT")
        db.execSQL("ALTER TABLE messages ADD COLUMN theirReaction TEXT")
    }
}

object State { const val QUEUED = 0; const val SENT = 1; const val DELIVERED = 2; const val READ = 3 }
object AckType { const val DELIVERED = 0; const val READ = 1 }

@Entity(tableName = "contacts")
data class ContactEntity(
    @PrimaryKey val friendCode: String,   // 16-char body
    val publicKeyBase64: String,
    val nickname: String,
    val streakCount: Int = 0,
    val lastStreakDayIndex: Long = 0,
    val lastUserASentTime: Long = 0,
    val lastUserBSentTime: Long = 0,
)

@Entity(tableName = "messages", indices = [Index("friendCode")])
data class MessageEntity(
    @PrimaryKey val messageId: String,
    val friendCode: String,
    val isOutgoing: Boolean,
    val bodyText: String,
    val senderWallTime: Long,
    val monotonicBootTime: Long,
    val deliveryState: Int,
    val myReaction: String? = null,
    val theirReaction: String? = null,
)

@Entity(tableName = "pending_acks", indices = [Index("targetFriendCode")])
data class PendingAckEntity(
    @PrimaryKey val ackId: String,
    val targetFriendCode: String,
    val targetMessageId: String,
    val ackType: Int,
    val createdAt: Long,
)

data class UnreadRow(val friendCode: String, val n: Int)

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts ORDER BY nickname COLLATE NOCASE")
    fun all(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE friendCode = :c")
    fun observe(c: String): Flow<ContactEntity?>

    @Query("SELECT * FROM contacts WHERE friendCode = :c")
    suspend fun get(c: String): ContactEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(c: ContactEntity)

    @Query("DELETE FROM contacts WHERE friendCode = :c")
    suspend fun delete(c: String)
}

@Dao
interface MessageDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(m: MessageEntity): Long

    @Query("SELECT * FROM messages WHERE friendCode = :c ORDER BY senderWallTime, monotonicBootTime")
    fun forContact(c: String): Flow<List<MessageEntity>>

    /** Forward-only: a state never goes backwards. */
    @Query("UPDATE messages SET deliveryState = :s WHERE messageId = :id AND deliveryState < :s")
    suspend fun setState(id: String, s: Int)

    @Query("SELECT * FROM messages WHERE friendCode = :c AND isOutgoing = 1 AND deliveryState <= :max ORDER BY senderWallTime")
    suspend fun pendingOut(c: String, max: Int): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE friendCode = :c AND isOutgoing = 0 AND deliveryState < 3")
    suspend fun unreadIncoming(c: String): List<MessageEntity>

    @Query("SELECT friendCode, COUNT(*) AS n FROM messages WHERE isOutgoing = 0 AND deliveryState < 3 GROUP BY friendCode")
    fun unreadCounts(): Flow<List<UnreadRow>>

    @Query("SELECT * FROM messages WHERE rowid IN (SELECT MAX(rowid) FROM messages GROUP BY friendCode)")
    fun lastMessages(): Flow<List<MessageEntity>>

    @Query("DELETE FROM messages WHERE friendCode = :c")
    suspend fun deleteFor(c: String)

    @Query("DELETE FROM messages")
    suspend fun deleteAll()

    @Query("SELECT * FROM messages ORDER BY senderWallTime")
    suspend fun everything(): List<MessageEntity>

    @Query("DELETE FROM messages WHERE messageId = :id")
    suspend fun deleteOne(id: String)

    @Query("UPDATE messages SET bodyText = :b WHERE messageId = :id")
    suspend fun setBody(id: String, b: String)

    @Query("DELETE FROM messages WHERE messageId = :id AND friendCode = :c AND isOutgoing = 0")
    suspend fun deleteIncoming(id: String, c: String)

    @Query("UPDATE messages SET bodyText = :b WHERE messageId = :id AND friendCode = :c AND isOutgoing = 0")
    suspend fun setBodyIncoming(id: String, c: String, b: String)

    @Query("UPDATE messages SET myReaction = :r WHERE messageId = :id")
    suspend fun setMy(id: String, r: String?)

    @Query("UPDATE messages SET theirReaction = :r WHERE messageId = :id")
    suspend fun setTheir(id: String, r: String?)

    @Query("SELECT * FROM messages WHERE friendCode = :c AND myReaction IS NOT NULL")
    suspend fun reactedByMe(c: String): List<MessageEntity>

    @Query("SELECT COUNT(*) FROM messages")
    fun countAll(): Flow<Int>
}

@Dao
interface AckDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(a: PendingAckEntity)

    @Query("SELECT * FROM pending_acks WHERE targetFriendCode = :c ORDER BY createdAt")
    suspend fun forContact(c: String): List<PendingAckEntity>

    @Query("DELETE FROM pending_acks WHERE ackId = :id")
    suspend fun delete(id: String)
}

@Database(
    entities = [ContactEntity::class, MessageEntity::class, PendingAckEntity::class],
    version = 3, exportSchema = false,
)
abstract class AppDb : RoomDatabase() {
    abstract fun contacts(): ContactDao
    abstract fun messages(): MessageDao
    abstract fun acks(): AckDao

    companion object {
        @Volatile private var i: AppDb? = null
        fun get(ctx: Context): AppDb = i ?: synchronized(this) {
            i ?: Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, "msgr.db")
                .addMigrations(MIGRATION_2_3).fallbackToDestructiveMigration().build().also { i = it }
        }
    }
}
