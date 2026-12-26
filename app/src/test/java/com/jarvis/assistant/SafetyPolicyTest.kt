package com.jarvis.assistant

import com.jarvis.assistant.planner.SafetyPolicy
import com.jarvis.assistant.planner.ScreenElement
import com.jarvis.assistant.planner.ScreenSnapshot
import com.jarvis.assistant.planner.TaskPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyPolicyTest {

    @Test
    fun blocksFinancialAndPasswordAppsAndDetectsPermissionDialogs() {
        assertTrue(SafetyPolicy.isBlockedApp("com.google.android.apps.nbu.paisa.user", "GPay"))
        assertTrue(SafetyPolicy.isBlockedApp("com.phonepe.app", "PhonePe"))
        assertTrue(SafetyPolicy.isBlockedApp("com.bitwarden.mobile", "Bitwarden"))
        assertFalse(SafetyPolicy.isBlockedApp("com.jarvis.assistant", "Jarvis"))
        assertFalse(SafetyPolicy.isBlockedApp("com.google.android.youtube", "YouTube"))

        assertTrue(SafetyPolicy.isRuntimePermissionDialog("com.google.android.permissioncontroller"))
        assertFalse(SafetyPolicy.isRuntimePermissionDialog("com.android.settings"))
    }

    @Test
    fun blocksSensitiveInputsPermissionTapsAndConfirmationActions() {
        val otpField = ScreenElement(
            id = 1, label = "Enter OTP", role = "input", clickable = true, editable = true,
            checkable = false, checked = false, enabled = true, isPassword = false,
            viewId = "otp_input", boundsKey = "0,0,100,50"
        )
        assertTrue(SafetyPolicy.isSensitiveInput(otpField))

        val allowBtn = ScreenElement(
            id = 2, label = "While using the app", role = "button", clickable = true, editable = false,
            checkable = false, checked = false, enabled = true, isPassword = false,
            viewId = "permission_allow_foreground_only_button", boundsKey = "0,100,200,150"
        )
        val permSnap = ScreenSnapshot(1L, "com.google.android.permissioncontroller", listOf(allowBtn), false)
        assertTrue(SafetyPolicy.isRestrictedPermissionTap(permSnap, allowBtn))

        assertTrue(SafetyPolicy.requiresUserConfirmation("Send"))
        assertTrue(SafetyPolicy.requiresUserConfirmation("Delete note"))
        assertTrue(SafetyPolicy.requiresUserConfirmation("पाठवा"))
        assertFalse(SafetyPolicy.requiresUserConfirmation("Display"))
    }

    @Test
    fun taskPlannerFindsBestMatchingElementByText() {
        val planner = TaskPlanner()
        val snap = ScreenSnapshot(
            snapshotId = 1L,
            packageName = "com.android.settings",
            elements = listOf(
                ScreenElement(1, "Display settings", "text", true, false, false, false, true, false, "", "0,0,10,10"),
                ScreenElement(2, "Display", "button", true, false, false, false, true, false, "", "0,10,10,20")
            ),
            isLoading = false
        )
        planner.recordSnapshot(snap)
        val found = planner.findElementByText("display")
        assertNotNull(found)
        assertEquals(2, found?.id)
    }
}
