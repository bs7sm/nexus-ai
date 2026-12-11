package ai.nexus.local

import android.os.Bundle
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.room.Room
import ai.nexus.local.data.NexusDatabase
import ai.nexus.local.data.entity.ConversationEntity
import ai.nexus.local.data.entity.MessageEntity
import ai.nexus.local.model.LlamaCppModelProvider
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

private val NexusBackground = Color(0xFF0D1117)
private val NexusSurface = Color(0xFF161B22)
private val NexusAccent = Color(0xFF8B7CF6)
private val NexusText = Color(0xFFE6EDF3)
private val NexusMuted = Color(0xFF9AA7B4)

class MainActivity : ComponentActivity() {
    private val database by lazy {
        Room.databaseBuilder(
            applicationContext,
            NexusDatabase::class.java,
            "nexus-ai.db"
        ).build()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NexusChatApp(database = database)
        }
    }
}

@Composable
private fun NexusChatApp(database: NexusDatabase) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val provider = remember(context) { LlamaCppModelProvider(context) }
    var isModelReady by remember { mutableStateOf(false) }
    var modelStatus by remember { mutableStateOf("لم يتم تحميل نموذج بعد") }
    var selectedConversationId by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    var isSending by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }

    val modelPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                isSending = true
                modelStatus = "جارٍ استيراد النموذج وتهيئته..."
                try {
                    val modelPath = withContext(Dispatchers.IO) {
                        val modelDir = File(context.filesDir, "models").apply { mkdirs() }
                        val modelFile = File(modelDir, "nexus-model.gguf")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            modelFile.outputStream().use { output -> input.copyTo(output) }
                        } ?: error("تعذر قراءة ملف النموذج")
                        modelFile.absolutePath
                    }
                    provider.loadModel(modelPath)
                    isModelReady = true
                    modelStatus = "النموذج المحلي جاهز"
                } catch (e: Exception) {
                    isModelReady = false
                    modelStatus = "فشل تحميل النموذج: ${e.message ?: "خطأ غير معروف"}"
                } finally {
                    isSending = false
                }
            }
        }
    }
    val conversations by database.conversationDao()
        .observeAll()
        .collectAsState(initial = emptyList())

    LaunchedEffect(Unit) {
        val existing = database.conversationDao().observeAll().first()
        if (existing.isEmpty()) {
            val now = System.currentTimeMillis()
            val id = UUID.randomUUID().toString()
            database.conversationDao().insert(
                ConversationEntity(
                    id = id,
                    title = "محادثة جديدة",
                    createdAt = now,
                    updatedAt = now
                )
            )
            selectedConversationId = id
        } else {
            selectedConversationId = existing.first().id
        }
    }

    val messagesFlow = remember(selectedConversationId) {
        selectedConversationId?.let {
            database.messageDao().observeForConversation(it)
        } ?: flowOf(emptyList())
    }
    val messages by messagesFlow.collectAsState(initial = emptyList())
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = NexusAccent,
            onPrimary = Color.White,
            background = NexusBackground,
            surface = NexusSurface,
            onSurface = NexusText
        )
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Scaffold(
                containerColor = NexusBackground,
                topBar = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(NexusSurface)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                "NEXUS AI",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = NexusText
                            )
                            Text(
                                modelStatus,
                                style = MaterialTheme.typography.labelSmall,
                                color = NexusMuted
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = { modelPicker.launch(arrayOf("*/*")) },
                                enabled = !isSending
                            ) { Text("تحميل نموذج") }
                            Box {
                                TextButton(onClick = { showHistory = true }) {
                                    Text("المحادثات")
                                }
                                DropdownMenu(
                                    expanded = showHistory,
                                    onDismissRequest = { showHistory = false }
                                ) {
                                    conversations.forEach { conversation ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(conversation.title, maxLines = 1)
                                            },
                                            onClick = {
                                                selectedConversationId = conversation.id
                                                showHistory = false
                                            }
                                        )
                                    }
                                }
                            }
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        val now = System.currentTimeMillis()
                                        val id = UUID.randomUUID().toString()
                                        database.conversationDao().insert(
                                            ConversationEntity(
                                                id = id,
                                                title = "محادثة جديدة",
                                                createdAt = now,
                                                updatedAt = now
                                            )
                                        )
                                        selectedConversationId = id
                                        draft = ""
                                    }
                                }
                            ) {
                                Text("+ جديد")
                            }
                        }
                    }
                },
                bottomBar = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(NexusSurface)
                            .imePadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("اكتب رسالتك هنا...") },
                            enabled = !isSending,
                            maxLines = 4,
                            shape = RoundedCornerShape(22.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val text = draft.trim()
                                val conversationId = selectedConversationId
                                if (text.isNotEmpty() && conversationId != null && !isSending) {
                                    draft = ""
                                    isSending = true
                                    scope.launch {
                                        try {
                                            val now = System.currentTimeMillis()
                                            database.messageDao().insert(
                                                MessageEntity(
                                                    id = UUID.randomUUID().toString(),
                                                    conversationId = conversationId,
                                                    role = "user",
                                                    content = text,
                                                    createdAt = now
                                                )
                                            )
                                            val title = text.take(32).ifBlank { "محادثة جديدة" }
                                            database.conversationDao().updateActivity(
                                                id = conversationId,
                                                title = title,
                                                updatedAt = System.currentTimeMillis()
                                            )
                                            val response = provider.generate(text)
                                            database.messageDao().insert(
                                                MessageEntity(
                                                    id = UUID.randomUUID().toString(),
                                                    conversationId = conversationId,
                                                    role = "assistant",
                                                    content = response.text,
                                                    createdAt = System.currentTimeMillis()
                                                )
                                            )
                                        } finally {
                                            isSending = false
                                        }
                                    }
                                }
                            },
                            enabled = draft.isNotBlank() && !isSending && selectedConversationId != null && isModelReady,
                            modifier = Modifier.height(56.dp),
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            Text(if (isSending) "..." else "إرسال")
                        }
                    }
                }
            ) { padding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                ) {
                    if (messages.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("مرحباً بك في NEXUS AI", color = NexusText,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "اختر «تحميل نموذج» لاستيراد ملف GGUF وتشغيل الذكاء الاصطناعي على هاتفك دون اتصال.",
                                color = NexusMuted
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                modelStatus,
                                color = if (isModelReady) Color(0xFF69D18B) else NexusMuted,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp),
                            contentPadding = PaddingValues(vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(messages, key = { it.id }) { message ->
                                MessageBubble(
                                    text = message.content,
                                    isUser = message.role == "user"
                                )
                            }
                            if (isSending) {
                                item {
                                    Text(
                                        "NEXUS يفكر محلياً...",
                                        color = NexusMuted,
                                        modifier = Modifier.padding(8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(text: String, isUser: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.Start else Arrangement.End
    ) {
        Surface(
            color = if (isUser) Color(0xFF263449) else NexusSurface,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isUser) 18.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 18.dp
            ),
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Text(
                text = text,
                color = NexusText,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
    }
}
