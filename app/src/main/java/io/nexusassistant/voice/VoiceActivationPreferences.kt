/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.voice

import android.content.Context

class VoiceActivationPreferences(context: Context) {
    private val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    var isEnabled: Boolean
        get() = preferences.getBoolean(KEY_ENABLED, false)
        set(value) {
            preferences.edit().putBoolean(KEY_ENABLED, value).apply()
        }

    var assistantName: String
        get() = preferences.getString(KEY_NAME, WakePhraseParser.DEFAULT_ASSISTANT_NAME)
            ?: WakePhraseParser.DEFAULT_ASSISTANT_NAME
        set(value) {
            val safeValue = value.trim().takeIf(String::isNotBlank)
                ?: WakePhraseParser.DEFAULT_ASSISTANT_NAME
            preferences.edit().putString(KEY_NAME, safeValue).apply()
        }

    private companion object {
        const val FILE_NAME = "voice_activation"
        const val KEY_ENABLED = "enabled"
        const val KEY_NAME = "assistant_name"
    }
}
