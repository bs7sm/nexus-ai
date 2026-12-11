package ai.nexus.local.data

import androidx.room.Database
import androidx.room.RoomDatabase
import ai.nexus.local.data.dao.ConversationDao
import ai.nexus.local.data.dao.MessageDao
import ai.nexus.local.data.entity.ConversationEntity
import ai.nexus.local.data.entity.MessageEntity

@Database(entities = [ConversationEntity::class, MessageEntity::class], version = 1, exportSchema = true)
abstract class NexusDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
}
