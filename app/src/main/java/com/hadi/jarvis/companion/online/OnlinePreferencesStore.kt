package com.hadi.jarvis.companion.online

import android.content.Context
import android.content.SharedPreferences
import com.hadi.jarvis.companion.core.OnlineProvider
import com.hadi.jarvis.companion.core.OnlineToolPolicy

class OnlinePreferencesStore(
    private val preferences: SharedPreferences,
) : OnlineToolPolicy {

    constructor(context: Context) :
        this(context.getSharedPreferences("jarvis_online_prefs", Context.MODE_PRIVATE))

    var masterEnabled: Boolean
        get() = preferences.getBoolean(KEY_MASTER_ENABLED, true)
        set(value) = preferences.edit().putBoolean(KEY_MASTER_ENABLED, value).apply()

    fun getSelectedModelId(provider: OnlineProvider): String {
        val prefKey = "model_${provider.name.lowercase()}"
        val saved = preferences.getString(prefKey, null)
        if (saved != null && OnlineModelAllowlist.isAllowed(saved) &&
            OnlineModelAllowlist.getModel(provider, saved) != null
        ) {
            return saved
        }
        return OnlineModelAllowlist.defaultModel(provider).id
    }

    fun setSelectedModelId(provider: OnlineProvider, modelId: String): Boolean {
        if (!OnlineModelAllowlist.isAllowed(modelId)) return false
        val model = OnlineModelAllowlist.getModel(provider, modelId) ?: return false
        preferences.edit().putString("model_${provider.name.lowercase()}", model.id).apply()
        return true
    }

    fun isToolSwitchEnabled(provider: OnlineProvider, toolName: String): Boolean {
        val prefKey = "tool_${provider.name.lowercase()}_$toolName"
        if (preferences.contains(prefKey)) {
            return preferences.getBoolean(prefKey, false)
        }
        // Defaults on first run: SAFE tools ON, CONFIRM tools OFF, RED tools OFF
        return isDefaultSafeTool(toolName)
    }

    fun setToolSwitchEnabled(provider: OnlineProvider, toolName: String, enabled: Boolean) {
        val prefKey = "tool_${provider.name.lowercase()}_$toolName"
        preferences.edit().putBoolean(prefKey, enabled).apply()
    }

    override fun isToolEnabled(provider: OnlineProvider, tool: String): Boolean {
        if (!masterEnabled) return false
        return isToolSwitchEnabled(provider, tool)
    }

    private fun isDefaultSafeTool(toolName: String): Boolean {
        return when (toolName) {
            "tell_time",
            "tell_date",
            "tell_battery",
            "torch_on",
            "torch_off",
            "volume_up",
            "volume_down",
            "volume_mute",
            -> true

            else -> false
        }
    }

    companion object {
        private const val KEY_MASTER_ENABLED = "master_online_enabled"
    }
}
