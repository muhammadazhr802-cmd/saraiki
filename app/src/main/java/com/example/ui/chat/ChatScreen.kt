@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.example.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.UiState
import com.example.data.model.ChatMessage
import com.example.data.model.ChatModelOption
import com.example.data.model.ChatPersonaPreset
import com.example.data.model.ChatSession
import com.example.ui.theme.SonoraCoral
import com.example.ui.theme.SonoraCyan
import com.example.ui.theme.SonoraViolet

@Composable
fun ChatScreen(viewModel: ChatViewModel) {
    val sessionsState by viewModel.sessionsState.collectAsStateWithLifecycle()
    val selectedSessionId by viewModel.selectedSessionId.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val draftModel by viewModel.draftModel.collectAsStateWithLifecycle()
    val draftPersona by viewModel.draftPersona.collectAsStateWithLifecycle()
    val draftInstruction by viewModel.draftSystemInstruction.collectAsStateWithLifecycle()
    val streamingReply by viewModel.streamingReply.collectAsStateWithLifecycle()
    val isSending by viewModel.isSending.collectAsStateWithLifecycle()
    val chatError by viewModel.chatError.collectAsStateWithLifecycle()

    val sessions = (sessionsState as? UiState.Success)?.data.orEmpty()
    val activeSession = sessions.firstOrNull { it.id == selectedSessionId }
    val messages = (messagesState as? UiState.Success)?.data.orEmpty()

    val activeModel = ChatModelOption.fromId(activeSession?.modelId ?: draftModel.modelId)
    val activePersona = ChatPersonaPreset.fromName(activeSession?.personaName ?: draftPersona.displayName)
    val activeInstruction = activeSession?.systemInstruction ?: draftInstruction

    var inputText by remember { mutableStateOf("") }
    var showSessionsSheet by remember { mutableStateOf(false) }
    var showConfigSheet by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(messages.size, streamingReply) {
        val total = messages.size + if (streamingReply != null) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 16.dp)
    ) {
        // Header row with thread picker, new chat, and role/system instruction config
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clickable { showSessionsSheet = true }
                    .testTag("chat_sessions_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Forum,
                        contentDescription = "Chat threads",
                        tint = SonoraCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeSession?.title ?: "New Conversation",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${activePersona.displayName} · ${sessions.size} saved",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            IconButton(
                onClick = { viewModel.startNewSessionDraft() },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("new_chat_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddComment,
                    contentDescription = "New chat thread",
                    tint = SonoraCoral
                )
            }

            IconButton(
                onClick = { showConfigSheet = true },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("chat_config_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Configure model and system instruction",
                    tint = SonoraViolet
                )
            }
        }

        // Model selector strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ChatModelOption.entries.forEach { option ->
                val isSelected = activeModel == option
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        viewModel.updateModelAndRole(
                            activeSession = activeSession,
                            title = activeSession?.title ?: "",
                            model = option,
                            persona = activePersona,
                            systemInstruction = activeInstruction
                        )
                    },
                    label = {
                        Text(
                            text = "${option.modelId} (${option.badge})",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SonoraCyan.copy(alpha = 0.2f),
                        selectedLabelColor = SonoraCyan
                    ),
                    modifier = Modifier.testTag("chat_model_${option.modelId}")
                )
            }
        }

        // System Instruction Banner
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = SonoraViolet.copy(alpha = 0.1f),
            border = BorderStroke(1.dp, SonoraViolet.copy(alpha = 0.3f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
                .clickable { showConfigSheet = true }
                .testTag("chat_role_banner")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Psychology,
                    contentDescription = null,
                    tint = SonoraViolet,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Role (${activePersona.displayName}): $activeInstruction",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (chatError != null) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = chatError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { viewModel.clearError() }) {
                        Text("Dismiss")
                    }
                }
            }
        }

        // Messages thread
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                messagesState is UiState.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                messagesState is UiState.Error -> {
                    Text(
                        text = (messagesState as UiState.Error).message,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                messages.isEmpty() && streamingReply == null -> {
                    ChatEmptyState(
                        activeModel = activeModel,
                        persona = activePersona,
                        onPromptSelected = { starter ->
                            viewModel.sendMessage(starter, activeSession, messages)
                        }
                    )
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(messages, key = { it.id }) { msg ->
                            ChatMessageBubble(
                                message = msg,
                                onCopy = { clipboard.setText(AnnotatedString(msg.text)) }
                            )
                        }
                        if (streamingReply != null) {
                            item(key = "streaming_reply") {
                                ChatMessageBubble(
                                    message = ChatMessage(
                                        id = "streaming",
                                        role = "model",
                                        text = streamingReply.orEmpty().ifBlank { "Thinking..." },
                                        modelId = activeModel.modelId
                                    ),
                                    isStreaming = true,
                                    onCopy = {}
                                )
                            }
                        }
                    }
                }
            }
        }

        // Composer bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text("Ask ${activeModel.label}...") },
                maxLines = 4,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_message_input")
            )

            Surface(
                shape = CircleShape,
                color = if (inputText.isNotBlank() && !isSending) SonoraCoral else MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .size(52.dp)
                    .testTag("chat_send_button")
            ) {
                IconButton(
                    onClick = {
                        val toSend = inputText
                        inputText = ""
                        viewModel.sendMessage(toSend, activeSession, messages)
                    },
                    enabled = inputText.isNotBlank() && !isSending
                ) {
                    if (isSending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Send message",
                            tint = if (inputText.isNotBlank()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showSessionsSheet) {
        ChatSessionsBottomSheet(
            sessions = sessions,
            selectedId = selectedSessionId,
            onSelect = {
                viewModel.selectSession(it)
                showSessionsSheet = false
            },
            onCreateNew = {
                viewModel.startNewSessionDraft()
                showSessionsSheet = false
            },
            onDelete = { viewModel.deleteSession(it.id) },
            onDismiss = { showSessionsSheet = false }
        )
    }

    if (showConfigSheet) {
        ChatConfigBottomSheet(
            initialTitle = activeSession?.title ?: "",
            initialModel = activeModel,
            initialPersona = activePersona,
            initialInstruction = activeInstruction,
            isNewSession = activeSession == null,
            onSave = { title, model, persona, instruction ->
                if (activeSession == null) {
                    viewModel.createNewSession(title, model, persona, instruction)
                } else {
                    viewModel.updateModelAndRole(activeSession, title, model, persona, instruction)
                }
                showConfigSheet = false
            },
            onDismiss = { showConfigSheet = false }
        )
    }
}

@Composable
private fun ChatMessageBubble(
    message: ChatMessage,
    isStreaming: Boolean = false,
    onCopy: () -> Unit
) {
    val isUser = message.role == "user"
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isUser) 18.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 18.dp
            ),
            color = if (isUser) {
                SonoraCoral.copy(alpha = 0.2f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
            border = BorderStroke(
                1.dp,
                if (isUser) SonoraCoral.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier.widthIn(max = 520.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isUser) "You" else message.modelId,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUser) SonoraCoral else SonoraCyan,
                        fontWeight = FontWeight.Bold
                    )
                    if (!isUser && !isStreaming) {
                        Spacer(modifier = Modifier.weight(1f))
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy response",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(15.dp)
                                .clickable { onCopy() }
                        )
                    }
                }
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun ChatEmptyState(
    activeModel: ChatModelOption,
    persona: ChatPersonaPreset,
    onPromptSelected: (String) -> Unit
) {
    val starters = listOf(
        "Design a warm analog synth pad chain for an ambient intro",
        "Compare deep reasoning vs fast flash tradeoffs for live audio",
        "Write a 4-bar chorus hook about neon rain over Tokyo"
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = SonoraCyan.copy(alpha = 0.14f),
            modifier = Modifier.size(64.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Psychology,
                    contentDescription = null,
                    tint = SonoraCyan,
                    modifier = Modifier.size(32.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "${activeModel.label} · ${persona.displayName}",
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = activeModel.description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(18.dp))
        starters.forEach { prompt ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clickable { onPromptSelected(prompt) }
            ) {
                Text(
                    text = prompt,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
    }
}

@Composable
private fun ChatSessionsBottomSheet(
    sessions: List<ChatSession>,
    selectedId: String?,
    onSelect: (ChatSession) -> Unit,
    onCreateNew: () -> Unit,
    onDelete: (ChatSession) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Saved Conversations", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onCreateNew) {
                    Text("+ New Thread")
                }
            }
            if (sessions.isEmpty()) {
                Text(
                    text = "No saved threads yet. Send a message to start syncing to Firestore.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(sessions, key = { it.id }) { session ->
                        val isCurrent = session.id == selectedId
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (isCurrent) SonoraCyan.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(
                                1.dp,
                                if (isCurrent) SonoraCyan else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(session) }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(session.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${session.modelId} · ${session.messageCount} msgs",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = session.lastMessagePreview,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { onDelete(session) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete conversation",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ChatConfigBottomSheet(
    initialTitle: String,
    initialModel: ChatModelOption,
    initialPersona: ChatPersonaPreset,
    initialInstruction: String,
    isNewSession: Boolean,
    onSave: (String, ChatModelOption, ChatPersonaPreset, String) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf(initialTitle) }
    var model by remember { mutableStateOf(initialModel) }
    var persona by remember { mutableStateOf(initialPersona) }
    var instruction by remember { mutableStateOf(initialInstruction) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = if (isNewSession) "Configure New Chat" else "Chat Model & System Role",
                style = MaterialTheme.typography.headlineMedium
            )

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Thread Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text("Gemini Model", style = MaterialTheme.typography.titleMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ChatModelOption.entries.forEach { option ->
                    FilterChip(
                        selected = model == option,
                        onClick = { model = option },
                        label = { Text("${option.modelId} · ${option.badge}") }
                    )
                }
            }

            Text("Chatbot Role Preset", style = MaterialTheme.typography.titleMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ChatPersonaPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = persona == preset,
                        onClick = {
                            persona = preset
                            if (preset != ChatPersonaPreset.CUSTOM) {
                                instruction = preset.systemInstruction
                            }
                        },
                        label = { Text(preset.displayName) }
                    )
                }
            }

            OutlinedTextField(
                value = instruction,
                onValueChange = {
                    instruction = it
                    persona = ChatPersonaPreset.CUSTOM
                },
                label = { Text("System Instruction") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("chat_system_instruction_input")
            )

            Button(
                onClick = { onSave(title, model, persona, instruction) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("chat_config_save_button")
            ) {
                Text(if (isNewSession) "Create Thread" else "Apply Settings")
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}
