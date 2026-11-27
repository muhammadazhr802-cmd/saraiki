@file:OptIn(ExperimentalLayoutApi::class)

package com.example.ui.voice

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.UiState
import com.example.data.model.LiveModelOption
import com.example.data.model.LiveVoiceOption
import com.example.data.model.VoiceSession
import com.example.ui.theme.SonoraCoral
import com.example.ui.theme.SonoraCyan
import com.example.ui.theme.SonoraEmerald
import com.example.ui.theme.SonoraViolet

@Composable
fun LiveVoiceScreen(viewModel: LiveVoiceViewModel) {
    val context = LocalContext.current
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val selectedModel by viewModel.selectedModel.collectAsStateWithLifecycle()
    val selectedVoice by viewModel.selectedVoice.collectAsStateWithLifecycle()
    val transcriptLines by viewModel.transcriptLines.collectAsStateWithLifecycle()
    val elapsedSeconds by viewModel.elapsedSeconds.collectAsStateWithLifecycle()
    val historyState by viewModel.historyState.collectAsStateWithLifecycle()
    val saveFeedback by viewModel.saveFeedback.collectAsStateWithLifecycle()

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            viewModel.startLiveConversation(true)
        }
    }

    var textNudge by remember { mutableStateOf("") }
    val isActive = connectionState is LiveConnectionState.Active
    val isConnecting = connectionState is LiveConnectionState.Connecting

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Live Voice Studio", style = MaterialTheme.typography.headlineMedium)
                Text(
                    text = "Bidirectional real-time voice conversation powered by Gemini Live API.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LiveModelOption.entries.forEach { option ->
                    FilterChip(
                        selected = selectedModel == option,
                        onClick = { viewModel.setModel(option) },
                        enabled = !isActive && !isConnecting,
                        label = { Text(option.label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("live_model_${option.modelId}")
                    )
                }
            }
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LiveVoiceOption.entries.forEach { voice ->
                    FilterChip(
                        selected = selectedVoice == voice,
                        onClick = { viewModel.setVoice(voice) },
                        enabled = !isActive && !isConnecting,
                        label = { Text("${voice.voiceName} · ${voice.tone}", style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }

        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    1.dp,
                    if (isActive) SonoraCoral.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    LiveAcousticOrb(
                        isActive = isActive,
                        isConnecting = isConnecting
                    )

                    Text(
                        text = when (connectionState) {
                            LiveConnectionState.Idle -> "Ready · ${selectedVoice.voiceName} (${selectedModel.modelId})"
                            LiveConnectionState.Connecting -> "Connecting to Gemini Live API..."
                            LiveConnectionState.Active -> "Live · %02d:%02d".format(elapsedSeconds / 60, elapsedSeconds % 60)
                            is LiveConnectionState.Error -> "Connection Error"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isActive) SonoraEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (!hasMicPermission) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = SonoraCoral.copy(alpha = 0.14f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.record_permission_required),
                                style = MaterialTheme.typography.bodySmall,
                                color = SonoraCoral,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    if (connectionState is LiveConnectionState.Error) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = (connectionState as LiveConnectionState.Error).message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { viewModel.clearFeedback() }) {
                                    Text("Dismiss")
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            if (isActive || isConnecting) {
                                viewModel.stopLiveConversation(saveToCloud = true)
                            } else if (!hasMicPermission) {
                                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                viewModel.startLiveConversation(true)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isActive) MaterialTheme.colorScheme.error else SonoraCoral,
                            contentColor = Color(0xFF1A0703)
                        ),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("live_voice_toggle_button")
                    ) {
                        if (isConnecting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Connecting...")
                        } else {
                            Icon(
                                imageVector = if (isActive) Icons.Rounded.CallEnd else Icons.Rounded.Mic,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = when {
                                    isActive -> "End & Save Voice Session"
                                    !hasMicPermission -> stringResource(R.string.grant_mic_permission)
                                    else -> "Start Live Conversation"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (isActive) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = textNudge,
                                onValueChange = { textNudge = it },
                                placeholder = { Text("Send text context mid-call...") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("live_text_nudge_input")
                            )
                            IconButton(
                                onClick = {
                                    viewModel.sendTextNudge(textNudge)
                                    textNudge = ""
                                },
                                enabled = textNudge.isNotBlank(),
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("live_text_nudge_send")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "Send text to live session",
                                    tint = SonoraCyan
                                )
                            }
                        }
                    }
                }
            }
        }

        if (saveFeedback != null) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = saveFeedback.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { viewModel.clearFeedback() }) {
                            Text("OK")
                        }
                    }
                }
            }
        }

        if (transcriptLines.isNotEmpty()) {
            item {
                Text("Live Transcript", style = MaterialTheme.typography.titleMedium)
            }
            items(transcriptLines) { line ->
                val isUser = line.speaker == "You"
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isUser) SonoraCoral.copy(alpha = 0.14f) else SonoraCyan.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = line.speaker,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isUser) SonoraCoral else SonoraCyan
                        )
                        Text(text = line.text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        item {
            Text(
                text = "Saved Voice Sessions",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        when (val state = historyState) {
            UiState.Loading -> {
                item {
                    CircularProgressIndicator(modifier = Modifier.padding(16.dp))
                }
            }
            is UiState.Error -> {
                item {
                    Text(state.message, color = MaterialTheme.colorScheme.error)
                }
            }
            is UiState.Success -> {
                if (state.data.isEmpty()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Your completed Live API voice conversations will be archived here.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(state.data, key = { it.id }) { session ->
                        SavedVoiceSessionCard(
                            session = session,
                            onDelete = { viewModel.deleteVoiceSession(session.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveAcousticOrb(isActive: Boolean, isConnecting: Boolean) {
    val infinite = rememberInfiniteTransition(label = "orb")
    val pulse by infinite.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 900 else 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(150.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val baseRadius = size.minDimension / 3.1f
            val ringColor = when {
                isActive -> SonoraCoral
                isConnecting -> SonoraViolet
                else -> SonoraCyan
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(ringColor.copy(alpha = 0.35f), Color.Transparent)
                ),
                radius = baseRadius * pulse * 1.4f,
                center = center
            )
            drawCircle(
                color = ringColor.copy(alpha = if (isActive) 0.7f else 0.35f),
                radius = baseRadius * pulse,
                center = Offset(size.width / 2f, size.height / 2f),
                style = Stroke(width = 3.dp.toPx())
            )
            drawCircle(
                color = ringColor.copy(alpha = 0.2f),
                radius = baseRadius * 0.8f
            )
        }
        Surface(
            shape = CircleShape,
            color = if (isActive) SonoraCoral else SonoraCyan.copy(alpha = 0.2f),
            modifier = Modifier.size(64.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = "Voice orb",
                    tint = if (isActive) Color(0xFF1A0703) else SonoraCyan,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
private fun SavedVoiceSessionCard(
    session: VoiceSession,
    onDelete: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${session.voiceName} · ${session.modelId}",
                    style = MaterialTheme.typography.labelMedium,
                    color = SonoraCyan,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "%02d:%02d".format(session.durationSeconds / 60, session.durationSeconds % 60),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete voice log",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
            Text(
                text = session.transcript,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
