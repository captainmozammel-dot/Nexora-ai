package com.nexora.ai

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Bg = Color(0xFF080A12)
private val Panel = Color(0xFF111522)
private val Purple = Color(0xFF8B5CF6)
private val Blue = Color(0xFF38BDF8)
private val MainText = Color(0xFFF4F2FF)
private val Muted = Color(0xFF9299AD)
private val ErrorBubble = Color(0xFF3A1A24)
private val ErrorText = Color(0xFFFFB4C0)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Store.init(applicationContext)
        setContent { NexoraApp() }
    }
}

@Composable
fun NexoraApp() {
    val context = LocalContext.current
    var prompt by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val messages = remember { mutableStateListOf<ChatMessage>().apply { addAll(Store.loadMessages()) } }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var handle by remember { mutableStateOf<StreamHandle?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    // Keep the newest text in view while a reply streams in.
    LaunchedEffect(messages.size, messages.lastOrNull()?.text?.length) {
        if (messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex)
    }

    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (result.resultCode == Activity.RESULT_OK && !spoken.isNullOrBlank()) {
            prompt = (prompt + " " + spoken).trim()
        }
    }

    fun stopReply() {
        handle?.cancel()
        job?.cancel()
        loading = false
        // Drop an empty placeholder if nothing had streamed in yet.
        if (messages.isNotEmpty() && !messages.last().fromUser && messages.last().text.isBlank()) {
            messages.removeAt(messages.lastIndex)
        }
        Store.saveMessages(messages)
    }

    fun send() {
        val question = prompt.trim()
        if (question.isEmpty() || loading) return
        messages.add(ChatMessage(question, true))
        prompt = ""
        val key = Store.effectiveKey()
        if (key.isBlank()) {
            messages.add(ChatMessage("To get live AI replies, tap the gear icon, paste your Gemini API key, and press Save. You can create a free key at aistudio.google.com/app/apikey.", false, isError = true))
            Store.saveMessages(messages)
            return
        }
        val history = messages.toList()
        val model = Store.model
        messages.add(ChatMessage("", false))            // placeholder that fills in as text streams
        val placeholderIndex = messages.lastIndex
        val h = StreamHandle()
        handle = h
        loading = true
        job = scope.launch {
            try {
                val finalText = withContext(Dispatchers.IO) {
                    GeminiClient.stream(key, model, history, h) { partial ->
                        mainHandler.post {
                            if (!h.cancelled && placeholderIndex < messages.size) {
                                messages[placeholderIndex] = ChatMessage(partial, false)
                            }
                        }
                    }
                }
                if (!h.cancelled && placeholderIndex < messages.size) {
                    messages[placeholderIndex] = ChatMessage(finalText, false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: GeminiException) {
                if (!h.cancelled && placeholderIndex < messages.size) {
                    messages[placeholderIndex] = ChatMessage(e.message ?: "AI service error.", false, isError = true)
                }
            } catch (e: Exception) {
                if (!h.cancelled && placeholderIndex < messages.size) {
                    messages[placeholderIndex] = ChatMessage("Something went wrong. Please try again.", false, isError = true)
                }
            } finally {
                if (!h.cancelled) {
                    loading = false
                    Store.saveMessages(messages)
                }
            }
        }
    }

    fun newChat() {
        if (loading) stopReply()
        messages.clear()
        Store.saveMessages(messages)
    }

    MaterialTheme(colorScheme = darkColorScheme(
        background = Bg, surface = Panel, primary = Purple,
        onBackground = MainText, onSurface = MainText
    )) {
        Row(Modifier.fillMaxSize().background(Bg)) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 18.dp)) {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(42.dp).background(
                            Brush.linearGradient(listOf(Purple, Blue)), RoundedCornerShape(14.dp)
                        ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.AutoAwesome, null, tint = Color.White)
                    }
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text("NEXORA", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                        Text("AI ASSISTANT", color = Muted, fontSize = 9.sp, letterSpacing = 2.sp)
                    }
                    IconButton(onClick = { newChat() }) {
                        Icon(Icons.Default.Add, "New chat", tint = Muted)
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, "Settings", tint = Muted)
                    }
                }
                Spacer(Modifier.height(20.dp))
                if (messages.isEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier.size(76.dp).background(
                                Brush.linearGradient(listOf(Purple.copy(alpha = .3f), Blue.copy(alpha = .2f))),
                                RoundedCornerShape(26.dp)
                            ), contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.AutoAwesome, null, tint = Color(0xFFC4B5FD), modifier = Modifier.size(34.dp))
                        }
                        Spacer(Modifier.height(22.dp))
                        Text("A new way to think.", fontSize = 25.sp, fontWeight = FontWeight.Bold)
                        Text("Ask anything. Create something extraordinary.", color = Muted, fontSize = 13.sp)
                        Spacer(Modifier.height(25.dp))
                        Suggestion("✦  Explain a complex topic", "Explain quantum computing simply") { prompt = it }
                        Suggestion("✧  Help me write", "Help me write a professional email") { prompt = it }
                        Suggestion("⌘  Brainstorm ideas", "Give me creative app ideas") { prompt = it }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        state = listState,
                        contentPadding = PaddingValues(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(messages) { msg -> MessageBubble(msg) }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 7.dp)
                        .background(Panel, RoundedCornerShape(22.dp))
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = prompt, onValueChange = { prompt = it },
                        modifier = Modifier.weight(1f),
                        textStyle = TextStyle(color = MainText, fontSize = 15.sp),
                        cursorBrush = Brush.linearGradient(listOf(Purple, Blue)),
                        decorationBox = { inner ->
                            Box {
                                if (prompt.isEmpty()) Text("Message Nexora…", color = Muted, fontSize = 15.sp)
                                inner()
                            }
                        },
                        maxLines = 5
                    )
                    IconButton(onClick = {
                        try {
                            speech.launch(
                                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    .putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to Nexora")
                            )
                        } catch (e: ActivityNotFoundException) {
                            Toast.makeText(context, "Voice input isn't available on this device.", Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Icon(Icons.Default.Mic, "Voice input", tint = Muted, modifier = Modifier.size(22.dp))
                    }
                    Box(
                        Modifier.size(40.dp).background(
                            Brush.linearGradient(listOf(Purple, Blue)), CircleShape
                        ).clickable { if (loading) stopReply() else send() },
                        contentAlignment = Alignment.Center
                    ) {
                        if (loading) Icon(Icons.Default.Stop, "Stop", tint = Color.White)
                        else Icon(Icons.Default.ArrowUpward, "Send", tint = Color.White)
                    }
                }
                Text(
                    "Nexora can make mistakes. Verify important information.",
                    color = Color(0xFF626A7D), fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp)
                )
            }
        }
        if (showSettings) {
            SettingsDialog(
                onDismiss = { showSettings = false },
                onClearHistory = { newChat(); showSettings = false }
            )
        }
    }
}

@Composable
fun SettingsDialog(onDismiss: () -> Unit, onClearHistory: () -> Unit) {
    var key by remember { mutableStateOf(Store.apiKey) }
    var model by remember { mutableStateOf(Store.model) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text("Nexora settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Your key stays on this device and is sent only to Google's Gemini API. Get one free at aistudio.google.com/app/apikey",
                    color = Muted, fontSize = 12.sp
                )
                OutlinedTextField(
                    value = key, onValueChange = { key = it },
                    label = { Text("Gemini API key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation()
                )
                OutlinedTextField(
                    value = model, onValueChange = { model = it },
                    label = { Text("Model") },
                    singleLine = true
                )
                TextButton(onClick = onClearHistory) { Text("Clear chat history") }
                Text("Version 1.1", color = Muted, fontSize = 11.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                Store.apiKey = key
                Store.model = model.ifBlank { GeminiClient.DEFAULT_MODEL }
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun Suggestion(label: String, value: String, onClick: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .background(Panel, RoundedCornerShape(14.dp))
            .clickable { onClick(value) }.padding(15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color(0xFFD5D1E8), fontSize = 13.sp)
    }
}

@Composable
fun MessageBubble(message: ChatMessage) {
    val bubbleColor = when {
        message.isError -> ErrorBubble
        message.fromUser -> Color(0xFF292044)
        else -> Panel
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.fromUser) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier.widthIn(max = 310.dp)
                .background(bubbleColor, RoundedCornerShape(18.dp)).padding(14.dp)
        ) {
            Text(
                if (message.fromUser) "YOU" else "NEXORA AI",
                color = if (message.fromUser) Color(0xFFC4B5FD) else Blue,
                fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp
            )
            Spacer(Modifier.height(6.dp))
            if (message.text.isBlank()) {
                Text("Thinking…", color = Muted, fontSize = 14.sp)
            } else {
                SelectionContainer {
                    Text(message.text, color = if (message.isError) ErrorText else MainText, fontSize = 14.sp, lineHeight = 21.sp)
                }
            }
        }
    }
}
