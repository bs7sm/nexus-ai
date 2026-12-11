package ai.nexus.local.data.dao
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import ai.nexus.local.data.entity.MessageEntity
import kotlinx.coroutines.flow.Flow
@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt")
    fun observeForConversation(conversationId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt DESC LIMIT :limit")
    suspend fun getRecent(conversationId: String, limit: Int): List<MessageEntity>
    @Insert suspend fun insert(message: MessageEntity)
}
