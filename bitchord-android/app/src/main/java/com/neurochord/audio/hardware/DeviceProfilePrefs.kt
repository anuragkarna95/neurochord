package com.neurochord.audio.hardware

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.deviceProfileDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "neurochord_device_profiles",
)

data class SavedDeviceBinding(
    val iemModel: IemModel,
    val castorVariant: CastorVariant,
    val castorSwitch: CastorSwitchPosition,
    val bitPerfectDirect: Boolean,
    val preAmpHeadroomDb: Float,
)

/**
 * Per-device hardware profile store backed by Jetpack DataStore Preferences.
 * Keyed by `(outputType, usbVidPid or btMac)` so plugging in an Audiocular CX31993 DAC
 * automatically restores its bound KZ Castor Pro tuning and unplugging reverts cleanly.
 */
class DeviceProfilePrefs(private val context: Context) {

    private fun safeKey(deviceKey: String): String =
        deviceKey.replace(Regex("[^a-zA-Z0-9_]"), "_")

    suspend fun loadBinding(deviceKey: String): SavedDeviceBinding? {
        val k = safeKey(deviceKey)
        val prefs = context.applicationContext.deviceProfileDataStore.data.first()
        val iemName = prefs[stringPreferencesKey("${k}_iem")] ?: return null
        val iem = runCatching { IemModel.valueOf(iemName) }.getOrDefault(IemModel.NONE)
        val variant = prefs[stringPreferencesKey("${k}_variant")]?.let {
            runCatching { CastorVariant.valueOf(it) }.getOrNull()
        } ?: CastorVariant.IMPROVED_BASS_BLACK
        val sw = prefs[stringPreferencesKey("${k}_switch")]?.let {
            runCatching { CastorSwitchPosition.valueOf(it) }.getOrNull()
        } ?: CastorSwitchPosition.UUDD
        val bitPerfect = prefs[booleanPreferencesKey("${k}_bitperfect")] ?: false
        val headroom = prefs[floatPreferencesKey("${k}_headroom")] ?: iem.recommendedHeadroomDb
        return SavedDeviceBinding(
            iemModel = iem,
            castorVariant = variant,
            castorSwitch = sw,
            bitPerfectDirect = bitPerfect,
            preAmpHeadroomDb = headroom,
        )
    }

    suspend fun saveBinding(deviceKey: String, binding: SavedDeviceBinding) {
        val k = safeKey(deviceKey)
        context.applicationContext.deviceProfileDataStore.edit { prefs ->
            prefs[stringPreferencesKey("${k}_iem")] = binding.iemModel.name
            prefs[stringPreferencesKey("${k}_variant")] = binding.castorVariant.name
            prefs[stringPreferencesKey("${k}_switch")] = binding.castorSwitch.name
            prefs[booleanPreferencesKey("${k}_bitperfect")] = binding.bitPerfectDirect
            prefs[floatPreferencesKey("${k}_headroom")] = binding.preAmpHeadroomDb
        }
    }
}
