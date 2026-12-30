package com.lazyledger.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lazyledger.app.data.model.AiProvider
import com.lazyledger.app.data.model.CurrencyCode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "lazy_ledger_prefs")

data class UserPreferences(
    val displayCurrency: CurrencyCode = CurrencyCode.JPY,
    /** 1 JPY = jpyToCnyRate CNY (e.g. 0.04124 => 100 JPY = 4.12 CNY) */
    val jpyToCnyRate: Double = 0.04124,
    val rateUpdatedEpochMs: Long = 0L,
    val rateSource: String = "默认汇率",
    val suicaAutoChargeOnly: Boolean = true,
    val autoCaptureEnabled: Boolean = true,
    val autoDeduplicateWalletCard: Boolean = true,
    val accessibilityEnrichEnabled: Boolean = false,
    val accessibilityDiagnosticEnabled: Boolean = false,
    val genericKeywordFallbackEnabled: Boolean = true,
    val activeAiProvider: AiProvider = AiProvider.DEEPSEEK,
    val cloudBridgeUrl: String = DEFAULT_CLOUD_BRIDGE_URL
) {
    companion object {
        const val DEFAULT_CLOUD_BRIDGE_URL = ""
    }
}

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val DISPLAY_CURRENCY = stringPreferencesKey("display_currency")
        val JPY_TO_CNY_RATE = doublePreferencesKey("jpy_to_cny_rate")
        val RATE_UPDATED_EPOCH_MS = longPreferencesKey("rate_updated_epoch_ms")
        val RATE_SOURCE = stringPreferencesKey("rate_source")
        val SUICA_AUTO_CHARGE_ONLY = booleanPreferencesKey("suica_auto_charge_only")
        val AUTO_CAPTURE_ENABLED = booleanPreferencesKey("auto_capture_enabled")
        val AUTO_DEDUPLICATE_WALLET_CARD = booleanPreferencesKey("auto_deduplicate_wallet_card")
        val ACCESSIBILITY_ENRICH_ENABLED = booleanPreferencesKey("accessibility_enrich_enabled")
        val ACCESSIBILITY_DIAGNOSTIC_ENABLED = booleanPreferencesKey("accessibility_diagnostic_enabled")
        val GENERIC_KEYWORD_FALLBACK = booleanPreferencesKey("generic_keyword_fallback")
        val ACTIVE_AI_PROVIDER = stringPreferencesKey("active_ai_provider")
        val CLOUD_BRIDGE_URL = stringPreferencesKey("cloud_bridge_url")
        val SEED_INITIALIZED = booleanPreferencesKey("seed_initialized")
        val DEMO_DATA_CLEANED_V101 = booleanPreferencesKey("demo_data_cleaned_v101")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            displayCurrency = prefs[Keys.DISPLAY_CURRENCY]?.let {
                runCatching { CurrencyCode.valueOf(it) }.getOrNull()
            } ?: CurrencyCode.JPY,
            jpyToCnyRate = prefs[Keys.JPY_TO_CNY_RATE] ?: 0.04124,
            rateUpdatedEpochMs = prefs[Keys.RATE_UPDATED_EPOCH_MS] ?: 0L,
            rateSource = prefs[Keys.RATE_SOURCE] ?: "默认汇率",
            suicaAutoChargeOnly = prefs[Keys.SUICA_AUTO_CHARGE_ONLY] ?: true,
            autoCaptureEnabled = prefs[Keys.AUTO_CAPTURE_ENABLED] ?: true,
            autoDeduplicateWalletCard = prefs[Keys.AUTO_DEDUPLICATE_WALLET_CARD] ?: true,
            accessibilityEnrichEnabled = prefs[Keys.ACCESSIBILITY_ENRICH_ENABLED] ?: false,
            accessibilityDiagnosticEnabled = prefs[Keys.ACCESSIBILITY_DIAGNOSTIC_ENABLED] ?: false,
            genericKeywordFallbackEnabled = prefs[Keys.GENERIC_KEYWORD_FALLBACK] ?: true,
            activeAiProvider = prefs[Keys.ACTIVE_AI_PROVIDER]?.let {
                runCatching { AiProvider.valueOf(it) }.getOrNull()
            } ?: AiProvider.DEEPSEEK,
            cloudBridgeUrl = prefs[Keys.CLOUD_BRIDGE_URL]?.trim().orEmpty()
        )
    }

    val isSeedInitialized: Flow<Boolean> = context.dataStore.data.map { it[Keys.SEED_INITIALIZED] ?: false }

    val isDemoDataCleanedV101: Flow<Boolean> = context.dataStore.data.map { it[Keys.DEMO_DATA_CLEANED_V101] ?: false }

    suspend fun setDisplayCurrency(currency: CurrencyCode) {
        context.dataStore.edit { it[Keys.DISPLAY_CURRENCY] = currency.name }
    }

    suspend fun setJpyToCnyRate(
        rate: Double,
        source: String = "手动设置",
        updatedAtMs: Long = System.currentTimeMillis()
    ) {
        val clamped = rate.coerceIn(0.01, 0.25)
        context.dataStore.edit {
            it[Keys.JPY_TO_CNY_RATE] = clamped
            it[Keys.RATE_SOURCE] = source
            it[Keys.RATE_UPDATED_EPOCH_MS] = updatedAtMs
        }
    }

    suspend fun setSuicaAutoChargeOnly(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SUICA_AUTO_CHARGE_ONLY] = enabled }
    }

    suspend fun setAutoCaptureEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_CAPTURE_ENABLED] = enabled }
    }

    suspend fun setAutoDeduplicateWalletCard(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_DEDUPLICATE_WALLET_CARD] = enabled }
    }

    suspend fun setAccessibilityEnrichEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ACCESSIBILITY_ENRICH_ENABLED] = enabled }
    }

    suspend fun setAccessibilityDiagnosticEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ACCESSIBILITY_DIAGNOSTIC_ENABLED] = enabled }
    }

    suspend fun setGenericKeywordFallbackEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.GENERIC_KEYWORD_FALLBACK] = enabled }
    }

    suspend fun setActiveAiProvider(provider: AiProvider) {
        context.dataStore.edit { it[Keys.ACTIVE_AI_PROVIDER] = provider.name }
    }

    suspend fun setCloudBridgeUrl(url: String) {
        val normalized = url.trim().trimEnd('/')
        context.dataStore.edit {
            it[Keys.CLOUD_BRIDGE_URL] = normalized
        }
    }

    suspend fun markSeedInitialized() {
        context.dataStore.edit { it[Keys.SEED_INITIALIZED] = true }
    }

    suspend fun markDemoDataCleanedV101() {
        context.dataStore.edit { it[Keys.DEMO_DATA_CLEANED_V101] = true }
    }
}
