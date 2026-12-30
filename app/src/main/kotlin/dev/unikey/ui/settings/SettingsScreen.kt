package dev.unikey.ui.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import dev.unikey.data.ModelInstallState
import dev.unikey.data.ModelManager
import dev.unikey.data.SettingsRepository
import dev.unikey.data.UnikeySettings
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settingsRepository: SettingsRepository,
    modelManager: ModelManager,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by settingsRepository.settingsFlow.collectAsState(initial = UnikeySettings())
    val modelState by modelManager.state.collectAsState()

    var sandboxText by remember { mutableStateOf("") }
    var profileDraft by remember(settings.userProfile) { mutableStateOf(settings.userProfile) }

    val ggufPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = modelManager.importLocalModel(uri)
                result.onSuccess { file ->
                    settingsRepository.setCustomModelPath(file.absolutePath)
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Unikey 設定", fontWeight = FontWeight.Bold) },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Setup & Enable Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("1. キーボードの有効化", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Android 設定で Unikey を有効にし、入力方法として選択してください。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("設定を開く")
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
                }
            }

            // 2. Interactive Try-Out Sandbox
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("2. 試し打ちエリア", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = sandboxText,
                        onValueChange = { sandboxText = it },
                        label = { Text("ここで Unikey の入力・切替を試せます") },
                        placeholder = { Text("例：きょうはいいてんきですね / 空白スワイプ / 「」ペア入力") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(136.dp),
                    )
                    if (sandboxText.isNotEmpty()) {
                        TextButton(
                            onClick = { sandboxText = "" },
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text("クリア")
                        }
                    }
                }
            }

            // 3. Zenzai Neural Model Management Card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "3. Zenzai ニューラルかな漢字変換モデル",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "azooKey/Zenzai のオンデバイス変換モデル（${ModelManager.DEFAULT_MODEL_NAME}）を導入すると、端末内完結・オフラインで高精度な文脈変換が使えます。",
                        style = MaterialTheme.typography.bodySmall,
                    )

                    when (val st = modelState) {
                        is ModelInstallState.NotInstalled -> {
                            Text("状態: 未インストール（現在は内蔵軽量辞書で動作）", style = MaterialTheme.typography.bodyMedium)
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
                                    Text("モデルを取得")
                                }
                                OutlinedButton(
                                    onClick = { ggufPicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(".gguf を選択")
                                }
                            }
                        }

                        is ModelInstallState.Downloading -> {
                            val mbRead = st.bytesRead / (1024f * 1024f)
                            val mbTotal = if (st.totalBytes > 0) st.totalBytes / (1024f * 1024f) else -1f
                            val label = if (mbTotal > 0f) {
                                String.format(Locale.US, "取得中: %.1f / %.1f MB (%.0f%%)", mbRead, mbTotal, st.progress * 100f)
                            } else {
                                String.format(Locale.US, "読み込み中: %.1f MB", mbRead)
                            }
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                            if (st.totalBytes > 0) {
                                LinearProgressIndicator(
                                    progress = { st.progress },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }

                        is ModelInstallState.Installed -> {
                            val sizeMb = st.sizeBytes / (1024f * 1024f)
                            Text(
                                String.format(Locale.US, "状態: インストール済み (%s / %.1f MB)", st.file.name, sizeMb),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { ggufPicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("別モデルへ変更")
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
                                    Text("モデルを削除")
                                }
                            }
                        }

                        is ModelInstallState.Error -> {
                            Text(
                                "エラー: ${st.message}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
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
                                    Text("再試行")
                                }
                                OutlinedButton(
                                    onClick = { ggufPicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(".gguf を選択")
                                }
                            }
                        }
                    }
                }
            }

            // 4. Input & UX Preferences Card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("4. 入力カスタマイズ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                    ToggleRow(
                        title = "英字モード時に 、。？！ を半角 , . ? ! へ自動切替",
                        subtitle = "上部クイック記号バーの座標は完全固定のまま、英字モード時のみ半角句読点になります。",
                        checked = settings.autoAsciiQuickPunctuation,
                        onCheckedChange = { scope.launch { settingsRepository.setAutoAsciiQuickPunctuation(it) } },
                    )

                    ToggleRow(
                        title = "ライブ変換（azooKey 風）",
                        subtitle = "ON にすると、入力中に自動で第1候補（Zenzai変換結果）を未確定文字列に反映します。",
                        checked = settings.liveConversionEnabled,
                        onCheckedChange = { scope.launch { settingsRepository.setLiveConversionEnabled(it) } },
                    )

                    val previewHaptics = dev.unikey.ui.keyboard.rememberKeyHaptics(
                        enabled = settings.hapticFeedbackEnabled,
                        useSystemHaptics = settings.useSystemHaptics,
                        durationMs = settings.hapticDurationMs,
                    )
                    val diagnostics = remember(context, settings.hapticFeedbackEnabled, settings.useSystemHaptics) {
                        dev.unikey.ui.keyboard.readHapticDiagnostics(context)
                    }

                    ToggleRow(
                        title = "打鍵バイブレーション",
                        subtitle = "キー押下・カーソル移動・スワイプ削除時の振動フィードバック",
                        checked = settings.hapticFeedbackEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch { settingsRepository.setHapticFeedbackEnabled(enabled) }
                            if (enabled) previewHaptics.testSystemKeyboardTap()
                        },
                    )

                    if (settings.hapticFeedbackEnabled) {
                        ToggleRow(
                            title = "システム標準のキーボード振動を使う（推奨）",
                            subtitle = "Gboard 等と同じ Android 標準の KEYBOARD_TAP 触覚を使います。OFF にするとミリ秒指定で直接振動させます。",
                            checked = settings.useSystemHaptics,
                            onCheckedChange = { useSys ->
                                scope.launch { settingsRepository.setUseSystemHaptics(useSys) }
                                if (useSys) previewHaptics.testSystemKeyboardTap()
                                else previewHaptics.testCustomPulse(settings.hapticDurationMs)
                            },
                        )

                        if (!settings.useSystemHaptics) {
                            Column {
                                Text(
                                    "カスタム振動時間（${settings.hapticDurationMs} ms）",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Slider(
                                    value = settings.hapticDurationMs.toFloat(),
                                    onValueChange = { ms ->
                                        scope.launch { settingsRepository.setHapticDurationMs(ms.toInt()) }
                                    },
                                    onValueChangeFinished = {
                                        previewHaptics.testCustomPulse(settings.hapticDurationMs)
                                    },
                                    valueRange = 6f..50f,
                                )
                            }
                        }

                        // Diagnostics & instant test buttons
                        val diagText = buildString {
                            append("端末診断: ")
                            append(if (diagnostics.isPowerSaveMode) "バッテリーセーバー ON（OSが振動制限中）" else "省電力 OFF")
                            append(" / システムタッチ振動 ")
                            append(if (diagnostics.systemTouchHapticsEnabled) "ON" else "OFF")
                        }
                        Text(
                            text = diagText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (diagnostics.isPowerSaveMode || !diagnostics.systemTouchHapticsEnabled) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { previewHaptics.testSystemKeyboardTap() },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("標準テスト")
                            }
                            OutlinedButton(
                                onClick = { previewHaptics.testCustomPulse(35) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("直接テスト")
                            }
                            OutlinedButton(
                                onClick = {
                                    context.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS))
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("端末設定")
                            }
                        }
                    }

                    Column {
                        Text(
                            "フリック感度（閾値: ${settings.flickThresholdDp.toInt()} dp）",
                            style = MaterialTheme.typography.bodyMedium,
                        )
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
                        label = { Text("Zenzai プロフィール（任意・最大40文字）") },
                        placeholder = { Text("例：ソフトウェアエンジニア / Android開発者") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
