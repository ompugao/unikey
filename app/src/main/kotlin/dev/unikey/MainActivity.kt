package dev.unikey

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import dev.unikey.data.DictionaryManager
import dev.unikey.data.ModelManager
import dev.unikey.data.SettingsRepository
import dev.unikey.ui.settings.SettingsScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val settingsRepository = SettingsRepository(applicationContext)
        val modelManager = ModelManager(applicationContext)
        val dictionaryManager = DictionaryManager(applicationContext)

        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colors) {
                SettingsScreen(
                    settingsRepository = settingsRepository,
                    modelManager = modelManager,
                    dictionaryManager = dictionaryManager,
                )
            }
        }
    }
}
