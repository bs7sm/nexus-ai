package ai.nexus.local.data.entity
import androidx.room.Entity
import androidx.room.PrimaryKey
@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val locale: String = "ar",
    val createdAt: Long,
    val updatedAt: Long
)
