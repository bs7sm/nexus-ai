package ai.nexus.local

import android.Manifest
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.room.Room
import ai.nexus.local.data.NexusDatabase
import ai.nexus.local.data.entity.ConversationEntity
import ai.nexus.local.data.entity.MessageEntity
import ai.nexus.local.model.LlamaCppModelProvider
import ai.nexus.local.voice.ArabicVoiceEngine
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val DarkBackground = Color(0xFF0D1117)
private val DarkSurface = Color(0xFF161B22)
private val DarkAccent = Color(0xFF8B7CF6)
private val LightBackground = Color(0xFFF4F6FA)
private val LightSurface = Color(0xFFFFFFFF)
private val LightAccent = Color(0xFF6254C7)

class MainActivity : ComponentActivity() {
    private val database by lazy {
        Room.databaseBuilder(applicationContext, NexusDatabase::class.java, "nexus-ai.db").build()
    }

    private val voiceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @Volatile private var voiceJob: Job? = null
    @Volatile private var voiceEngine: ArabicVoiceEngine? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NexusChatApp(database = database, host = this) }
    }

    fun startVoiceConversation(
        onStatus: (String) -> Unit,
        onAssistantSpeaking: (Boolean) -> Unit,
        onTurn: suspend (String) -> String,
        onError: (String) -> Unit
    ) {
        if (voiceJob?.isActive == true) return
        voiceJob = voiceScope.launch {
            val engine = ArabicVoiceEngine(applicationContext)
            voiceEngine = engine
            try {
                onStatus("المكالمة جاهزة. أستمع إليك بالعربية...")
                while (isActive) {
                    onStatus("أستمع إليك الآن... تحدث بشكل طبيعي")
                    val spoken = engine.captureAndTranscribe()
                    if (spoken.isNullOrBlank()) continue
                    onStatus("سمعتك: ${spoken.take(90)}")
                    val reply = onTurn(spoken)
                    if (reply.isNotBlank() && isActive) {
                        onStatus("أجيبك بصوت عربي...")
                        onAssistantSpeaking(true)
                        try {
                            engine.speakArabic(reply)
                        } finally {
                            onAssistantSpeaking(false)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.e("NEXUS-VOICE", "Voice conversation failed", error)
                onError("تعذرت المكالمة الصوتية المحلية: ${error.message ?: error.javaClass.simpleName}")
            } finally {
                engine.stop()
                if (voiceEngine === engine) voiceEngine = null
                if (voiceJob?.isActive == false) onAssistantSpeaking(false)
            }
        }
    }

    fun speakArabic(
        text: String,
        onStart: () -> Unit = {},
        onDone: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        voiceScope.launch {
            val engine = voiceEngine ?: ArabicVoiceEngine(applicationContext).also { voiceEngine = it }
            try {
                onStart()
                engine.speakArabic(text)
                onDone()
            } catch (error: Throwable) {
                onError(error.message ?: "فشل توليد الصوت العربي")
            }
        }
    }

    fun interruptVoicePlayback() {
        voiceEngine?.interruptPlayback()
    }

    fun stopVoice() {
        voiceEngine?.stop()
        voiceJob?.cancel()
        voiceJob = null
    }

    override fun onDestroy() {
        stopVoice()
        voiceScope.cancel()
        super.onDestroy()
    }
}

@Composable
private fun NexusChatApp(database: NexusDatabase, host: MainActivity) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferences = remember {
        context.getSharedPreferences("nexus_preferences", Context.MODE_PRIVATE)
    }
    var isDarkTheme by remember { mutableStateOf(preferences.getBoolean("dark_theme", true)) }
    val provider = remember(context) { LlamaCppModelProvider(context.applicationContext) }
    var isModelReady by remember { mutableStateOf(false) }
    var loadedModelPath by remember { mutableStateOf<String?>(null) }
    var modelStatus by remember { mutableStateOf("لم يتم تحميل نموذج بعد") }
    var selectedConversationId by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    var isRestoringContext by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var voiceStatus by remember { mutableStateOf("المكالمة الصوتية العربية المحلية جاهزة بعد تثبيت النماذج المدمجة") }
    var voiceConversationActive by remember { mutableStateOf(false) }
    var isAssistantSpeaking by remember { mutableStateOf(false) }

    val modelPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isBusy = true
                modelStatus = "جارٍ التحقق من ملف GGUF واستيراده..."
                try {
                    val modelPath = withContext(Dispatchers.IO) {
                        val modelDir = File(context.filesDir, "models").apply { mkdirs() }
                        val staged = File(modelDir, "import-${UUID.randomUUID()}.part")
                        try {
                            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                                staged.outputStream().use { output -> input.copyTo(output, 1024 * 1024) }
                            } ?: error("تعذر قراءة الملف المختار")
                            if (copied < 1_000_000L || staged.length() != copied) {
                                error("الملف ناقص أو حجمه غير صالح")
                            }
                            val validHeader = staged.inputStream().use { input ->
                                val magic = ByteArray(4)
                                input.read(magic) == 4 && String(magic, Charsets.US_ASCII) == "GGUF"
                            }
                            if (!validHeader) error("هذا ليس ملف GGUF صالحاً. اختر ملف النموذج نفسه وليس ZIP أو مجلد النموذج.")
                            val finalFile = File(modelDir, "nexus-model-${System.currentTimeMillis()}.gguf")
                            if (!staged.renameTo(finalFile)) error("تعذر تثبيت ملف النموذج في مساحة التطبيق")
                            finalFile.absolutePath
                        } catch (e: Exception) {
                            staged.delete()
                            throw e
                        }
                    }
                    val previousModelPath = preferences.getString("model_path", null)
                    provider.loadModel(modelPath)
                    preferences.edit().putString("model_path", modelPath).apply()
                    loadedModelPath = modelPath
                    if (previousModelPath != null && previousModelPath != modelPath) {
                        withContext(Dispatchers.IO) { File(previousModelPath).takeIf { it.parentFile == File(context.filesDir, "models") }?.delete() }
                    }
                    isModelReady = true
                    modelStatus = "النموذج المحلي جاهز · ${File(modelPath).length() / (1024 * 1024)} MB"
                } catch (e: Exception) {
                    isModelReady = provider.isReady
                    modelStatus = "فشل تحميل النموذج: ${e.message ?: e.javaClass.simpleName}"
                } finally {
                    isBusy = false
                }
            }
        }
    }

    fun beginVoiceConversation() {
        if (voiceConversationActive || !isModelReady || isRestoringContext) return
        val initialConversationId = selectedConversationId
        if (initialConversationId == null) {
            voiceStatus = "أنشئ محادثة أولاً."
            return
        }
        voiceConversationActive = true
        voiceStatus = "أجهز محركي الصوتي العربي المحلي..."
        host.startVoiceConversation(
            onStatus = { status -> voiceStatus = status },
            onAssistantSpeaking = { speaking -> isAssistantSpeaking = speaking },
            onTurn = { spoken ->
                val conversationId = selectedConversationId ?: initialConversationId
                isBusy = true
                try {
                    val now = System.currentTimeMillis()
                    withContext(Dispatchers.IO) {
                        database.messageDao().insert(
                            MessageEntity(UUID.randomUUID().toString(), conversationId, "user", spoken, now)
                        )
                        database.conversationDao().updateActivity(conversationId, spoken.take(32), now)
                    }
                    voiceStatus = "أفكر في إجابتك محلياً..."
                    val response = withContext(Dispatchers.Default) { provider.generate(spoken) }
                    withContext(Dispatchers.IO) {
                        database.messageDao().insert(
                            MessageEntity(
                                UUID.randomUUID().toString(), conversationId, "assistant",
                                response.text, System.currentTimeMillis()
                            )
                        )
                    }
                    response.text
                } finally {
                    isBusy = false
                }
            },
            onError = { error ->
                voiceConversationActive = false
                isAssistantSpeaking = false
                voiceStatus = error
            }
        )
    }

    val audioPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (isModelReady) beginVoiceConversation()
            else voiceStatus = "حمّل نموذج الذكاء الاصطناعي أولاً لبدء المكالمة."
        } else {
            voiceConversationActive = false
            voiceStatus = "يلزم السماح باستخدام الميكروفون للمكالمة الصوتية."
        }
    }

    val conversations by database.conversationDao().observeAll().collectAsState(initial = emptyList())

    LaunchedEffect(Unit) {
        val existing = database.conversationDao().observeAll().first()
        if (existing.isEmpty()) {
            val now = System.currentTimeMillis()
            val id = UUID.randomUUID().toString()
            database.conversationDao().insert(
                ConversationEntity(id = id, title = "محادثة جديدة", createdAt = now, updatedAt = now)
            )
            selectedConversationId = id
        } else {
            selectedConversationId = existing.first().id
        }

        // Restore the exact last successfully imported model after app restart.
        val savedPath = preferences.getString("model_path", null)
        val legacyModel = File(context.filesDir, "models/nexus-model.gguf")
        val savedModel = savedPath?.let(::File)?.takeIf { it.isFile && it.length() > 0L }
            ?: legacyModel.takeIf { it.isFile && it.length() > 0L }
        if (savedModel != null) {
            isBusy = true
            modelStatus = "جارٍ استعادة النموذج المحفوظ..."
            try {
                provider.loadModel(savedModel.absolutePath)
                preferences.edit().putString("model_path", savedModel.absolutePath).apply()
                loadedModelPath = savedModel.absolutePath
                isModelReady = true
                modelStatus = "النموذج المحلي جاهز"
            } catch (e: Exception) {
                isModelReady = false
                modelStatus = "تعذرت استعادة النموذج: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                isBusy = false
            }
        }
    }

    LaunchedEffect(selectedConversationId, isModelReady, loadedModelPath) {
        val conversationId = selectedConversationId
        if (isModelReady && conversationId != null) {
            isRestoringContext = true
            try {
                runCatching {
                val history = withContext(Dispatchers.IO) {
                    database.messageDao().getRecent(conversationId, 12).reversed()
                        .map { it.role to it.content }
                }
                provider.restoreConversation(history)
                }.onFailure {
                    isModelReady = false
                    modelStatus = "تعذر تجهيز سياق المحادثة: ${it.message}"
                }
            } finally {
                isRestoringContext = false
            }
        }
    }

    val messagesFlow = remember(selectedConversationId) {
        selectedConversationId?.let { database.messageDao().observeForConversation(it) }
            ?: flowOf(emptyList())
    }
    val messages by messagesFlow.collectAsState(initial = emptyList())
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    val colors = if (isDarkTheme) {
        darkColorScheme(
            primary = DarkAccent,
            onPrimary = Color.White,
            background = DarkBackground,
            surface = DarkSurface,
            onSurface = Color(0xFFE6EDF3),
            onBackground = Color(0xFFE6EDF3)
        )
    } else {
        lightColorScheme(
            primary = LightAccent,
            onPrimary = Color.White,
            background = LightBackground,
            surface = LightSurface,
            onSurface = Color(0xFF1D2433),
            onBackground = Color(0xFF1D2433)
        )
    }

    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("NEXUS AI", style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold)
                            Text(modelStatus, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary, maxLines = 1)
                        }
                        Box {
                            TextButton(onClick = { showHistory = true }) { Text("السجل") }
                            DropdownMenu(expanded = showHistory, onDismissRequest = { showHistory = false }) {
                                conversations.forEach { conversation ->
                                    DropdownMenuItem(
                                        text = { Text(conversation.title, maxLines = 1) },
                                        onClick = {
                                            selectedConversationId = conversation.id
                                            showHistory = false
                                        }
                                    )
                                }
                            }
                        }
                        TextButton(onClick = { showSettings = true }) { Text("الإعدادات") }
                        TextButton(
                            onClick = {
                                scope.launch {
                                    val now = System.currentTimeMillis()
                                    val id = UUID.randomUUID().toString()
                                    database.conversationDao().insert(
                                        ConversationEntity(id, "محادثة جديدة", createdAt = now, updatedAt = now)
                                    )
                                    selectedConversationId = id
                                    draft = ""
                                }
                            }
                        ) { Text("+") }
                    }
                },
                bottomBar = {
                    Column(
                        modifier = Modifier.fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .imePadding().navigationBarsPadding()
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            OutlinedTextField(
                                value = draft,
                                onValueChange = { draft = it },
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("اكتب رسالتك أو استخدم الميكروفون...") },
                                enabled = !isBusy && !isRestoringContext,
                                maxLines = 4,
                                shape = RoundedCornerShape(20.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            OutlinedButton(
                                onClick = {
                                    if (voiceConversationActive && isAssistantSpeaking) {
                                        host.interruptVoicePlayback()
                                        isAssistantSpeaking = false
                                        voiceStatus = "تمت مقاطعة الرد. أعود للاستماع إليك..."
                                    } else if (voiceConversationActive) {
                                        voiceConversationActive = false
                                        host.stopVoice()
                                        voiceStatus = "انتهت المكالمة الصوتية."
                                    } else {
                                        audioPermission.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                enabled = !isRestoringContext && isModelReady,
                                modifier = Modifier.height(54.dp)
                            ) { Text(if (isAssistantSpeaking) "مقاطعة" else if (voiceConversationActive) "إنهاء" else "مكالمة 🎙") }
                            Button(
                                onClick = {
                                    val text = draft.trim()
                                    val conversationId = selectedConversationId
                                    if (text.isNotEmpty() && conversationId != null && !isBusy && isModelReady) {
                                        draft = ""
                                        isBusy = true
                                        scope.launch {
                                            try {
                                                val now = System.currentTimeMillis()
                                                database.messageDao().insert(
                                                    MessageEntity(UUID.randomUUID().toString(), conversationId,
                                                        "user", text, now)
                                                )
                                                val title = text.take(32).ifBlank { "محادثة جديدة" }
                                                database.conversationDao().updateActivity(
                                                    conversationId, title, System.currentTimeMillis()
                                                )
                                                val response = withContext(Dispatchers.Default) {
                                                    provider.generate(text)
                                                }
                                                database.messageDao().insert(
                                                    MessageEntity(UUID.randomUUID().toString(), conversationId,
                                                        "assistant", response.text, System.currentTimeMillis())
                                                )
                                            } catch (e: Exception) {
                                                database.messageDao().insert(
                                                    MessageEntity(UUID.randomUUID().toString(), conversationId,
                                                        "assistant", "حدث خطأ أثناء التوليد: ${e.message ?: "خطأ غير معروف"}",
                                                        System.currentTimeMillis())
                                                )
                                            } finally {
                                                isBusy = false
                                            }
                                        }
                                    }
                                },
                                enabled = draft.isNotBlank() && !isBusy && !isRestoringContext && selectedConversationId != null && isModelReady,
                                modifier = Modifier.height(54.dp),
                                shape = RoundedCornerShape(18.dp)
                            ) { Text(if (isBusy) "..." else "إرسال") }
                        }
                        Text(voiceStatus, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                            modifier = Modifier.padding(top = 3.dp, start = 6.dp))
                    }
                }
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    if (messages.isEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("مرحباً بك في NEXUS AI",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(10.dp))
                            Text("مساعد ذكاء اصطناعي محلي. استورد ملف GGUF لتبدأ المحادثة.",
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = { modelPicker.launch(arrayOf("application/octet-stream", "application/x-gguf", "*/*")) }, enabled = !isBusy) {
                                Text("اختيار ملف النموذج")
                            }
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                            contentPadding = PaddingValues(vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(messages, key = { it.id }) { message ->
                                MessageBubble(
                                    text = message.content,
                                    isUser = message.role == "user",
                                    onSpeak = {
                                        host.speakArabic(
                                            message.content,
                                            onStart = { voiceStatus = "يجري توليد الصوت العربي محلياً" },
                                            onDone = { voiceStatus = "اكتمل تشغيل الرد الصوتي" },
                                            onError = { voiceStatus = "تعذر تشغيل الصوت: $it" }
                                        )
                                    }
                                )
                            }
                            if (isBusy) {
                                item { Text("NEXUS يعالج طلبك محلياً...", color = MaterialTheme.colorScheme.primary) }
                            }
                        }
                    }
                }
            }

            if (showSettings) {
                AlertDialog(
                    onDismissRequest = { showSettings = false },
                    title = { Text("إعدادات NEXUS AI") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()) {
                                Text(if (isDarkTheme) "الوضع الداكن" else "الوضع الفاتح")
                                Switch(
                                    checked = isDarkTheme,
                                    onCheckedChange = {
                                        isDarkTheme = it
                                        preferences.edit().putBoolean("dark_theme", it).apply()
                                    }
                                )
                            }
                            Text("الصوت محلي بالكامل: Moonshine v2 للتعرف على العربية وSupertonic 3 للنطق العربي. بعد تثبيت هذه النسخة لا يحتاج الصوت إلى حزم Android أو اتصال بالإنترنت.",
                                style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(
                                onClick = { modelPicker.launch(arrayOf("application/octet-stream", "application/x-gguf", "*/*")) },
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("تغيير نموذج GGUF") }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showSettings = false }) { Text("إغلاق") }
                    }
                )
            }
        }
    }
}

@Composable
private fun MessageBubble(text: String, isUser: Boolean, onSpeak: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.Start else Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = if (isUser) Color(0xFF344B69) else MaterialTheme.colorScheme.surface,
            contentColor = if (isUser) Color.White else MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.widthIn(max = 330.dp)
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(text)
                if (!isUser) {
                    TextButton(onClick = onSpeak, contentPadding = PaddingValues(top = 4.dp)) {
                        Text("🔊 استمع")
                    }
                }
            }
        }
    }
}
