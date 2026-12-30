package dev.unikey.service

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import androidx.annotation.RequiresApi
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.lifecycleScope
import dev.unikey.MainActivity
import dev.unikey.converter.HybridConversionPipeline
import dev.unikey.converter.dict.FastDictionaryConverter
import dev.unikey.converter.dict.LearningStore
import dev.unikey.data.DictionaryManager
import dev.unikey.data.ModelManager
import dev.unikey.data.SettingsRepository
import dev.unikey.ime.AndroidEditorBridge
import dev.unikey.ime.InlineAutofillManager
import dev.unikey.ime.InputController
import dev.unikey.ui.keyboard.UnikeyKeyboardRoot
import dev.unikey.zenz.ZenzEngine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Unikey Android InputMethodService hosting the Jetpack Compose Invariant Shell keyboard,
 * bundled Mozc UKD1 dictionary + Frecency/Bigram learning + user dictionary,
 * on-device Zenzai neural kana-kanji converter, and Android 11+ Inline Autofill (Bitwarden).
 */
class UnikeyImeService : LifecycleInputMethodService() {

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var modelManager: ModelManager
    private lateinit var dictionaryManager: DictionaryManager
    private lateinit var dictionaryConverter: FastDictionaryConverter
    private lateinit var zenzEngine: ZenzEngine
    private lateinit var controller: InputController
    private val inlineAutofillManager = InlineAutofillManager()
    private var lastAppliedLearningRevision: Long = -1L

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(applicationContext)
        modelManager = ModelManager(applicationContext)
        dictionaryManager = DictionaryManager(applicationContext)
        zenzEngine = ZenzEngine()

        val learningStore = LearningStore(
            onSelectionsChanged = { entries ->
                lifecycleScope.launch {
                    dictionaryManager.saveLearnedEntries(entries)
                }
            },
            onBigramsChanged = { bigrams ->
                lifecycleScope.launch {
                    dictionaryManager.saveBigrams(bigrams)
                }
            },
        )
        dictionaryConverter = FastDictionaryConverter(learningStore = learningStore)

        val pipeline = HybridConversionPipeline(
            dictionary = dictionaryConverter,
            neuralBackend = zenzEngine,
            debounceMs = 25L,
            lookupDispatcher = kotlinx.coroutines.Dispatchers.Default,
        )
        val editorBridge = AndroidEditorBridge { currentInputConnection }
        controller = InputController(
            scope = lifecycleScope,
            pipeline = pipeline,
            editor = editorBridge,
            onRecentEmojisChanged = { recents ->
                lifecycleScope.launch {
                    settingsRepository.saveRecentEmojis(recents)
                }
            },
        )

        // Load persistent Frecency/Bigram history and memory-mapped Mozc UKD1 dictionary off the main thread
        lifecycleScope.launch {
            reloadLearningFromDisk()
            val systemDict = dictionaryManager.loadOrExtractSystemDictionary()
            if (systemDict != null) {
                dictionaryConverter.attachBinaryDictionary(systemDict)
            }
        }

        lifecycleScope.launch {
            settingsRepository.settingsFlow.collectLatest { settings ->
                controller.updateSettings(settings)
                dictionaryConverter.setUserDictionary(settings.userDictionary)
                if (lastAppliedLearningRevision >= 0L && settings.learningRevision != lastAppliedLearningRevision) {
                    reloadLearningFromDisk()
                }
                lastAppliedLearningRevision = settings.learningRevision
                ensureZenzaiModelLoaded(settings.customModelPath)
            }
        }
    }

    private suspend fun reloadLearningFromDisk() {
        val entries = dictionaryManager.loadLearnedEntries()
        val bigrams = dictionaryManager.loadBigrams()
        dictionaryConverter.loadLearnedEntries(entries)
        dictionaryConverter.loadBigrams(bigrams)
    }

    override fun onCreateInputView(): View {
        val composeView = ComposeView(this).apply {
            isHapticFeedbackEnabled = true
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                UnikeyKeyboardRoot(
                    controller = controller,
                    inlineAutofillStateFlow = inlineAutofillManager.state,
                    onOpenSettings = {
                        val intent = Intent(this@UnikeyImeService, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(intent)
                    },
                    onPaste = {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val clip = cm?.primaryClip
                        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this@UnikeyImeService)?.toString()
                        if (!text.isNullOrEmpty()) {
                            controller.onDirectTextCommit(text)
                        }
                    },
                )
            }
        }
        attachComposeTreeOwners(composeView)
        return composeView
    }

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return inlineAutofillManager.createRequest(this)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return inlineAutofillManager.handleResponse(this, response)
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        inlineAutofillManager.onStartInput(restarting)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        controller.onStartInput(info)
        lifecycleScope.launch {
            ensureZenzaiModelLoaded(controller.uiState.value.settings.customModelPath)
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        inlineAutofillManager.clear()
        controller.onFinishInput()
    }

    override fun onDestroy() {
        inlineAutofillManager.clear()
        dictionaryManager.close()
        lifecycleScope.launch {
            zenzEngine.release()
        }
        super.onDestroy()
    }

    private suspend fun ensureZenzaiModelLoaded(customModelPath: String) {
        val modelFile = modelManager.resolveActiveModelFile(customModelPath)
        if (modelFile == null) {
            if (zenzEngine.isLoaded) {
                zenzEngine.release()
            }
            controller.updateZenzaiLoaded(false)
            return
        }
        if (zenzEngine.isLoaded && zenzEngine.activeModelPath == modelFile.absolutePath) {
            controller.updateZenzaiLoaded(true)
            return
        }
        val loaded = zenzEngine.loadModel(modelFile)
        controller.updateZenzaiLoaded(loaded)
    }
}
