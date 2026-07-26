/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.safety

import android.content.Context

data class ParentPolicy(
    val allowedPackages: Set<String>,
    val webSearchEnabled: Boolean,
    val textEntryEnabled: Boolean,
    val screenControlEnabled: Boolean,
)

class ParentPolicyStore(context: Context) {
    private val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    fun read(): ParentPolicy = ParentPolicy(
        allowedPackages = preferences.getStringSet(KEY_ALLOWED_PACKAGES, emptySet()).orEmpty(),
        webSearchEnabled = preferences.getBoolean(KEY_WEB_SEARCH, false),
        textEntryEnabled = preferences.getBoolean(KEY_TEXT_ENTRY, false),
        screenControlEnabled = preferences.getBoolean(KEY_SCREEN_CONTROL, false),
    )

    /**
     * Foundation setup control. It is deliberately explicit and defaults off.
     * The next parent layer will put this mutation behind the local parent PIN.
     */
    fun setTextEntryEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_TEXT_ENTRY, enabled).apply()
    }

    private companion object {
        const val FILE_NAME = "parent_policy"
        const val KEY_ALLOWED_PACKAGES = "allowed_packages"
        const val KEY_WEB_SEARCH = "web_search_enabled"
        const val KEY_TEXT_ENTRY = "text_entry_enabled"
        const val KEY_SCREEN_CONTROL = "screen_control_enabled"
    }
}
