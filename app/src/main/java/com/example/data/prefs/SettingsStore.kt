package com.example.data.prefs

import android.content.Context
import androidx.core.content.edit
import com.example.domain.model.McpServerConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/**
 * Persisted settings store exposing read-only StateFlows and explicit setters so callers
 * can never forget to persist (fixes PDF note #2 & SettingsScreen mcpServers recomposition bug).
 * API keys are encrypted locally using Android Keystore AES/GCM.
 */
class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("aria", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _baseUrl = MutableStateFlow(prefs.getString(KEY_BASE_URL, DEFAULT_BASE_URL) ?: DEFAULT_BASE_URL)
    val baseUrl: StateFlow<String> = _baseUrl.asStateFlow()

    private val _apiKey = MutableStateFlow(loadApiKey())
    val apiKey: StateFlow<String> = _apiKey.asStateFlow()

    private val _model = MutableStateFlow(prefs.getString(KEY_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL)
    val model: StateFlow<String> = _model.asStateFlow()

    private val _maxIterations = MutableStateFlow(prefs.getInt(KEY_MAX_ITER, 12).coerceIn(1, 30))
    val maxIterations: StateFlow<Int> = _maxIterations.asStateFlow()

    private val _autoApproveReadOnly = MutableStateFlow(prefs.getBoolean(KEY_AUTO_READ, true))
    val autoApproveReadOnly: StateFlow<Boolean> = _autoApproveReadOnly.asStateFlow()

    private val _autoApproveUi = MutableStateFlow(prefs.getBoolean(KEY_AUTO_UI, true))
    val autoApproveUi: StateFlow<Boolean> = _autoApproveUi.asStateFlow()

    private val _mcpEnabled = MutableStateFlow(prefs.getBoolean(KEY_MCP_ENABLED, false))
    val mcpEnabled: StateFlow<Boolean> = _mcpEnabled.asStateFlow()

    private val _mcpServers = MutableStateFlow(loadServers())
    val mcpServers: StateFlow<List<McpServerConfig>> = _mcpServers.asStateFlow()

    fun setBaseUrl(value: String) {
        _baseUrl.value = value
        prefs.edit { putString(KEY_BASE_URL, value) }
    }

    fun setApiKey(value: String) {
        _apiKey.value = value
        val encrypted = KeyStoreCipher.encrypt(value)
        prefs.edit {
            putString(KEY_API_KEY_ENC, encrypted)
            remove(KEY_API_KEY_LEGACY)
        }
    }

    fun setModel(value: String) {
        _model.value = value
        prefs.edit { putString(KEY_MODEL, value) }
    }

    fun setMaxIterations(value: Int) {
        val clamped = value.coerceIn(1, 30)
        _maxIterations.value = clamped
        prefs.edit { putInt(KEY_MAX_ITER, clamped) }
    }

    fun setAutoApproveReadOnly(value: Boolean) {
        _autoApproveReadOnly.value = value
        prefs.edit { putBoolean(KEY_AUTO_READ, value) }
    }

    fun setAutoApproveUi(value: Boolean) {
        _autoApproveUi.value = value
        prefs.edit { putBoolean(KEY_AUTO_UI, value) }
    }

    fun setMcpEnabled(value: Boolean) {
        _mcpEnabled.value = value
        prefs.edit { putBoolean(KEY_MCP_ENABLED, value) }
    }

    fun saveServers(servers: List<McpServerConfig>) {
        _mcpServers.value = servers
        prefs.edit { putString(KEY_MCP_SERVERS, json.encodeToString(servers)) }
    }

    private fun loadApiKey(): String {
        val enc = prefs.getString(KEY_API_KEY_ENC, null)
        if (!enc.isNullOrEmpty()) return KeyStoreCipher.decrypt(enc)
        val legacy = prefs.getString(KEY_API_KEY_LEGACY, null)
        if (!legacy.isNullOrEmpty()) {
            val migrated = KeyStoreCipher.encrypt(legacy)
            prefs.edit {
                putString(KEY_API_KEY_ENC, migrated)
                remove(KEY_API_KEY_LEGACY)
            }
            return legacy
        }
        return ""
    }

    private fun loadServers(): List<McpServerConfig> = runCatching {
        prefs.getString(KEY_MCP_SERVERS, null)
            ?.let { json.decodeFromString<List<McpServerConfig>>(it) }
    }.getOrNull().orEmpty()

    private companion object {
        const val DEFAULT_BASE_URL = "https://api.openai.com/v1"
        const val DEFAULT_MODEL = "gpt-4o-mini"

        const val KEY_BASE_URL = "base_url"
        const val KEY_API_KEY_ENC = "api_key_enc"
        const val KEY_API_KEY_LEGACY = "api_key"
        const val KEY_MODEL = "model"
        const val KEY_MAX_ITER = "max_iterations"
        const val KEY_AUTO_READ = "auto_readonly"
        const val KEY_AUTO_UI = "auto_ui"
        const val KEY_MCP_ENABLED = "mcp_enabled"
        const val KEY_MCP_SERVERS = "mcp_servers"
    }
}
