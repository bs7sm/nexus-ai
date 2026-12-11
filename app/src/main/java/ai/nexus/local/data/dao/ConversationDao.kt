package ai.nexus.local.data.dao
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import ai.nexus.local.data.entity.ConversationEntity
import kotlinx.coroutines.flow.Flow
@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ConversationEntity>>
    @Insert suspend fun insert(conversation: ConversationEntity)
    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteById(id: String)
}
