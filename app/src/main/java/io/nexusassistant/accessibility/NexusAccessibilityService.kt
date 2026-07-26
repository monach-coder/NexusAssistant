/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.lang.ref.WeakReference

class NexusAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        current = WeakReference(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        current.clear()
        super.onDestroy()
    }

    private fun typeIntoFocusedField(text: String): Boolean {
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return false
        if (!focused.isEditable || focused.isPassword) return false

        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
    }

    private fun clickVisibleLabel(label: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val candidates = root.findAccessibilityNodeInfosByText(label)
        val node = candidates.firstOrNull { it.isVisibleToUser && it.isClickable }
            ?: candidates.firstOrNull { it.isVisibleToUser }?.clickableParent()
            ?: return false
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun AccessibilityNodeInfo.clickableParent(): AccessibilityNodeInfo? {
        var node: AccessibilityNodeInfo? = this
        repeat(4) {
            if (node?.isClickable == true) return node
            node = node?.parent
        }
        return null
    }

    companion object {
        private var current = WeakReference<NexusAccessibilityService>(null)

        val isConnected: Boolean
            get() = current.get() != null

        fun typeText(text: String): Boolean =
            current.get()?.typeIntoFocusedField(text) == true

        fun clickText(label: String): Boolean =
            current.get()?.clickVisibleLabel(label) == true
    }
}
