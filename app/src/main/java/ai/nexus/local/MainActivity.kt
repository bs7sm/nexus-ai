package ai.nexus.local

import android.Manifest
import android.content.Intent
import android.content.Context
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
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
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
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

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    @Volatile private var offlineArabicVoiceReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        textToSpeech = TextToSpeech(applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val arabicVoice = textToSpeech?.voices
                    ?.filter { it.locale.language == "ar" && !it.isNetworkConnectionRequired }
                    ?.sortedByDescending { it.locale.country.equals("SA", ignoreCase = true) }
                    ?.firstOrNull()
                if (arabicVoice != null) {
                    textToSpeech?.voice = arabicVoice
                    textToSpeech?.language = arabicVoice.locale
                    offlineArabicVoiceReady = true
                }
            }
        }
        setContent { NexusChatApp(database = database, host = this) }
    }

    fun startOfflineArabicRecognition(onResult: (String) -> Unit, reportError: (String) -> Unit) {
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            reportError("لا تتوفر خدمة تعرف صوت محلية على الجهاز. لن نستخدم التعرف السحابي.")
            return
        }
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onResults(results: Bundle?) {
                    val spoken = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    if (spoken.isNotBlank()) onResult(spoken)
                    else reportError("لم أتمكن من فهم الكلام، حاول مرة أخرى.")
                }
                override fun onError(error: Int) {
                    val message = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "لم أفهم الكلام."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "لم أسمع كلاماً."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "لم يتم منح إذن الميكروفون."
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "حزمة التعرف العربية غير متاحة محلياً على الجهاز."
                        else -> "تعذر التعرف على الصوت (رمز $error)."
                    }
                    reportError(message)
                }
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-SA")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            startListening(intent)
        }
    }

    fun speakOfflineArabic(
        text: String,
        onDone: () -> Unit = {},
        onError: () -> Unit = {}
    ): Boolean {
        val tts = textToSpeech
        if (!offlineArabicVoiceReady || tts == null) return false
        val utteranceId = "nexus-${System.currentTimeMillis()}"
        tts.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { runOnUiThread { onDone() } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { runOnUiThread { onError() } }
            override fun onError(utteranceId: String?, errorCode: Int) { runOnUiThread { onError() } }
        })
        return tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId) == TextToSpeech.SUCCESS
    }

    fun stopVoice() {
        runCatching { speechRecognizer?.cancel() }
        runCatching { textToSpeech?.stop() }
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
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
    var voiceStatus by remember { mutableStateOf("المكالمة الصوتية المحلية تتطلب توفر التعرف والنطق العربيين دون اتصال") }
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

    fun beginVoiceTurn() {
        if (!voiceConversationActive || isBusy || isRestoringContext || !isModelReady) return
        voiceStatus = "أستمع إليك الآن... تحدث بالعربية"
        host.startOfflineArabicRecognition(
            onResult = { spoken ->
                if (voiceConversationActive) {
                    scope.launch {
                        val conversationId = selectedConversationId
                        if (conversationId == null) {
                            voiceConversationActive = false
                            voiceStatus = "أنشئ محادثة أولاً."
                            return@launch
                        }
                        isBusy = true
                        try {
                            val now = System.currentTimeMillis()
                            database.messageDao().insert(
                                MessageEntity(UUID.randomUUID().toString(), conversationId, "user", spoken, now)
                            )
                            database.conversationDao().updateActivity(conversationId, spoken.take(32), now)
                            voiceStatus = "أفكر في الرد..."
                            val response = withContext(Dispatchers.Default) { provider.generate(spoken) }
                            database.messageDao().insert(
                                MessageEntity(UUID.randomUUID().toString(), conversationId, "assistant", response.text, System.currentTimeMillis())
                            )
                            if (voiceConversationActive) {
                                voiceStatus = "أجيبك صوتياً..."
                                val started = host.speakOfflineArabic(
                                    text = response.text,
                                    onDone = {
                                        isAssistantSpeaking = false
                                        if (voiceConversationActive) beginVoiceTurn()
                                    },
                                    onError = {
                                        isAssistantSpeaking = false
                                        voiceConversationActive = false
                                        voiceStatus = "تعذر تشغيل الصوت العربي المحلي."
                                    }
                                )
                                isAssistantSpeaking = started
                                if (!started) {
                                    voiceConversationActive = false
                                    voiceStatus = "لا يوجد صوت عربي مثبت يعمل دون اتصال. أوقفت المكالمة الصوتية."
                                }
                            }
                        } catch (e: Exception) {
                            voiceConversationActive = false
                            voiceStatus = "توقفت المكالمة بسبب خطأ: ${e.message ?: e.javaClass.simpleName}"
                        } finally {
                            isBusy = false
                        }
                    }
                }
            },
            reportError = { error ->
                voiceStatus = error
                voiceConversationActive = false
            }
        )
    }

    val audioPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (isModelReady) {
                voiceConversationActive = true
                beginVoiceTurn()
            } else {
                voiceStatus = "حمّل نموذج الذكاء الاصطناعي أولاً لبدء المكالمة."
            }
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
                                        host.stopVoice()
                                        isAssistantSpeaking = false
                                        voiceStatus = "تمت مقاطعة الرد. أستمع إليك..."
                                        beginVoiceTurn()
                                    } else if (voiceConversationActive) {
                                        voiceConversationActive = false
                                        host.stopVoice()
                                        voiceStatus = "انتهت المكالمة الصوتية."
                                    } else {
                                        audioPermission.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                enabled = !isBusy && !isRestoringContext && isModelReady,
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
                                        val ok = host.speakOfflineArabic(message.content)
                                        voiceStatus = if (ok) "يجري نطق الرد بصوت عربي محلي"
                                            else "لا يوجد صوت عربي مثبت يعمل دون اتصال على الجهاز."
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
                            Text("وضع المكالمة يستمع ثم يجيب صوتياً ويعود للاستماع تلقائياً. يعتمد حالياً على حزم Android العربية غير المتصلة المثبتة على الجهاز.",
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
