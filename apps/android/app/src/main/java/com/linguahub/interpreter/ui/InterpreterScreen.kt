package com.linguahub.interpreter.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linguahub.interpreter.model.CaptureMode
import com.linguahub.interpreter.model.ConnectionState
import com.linguahub.interpreter.model.InterpretationDirection
import com.linguahub.interpreter.model.InterpreterSettings
import com.linguahub.interpreter.model.LiveVoice
import com.linguahub.interpreter.model.TranscriptTurn
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InterpreterScreen(
    state: InterpreterUiState,
    onStartRequested: () -> Unit,
    onStop: () -> Unit,
    onPttStart: () -> Unit,
    onPttEnd: () -> Unit,
    onCycleDirection: () -> Unit,
    onToggleFaceToFace: () -> Unit,
    onClearTurns: () -> Unit,
    onOpenSettings: () -> Unit,
    onCloseSettings: () -> Unit,
    onSaveSettings: (InterpreterSettings) -> Unit,
    onLoadModels: (String) -> Unit,
    onDismissError: () -> Unit,
) {
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(state.turns.size, state.turns.lastOrNull()?.translatedText) {
        if (state.turns.isNotEmpty()) {
            listState.animateScrollToItem(state.turns.lastIndex)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("LinguaHub Dịch", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(
                            text = "Gemini Live · ${state.settings.direction.shortLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onToggleFaceToFace) {
                        Icon(
                            imageVector = Icons.Rounded.ScreenRotation,
                            contentDescription = "Chế độ đối diện",
                            tint = if (state.faceToFaceMode) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (state.turns.isNotEmpty()) {
                        IconButton(onClick = onClearTurns) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Xóa hội thoại")
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Cài đặt")
                    }
                },
            )
        },
        bottomBar = {
            ControlDock(
                state = state,
                onStartRequested = onStartRequested,
                onStop = onStop,
                onPttStart = onPttStart,
                onPttEnd = onPttEnd,
                onCycleDirection = onCycleDirection,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (state.faceToFaceMode) {
                val latestTranslated = state.turns.lastOrNull { it.translatedText.isNotBlank() }?.translatedText
                    ?: "Bản dịch trực tiếp sẽ hiện ở đây cho người đối diện"
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.38f)
                        .rotate(180f),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = latestTranslated,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                HorizontalDivider()
            }

            if (state.errorMessage != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = state.errorMessage,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        OutlinedButton(onClick = onDismissError) {
                            Text("Đóng")
                        }
                    }
                }
            }

            if (state.turns.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(if (state.faceToFaceMode) 0.62f else 1f)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Phiên dịch giọng nói trực tiếp",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (state.settings.apiKey.isBlank()) {
                                "Bấm biểu tượng Cài đặt (⚙) để nhập khóa API Gemini, sau đó bấm Micro để giao tiếp 2 chiều Việt ↔ Anh."
                            } else {
                                "Bấm nút Micro bên dưới và nói tự nhiên bằng tiếng Việt hoặc tiếng Anh — AI sẽ phiên dịch & phát loa ngay lập tức."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(if (state.faceToFaceMode) 0.62f else 1f),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.turns, key = { it.id }) { turn ->
                        TurnCard(
                            turn = turn,
                            onCopy = { text -> clipboard.setText(AnnotatedString(text)) },
                        )
                    }
                }
            }
        }
    }

    if (state.showSettings) {
        ModalBottomSheet(onDismissRequest = onCloseSettings) {
            SettingsSheetContent(
                initial = state.settings,
                availableModels = state.availableModels,
                isLoadingModels = state.isLoadingModels,
                modelsStatus = state.modelsStatus,
                onLoadModels = onLoadModels,
                onSave = {
                    onSaveSettings(it)
                    onCloseSettings()
                },
                onCancel = onCloseSettings,
            )
        }
    }
}

@Composable
private fun TurnCard(
    turn: TranscriptTurn,
    onCopy: (String) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            if (turn.spokenText.isNotBlank()) {
                Text(
                    text = turn.spokenText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (turn.spokenText.isNotBlank() && turn.translatedText.isNotBlank()) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
            }
            if (turn.translatedText.isNotBlank()) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = turn.translatedText,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    IconButton(
                        onClick = { onCopy(turn.translatedText) },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Sao chép bản dịch",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            } else {
                Text(
                    text = "Đang phiên dịch…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun ControlDock(
    state: InterpreterUiState,
    onStartRequested: () -> Unit,
    onStop: () -> Unit,
    onPttStart: () -> Unit,
    onPttEnd: () -> Unit,
    onCycleDirection: () -> Unit,
) {
    val pulseScale by animateFloatAsState(
        targetValue = 1f + (state.micLevel * 0.35f),
        label = "micPulse",
    )

    Surface(
        tonalElevation = 4.dp,
        shadowElevation = 8.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AssistChip(
                    onClick = onCycleDirection,
                    label = { Text(state.settings.direction.shortLabel) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                )
                Text(
                    text = state.connectionState.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = when (state.connectionState) {
                        ConnectionState.READY -> Color(0xFF15803D)
                        ConnectionState.AI_SPEAKING -> MaterialTheme.colorScheme.primary
                        ConnectionState.ERROR -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            Spacer(Modifier.height(12.dp))

            if (state.settings.captureMode == CaptureMode.PUSH_TO_TALK && state.isSessionActive) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    FilledTonalIconButton(onClick = onStop, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Rounded.Stop, contentDescription = "Ngắt phiên")
                    }
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(78.dp)
                                .scale(if (state.isPttPressed) pulseScale else 1f)
                                .clip(CircleShape)
                                .background(
                                    if (state.isPttPressed) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                    else Color.Transparent,
                                ),
                        )
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(
                                    if (state.isPttPressed) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.secondaryContainer,
                                )
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onPress = {
                                            onPttStart()
                                            tryAwaitRelease()
                                            onPttEnd()
                                        },
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = "Giữ để nói",
                                modifier = Modifier.size(30.dp),
                                tint = if (state.isPttPressed) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                    Spacer(Modifier.width(52.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (state.isPttPressed) "Đang nghe… thả tay để dịch" else "Giữ nút Micro để nói",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Box(contentAlignment = Alignment.Center) {
                    if (state.isSessionActive) {
                        Box(
                            modifier = Modifier
                                .size(82.dp)
                                .scale(pulseScale)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                        )
                    }
                    Button(
                        onClick = if (state.isSessionActive) onStop else onStartRequested,
                        shape = CircleShape,
                        modifier = Modifier.size(68.dp),
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Icon(
                            imageVector = if (state.isSessionActive) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = if (state.isSessionActive) "Dừng phiên dịch" else "Bắt đầu phiên dịch",
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (state.isSessionActive) "Chạm để dừng" else "Chạm để bắt đầu giao tiếp",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SettingsSheetContent(
    initial: InterpreterSettings,
    availableModels: List<String>,
    isLoadingModels: Boolean,
    modelsStatus: String?,
    onLoadModels: (String) -> Unit,
    onSave: (InterpreterSettings) -> Unit,
    onCancel: () -> Unit,
) {
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var showKey by remember { mutableStateOf(false) }
    var model by remember { mutableStateOf(initial.model) }
    var voice by remember { mutableStateOf(initial.voice) }
    var direction by remember { mutableStateOf(initial.direction) }
    var captureMode by remember { mutableStateOf(initial.captureMode) }
    var muteWhileAi by remember { mutableStateOf(initial.muteMicWhileAiSpeaks) }
    var erpGlossary by remember { mutableStateOf(initial.businessErpGlossary) }

    // Auto-load Live models shortly after the user pastes or edits their API key.
    LaunchedEffect(apiKey) {
        val trimmed = apiKey.trim()
        if (trimmed.length >= 20) {
            delay(600)
            onLoadModels(trimmed)
        }
    }

    // If the currently saved model is not in the fetched list, auto-select the best Live model.
    LaunchedEffect(availableModels) {
        if (availableModels.isNotEmpty() && model.trim() !in availableModels) {
            model = availableModels.first()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Cài đặt Gemini Live", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            label = { Text("Khóa API Gemini (lưu mã hóa trên máy)") },
            singleLine = true,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }) {
                    Icon(
                        imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = "Hiện/ẩn khóa API",
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text("Model Gemini Live") },
            singleLine = true,
            trailingIcon = {
                if (isLoadingModels) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    IconButton(onClick = { onLoadModels(apiKey) }) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Tải danh sách model",
                        )
                    }
                }
            },
            supportingText = modelsStatus?.let { status ->
                { Text(status, style = MaterialTheme.typography.labelSmall) }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        if (availableModels.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                availableModels.take(6).forEach { candidate ->
                    FilterChip(
                        selected = model.trim() == candidate,
                        onClick = { model = candidate },
                        label = { Text(candidate, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
        }

        Text("Chiều phiên dịch", style = MaterialTheme.typography.labelLarge)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            InterpretationDirection.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { item ->
                        FilterChip(
                            selected = direction == item,
                            onClick = { direction = item },
                            label = { Text(item.shortLabel) },
                        )
                    }
                }
            }
        }

        Text("Chế độ micro", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CaptureMode.entries.forEach { item ->
                FilterChip(
                    selected = captureMode == item,
                    onClick = { captureMode = item },
                    label = { Text(item.label) },
                )
            }
        }

        Text("Giọng đọc AI", style = MaterialTheme.typography.labelLarge)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LiveVoice.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { item ->
                        FilterChip(
                            selected = voice == item,
                            onClick = { voice = item },
                            label = { Text(item.label) },
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Tạm tắt mic khi AI đang phát loa", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Tránh tiếng loa dội ngược vào micro",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = muteWhileAi, onCheckedChange = { muteWhileAi = it })
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Ưu tiên thuật ngữ văn phòng / ERP", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Giữ chuẩn PO, COA, Sample ID, TAT, UOM…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = erpGlossary, onCheckedChange = { erpGlossary = it })
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                Text("Hủy")
            }
            Button(
                onClick = {
                    onSave(
                        InterpreterSettings(
                            apiKey = apiKey.trim(),
                            model = model.trim().ifBlank { InterpreterSettings.DEFAULT_LIVE_MODEL },
                            voice = voice,
                            direction = direction,
                            captureMode = captureMode,
                            muteMicWhileAiSpeaks = muteWhileAi,
                            businessErpGlossary = erpGlossary,
                        ),
                    )
                },
                modifier = Modifier.weight(1f),
            ) {
                Text("Lưu cài đặt")
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
