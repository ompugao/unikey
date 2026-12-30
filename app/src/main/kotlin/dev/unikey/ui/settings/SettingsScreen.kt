package dev.unikey.ui.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.unikey.converter.dict.LearnedEntry
import dev.unikey.data.DictionaryManager
import dev.unikey.data.HapticLevel
import dev.unikey.data.ModelInstallState
import dev.unikey.data.ModelManager
import dev.unikey.data.SettingsRepository
import dev.unikey.data.UnikeySettings
import dev.unikey.ui.keyboard.rememberKeyHaptics
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settingsRepository: SettingsRepository,
    modelManager: ModelManager,
    dictionaryManager: DictionaryManager,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by settingsRepository.settingsFlow.collectAsState(initial = UnikeySettings())
    val modelState by modelManager.state.collectAsState()
    val previewHaptics = rememberKeyHaptics(level = settings.hapticLevel)

    var sandboxText by remember { mutableStateOf("") }
    var profileDraft by remember(settings.userProfile) { mutableStateOf(settings.userProfile) }
    var dictReadingDraft by remember { mutableStateOf("") }
    var dictSurfaceDraft by remember { mutableStateOf("") }

    // Learned suggestions state (collapsible for a clean settings screen)
    var learnedEntries by remember { mutableStateOf<List<LearnedEntry>>(emptyList()) }
    var showLearnedSection by remember { mutableStateOf(false) }
    var learnedQuery by remember { mutableStateOf("") }
    var editingEntry by remember { mutableStateOf<LearnedEntry?>(null) }
    var editReadingDraft by remember { mutableStateOf("") }
    var editSurfaceDraft by remember { mutableStateOf("") }
    var showResetConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(settings.learningRevision, showLearnedSection) {
        learnedEntries = dictionaryManager.loadLearnedEntries()
    }

    val ggufPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                modelManager.importLocalModel(uri).onSuccess { file ->
                    settingsRepository.setCustomModelPath(file.absolutePath)
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(androidx.compose.ui.res.stringResource(dev.unikey.R.string.app_name), fontWeight = FontWeight.Bold) },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Setup buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("IME を有効化")
                }
                OutlinedButton(
                    onClick = {
                        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                        imm.showInputMethodPicker()
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("IME を切替")
                }
            }

            // Try-out input field
            OutlinedTextField(
                value = sandboxText,
                onValueChange = { sandboxText = it },
                placeholder = { Text("試し打ちエリア") },
                trailingIcon = if (sandboxText.isNotEmpty()) {
                    {
                        TextButton(onClick = { sandboxText = "" }) {
                            Text("消去")
                        }
                    }
                } else {
                    null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp),
            )

            // Zenzai Model card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Zenzai 変換モデル", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                    when (val st = modelState) {
                        is ModelInstallState.NotInstalled -> {
                            Text("未導入（辞書モード）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            modelManager.downloadDefaultModel().onSuccess { file ->
                                                settingsRepository.setCustomModelPath(file.absolutePath)
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("取得 (58MB)")
                                }
                                OutlinedButton(
                                    onClick = { ggufPicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("ファイル選択")
                                }
                            }
                        }

                        is ModelInstallState.Downloading -> {
                            val mbRead = st.bytesRead / (1024f * 1024f)
                            val label = if (st.totalBytes > 0) {
                                String.format(Locale.US, "取得中 %.1f MB (%.0f%%)", mbRead, st.progress * 100f)
                            } else {
                                String.format(Locale.US, "読み込み中 %.1f MB", mbRead)
                            }
                            Text(label, style = MaterialTheme.typography.bodySmall)
                            if (st.totalBytes > 0) {
                                LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth())
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }

                        is ModelInstallState.Installed -> {
                            val sizeMb = st.sizeBytes / (1024f * 1024f)
                            Text(
                                String.format(Locale.US, "導入済み (%.0f MB)", sizeMb),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { ggufPicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("変更")
                                }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            modelManager.deleteAllModels()
                                            settingsRepository.setCustomModelPath("")
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("削除")
                                }
                            }
                        }

                        is ModelInstallState.Error -> {
                            Text(st.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            Button(
                                onClick = {
                                    scope.launch {
                                        modelManager.downloadDefaultModel().onSuccess { file ->
                                            settingsRepository.setCustomModelPath(file.absolutePath)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("再試行")
                            }
                        }
                    }
                }
            }

            // Input Preferences card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("入力設定", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                    // 4-level Haptic selector (Off / Light / Medium / Strong) with instant preview
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("バイブレーション", style = MaterialTheme.typography.bodyMedium)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            HapticLevel.entries.forEach { level ->
                                FilterChip(
                                    selected = settings.hapticLevel == level,
                                    onClick = {
                                        scope.launch { settingsRepository.setHapticLevel(level) }
                                        previewHaptics.preview(level)
                                    },
                                    label = {
                                        Text(
                                            text = level.label,
                                            modifier = Modifier.padding(horizontal = 2.dp),
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    SimpleToggleRow(
                        title = "次単語予測",
                        checked = settings.nextWordPredictionEnabled,
                        onCheckedChange = { scope.launch { settingsRepository.setNextWordPredictionEnabled(it) } },
                    )

                    SimpleToggleRow(
                        title = "英字モードで句読点を半角化",
                        checked = settings.autoAsciiQuickPunctuation,
                        onCheckedChange = { scope.launch { settingsRepository.setAutoAsciiQuickPunctuation(it) } },
                    )

                    SimpleToggleRow(
                        title = "ライブ変換",
                        checked = settings.liveConversionEnabled,
                        onCheckedChange = { scope.launch { settingsRepository.setLiveConversionEnabled(it) } },
                    )

                    HorizontalDivider()

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("フリック感度", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${settings.flickThresholdDp.toInt()} dp",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Slider(
                            value = settings.flickThresholdDp,
                            onValueChange = { dp -> scope.launch { settingsRepository.setFlickThresholdDp(dp) } },
                            valueRange = 16f..38f,
                        )
                    }

                    OutlinedTextField(
                        value = profileDraft,
                        onValueChange = {
                            profileDraft = it.take(40)
                            scope.launch { settingsRepository.setUserProfile(profileDraft) }
                        },
                        placeholder = { Text("Zenzai プロフィール（任意）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Learned Suggestions editor card (collapsible)
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showLearnedSection = !showLearnedSection },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "学習サジェスト (${learnedEntries.size}件)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = if (showLearnedSection) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            contentDescription = if (showLearnedSection) "閉じる" else "開く",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (showLearnedSection) {
                        if (learnedEntries.isEmpty()) {
                            Text(
                                text = "学習データはまだありません",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            OutlinedTextField(
                                value = learnedQuery,
                                onValueChange = { learnedQuery = it.take(24) },
                                placeholder = { Text("絞り込み（よみ・単語）") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            val q = learnedQuery.trim().lowercase()
                            val visible = if (q.isEmpty()) {
                                learnedEntries.take(60)
                            } else {
                                learnedEntries.filter {
                                    it.reading.lowercase().contains(q) || it.surface.lowercase().contains(q)
                                }.take(60)
                            }

                            HorizontalDivider()

                            visible.forEach { entry ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${entry.reading} → ${entry.surface}",
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        Text(
                                            text = "${entry.count}回",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            editingEntry = entry
                                            editReadingDraft = entry.reading
                                            editSurfaceDraft = entry.surface
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Edit,
                                            contentDescription = "編集",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                learnedEntries = dictionaryManager.deleteLearnedEntry(entry.reading, entry.surface)
                                                settingsRepository.bumpLearningRevision()
                                            }
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = "削除",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }

                            HorizontalDivider()

                            TextButton(
                                onClick = { showResetConfirm = true },
                                modifier = Modifier.align(Alignment.End),
                            ) {
                                Text("学習履歴をリセット", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            // User Dictionary card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("ユーザー辞書", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = dictReadingDraft,
                            onValueChange = { dictReadingDraft = it.take(64) },
                            placeholder = { Text("よみ (例: mail)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = dictSurfaceDraft,
                            onValueChange = { dictSurfaceDraft = it.take(64) },
                            placeholder = { Text("単語 / 定型文") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                val r = dictReadingDraft.trim()
                                val s = dictSurfaceDraft.trim()
                                if (r.isNotEmpty() && s.isNotEmpty()) {
                                    scope.launch {
                                        settingsRepository.addUserDictEntry(r, s)
                                    }
                                    dictReadingDraft = ""
                                    dictSurfaceDraft = ""
                                }
                            },
                            enabled = dictReadingDraft.isNotBlank() && dictSurfaceDraft.isNotBlank(),
                        ) {
                            Text("追加")
                        }
                    }

                    if (settings.userDictionary.isNotEmpty()) {
                        HorizontalDivider()
                        settings.userDictionary.forEach { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${entry.reading} → ${entry.surface}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = {
                                        scope.launch { settingsRepository.removeUserDictEntry(entry) }
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = "削除",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    editingEntry?.let { target ->
        AlertDialog(
            onDismissRequest = { editingEntry = null },
            title = { Text("サジェストを編集") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editReadingDraft,
                        onValueChange = { editReadingDraft = it.take(64) },
                        label = { Text("よみ") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = editSurfaceDraft,
                        onValueChange = { editSurfaceDraft = it.take(64) },
                        label = { Text("単語") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val nr = editReadingDraft.trim()
                        val ns = editSurfaceDraft.trim()
                        if (nr.isNotEmpty() && ns.isNotEmpty()) {
                            scope.launch {
                                learnedEntries = dictionaryManager.updateLearnedEntry(
                                    oldReading = target.reading,
                                    oldSurface = target.surface,
                                    newReading = nr,
                                    newSurface = ns,
                                )
                                settingsRepository.bumpLearningRevision()
                            }
                        }
                        editingEntry = null
                    },
                    enabled = editReadingDraft.isNotBlank() && editSurfaceDraft.isNotBlank(),
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingEntry = null }) {
                    Text("キャンセル")
                }
            },
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("学習履歴をリセット") },
            text = { Text("自動学習されたサジェストと次単語予測をすべて消去しますか？（ユーザー辞書は残ります）") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            dictionaryManager.clearAllLearning()
                            learnedEntries = emptyList()
                            settingsRepository.bumpLearningRevision()
                        }
                        showResetConfirm = false
                    },
                ) {
                    Text("リセット", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("キャンセル")
                }
            },
        )
    }
}

@Composable
private fun SimpleToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
