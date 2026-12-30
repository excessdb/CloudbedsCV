package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.example.data.model.AdminAutomationSettings
import com.example.data.model.ReservationStatus
import com.example.data.model.ReservationSummary
import com.example.data.model.RoomSubstitutionPolicy
import com.example.ui.components.AccessibleRadioGroup
import com.example.ui.components.AccessibleRadioRow
import com.example.ui.components.AccessibleToggleRow
import com.example.ui.components.AdminSettingsSheet
import com.example.ui.components.ProcessPaymentSheet
import com.example.ui.theme.BedDeskTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class AccessibleSelectionControlsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun hasRole(expected: Role): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.Role, expected)

    private fun hasSelectableGroup(): SemanticsMatcher =
        SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)

    private fun hasMergedText(expected: String): SemanticsMatcher =
        SemanticsMatcher("merged text contains '$expected'") { node ->
            node.config.getOrNull(SemanticsProperties.Text)
                ?.any { it.text == expected } == true
        }

    private fun assertNoNestedInteractiveControls(tag: String) {
        val node = composeTestRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
        val nestedInteractive = node.children.any { child ->
            child.config.contains(SemanticsProperties.ToggleableState) ||
                child.config.contains(SemanticsProperties.Selected) ||
                child.config.contains(SemanticsProperties.Role)
        }
        assertFalse(
            "Expected no nested interactive control semantics under '$tag' to avoid double TalkBack focus stops",
            nestedInteractive
        )
    }

    @Test
    fun `admin settings sheet exposes accessible merged switch semantics and toggles all 4 switches`() {
        var latestSettings = AdminAutomationSettings()

        composeTestRule.setContent {
            BedDeskTheme {
                var settings by remember { mutableStateOf(AdminAutomationSettings()) }
                AdminSettingsSheet(
                    settings = settings,
                    onDismiss = {},
                    onUpdateSettings = {
                        settings = it
                        latestSettings = it
                    },
                    onAddKeywordRule = { _, _ -> },
                    onRemoveKeywordRule = {},
                    onResetDefaults = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        data class SwitchSpec(
            val tag: String,
            val title: String,
            val subtitle: String,
            val initialOn: Boolean
        )

        val switches = listOf(
            SwitchSpec(
                tag = "admin_automations_toggle",
                title = "Enable AI Automations",
                subtitle = "Activate keyword commands, smart room quotes, translations & sentiment alerts",
                initialOn = true
            ),
            SwitchSpec(
                tag = "admin_auto_book_toggle",
                title = "Instant Booking for Exact Matches",
                subtitle = "Higher-priced room substitutions always ask confirmation first",
                initialOn = true
            ),
            SwitchSpec(
                tag = "admin_translate_toggle",
                title = "Automatic Translations (Inbound & Outbound)",
                subtitle = "Detect non-English prompts and respond in your preferred language",
                initialOn = false
            ),
            SwitchSpec(
                tag = "admin_sentiment_toggle",
                title = "Flag Negative or Urgent Sentiment",
                subtitle = "Highlight frustrated guest requests or complaints with a manager escalation alert",
                initialOn = true
            )
        )

        switches.forEach { spec ->
            val node = composeTestRule.onNodeWithTag(spec.tag).performScrollTo()
            node.assert(hasRole(Role.Switch))
            node.assert(hasMergedText(spec.title))
            node.assert(hasMergedText(spec.subtitle))
            if (spec.initialOn) {
                node.assertIsOn()
            } else {
                node.assertIsOff()
            }
            assertNoNestedInteractiveControls(spec.tag)

            // Clicking the merged row toggles ToggleableState
            node.performClick()
            composeTestRule.waitForIdle()
            if (spec.initialOn) {
                node.assertIsOff()
            } else {
                node.assertIsOn()
            }
        }

        assertFalse(latestSettings.automationsEnabled)
        assertFalse(latestSettings.autoBookExactMatches)
        assertTrue(latestSettings.autoTranslateEnabled)
        assertFalse(latestSettings.sentimentEscalationEnabled)
    }

    @Test
    fun `admin settings sheet exposes selectableGroup and mutually exclusive radio semantics`() {
        var latestSettings = AdminAutomationSettings()

        composeTestRule.setContent {
            BedDeskTheme {
                var settings by remember { mutableStateOf(AdminAutomationSettings()) }
                AdminSettingsSheet(
                    settings = settings,
                    onDismiss = {},
                    onUpdateSettings = {
                        settings = it
                        latestSettings = it
                    },
                    onAddKeywordRule = { _, _ -> },
                    onRemoveKeywordRule = {},
                    onResetDefaults = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Verify selectableGroup semantics on the radio group container
        composeTestRule.onNodeWithTag("admin_room_substitution_policy_group")
            .performScrollTo()
            .assert(hasSelectableGroup())

        // Verify all 3 radio options expose Role.RadioButton, label, description, and initial selection
        RoomSubstitutionPolicy.entries.forEach { policy ->
            val tag = "admin_policy_${policy.name}"
            val node = composeTestRule.onNodeWithTag(tag).performScrollTo()
            node.assert(hasRole(Role.RadioButton))
            node.assert(hasMergedText(policy.label))
            node.assert(hasMergedText(policy.description))
            assertNoNestedInteractiveControls(tag)
        }

        composeTestRule.onNodeWithTag("admin_policy_QUOTE_HIGHER_PRICED").assertIsSelected()
        composeTestRule.onNodeWithTag("admin_policy_QUOTE_LOWEST_AVAILABLE").assertIsNotSelected()
        composeTestRule.onNodeWithTag("admin_policy_NOTIFY_ONLY").assertIsNotSelected()

        // Select QUOTE_LOWEST_AVAILABLE and verify mutual exclusion
        composeTestRule.onNodeWithTag("admin_policy_QUOTE_LOWEST_AVAILABLE")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(RoomSubstitutionPolicy.QUOTE_LOWEST_AVAILABLE, latestSettings.roomSubstitutionPolicy)
        composeTestRule.onNodeWithTag("admin_policy_QUOTE_HIGHER_PRICED").assertIsNotSelected()
        composeTestRule.onNodeWithTag("admin_policy_QUOTE_LOWEST_AVAILABLE").assertIsSelected()
        composeTestRule.onNodeWithTag("admin_policy_NOTIFY_ONLY").assertIsNotSelected()

        // Select NOTIFY_ONLY by clicking its visible label text and verify mutual exclusion
        composeTestRule.onNodeWithText(RoomSubstitutionPolicy.NOTIFY_ONLY.label, substring = true)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(RoomSubstitutionPolicy.NOTIFY_ONLY, latestSettings.roomSubstitutionPolicy)
        composeTestRule.onNodeWithTag("admin_policy_QUOTE_HIGHER_PRICED").assertIsNotSelected()
        composeTestRule.onNodeWithTag("admin_policy_QUOTE_LOWEST_AVAILABLE").assertIsNotSelected()
        composeTestRule.onNodeWithTag("admin_policy_NOTIFY_ONLY").assertIsSelected()
    }

    @Test
    fun `process payment sheet exposes accessible merged deposit switch and submits deposit state`() {
        var submittedDeposit: Boolean? = null

        composeTestRule.setContent {
            BedDeskTheme {
                ProcessPaymentSheet(
                    reservation = ReservationSummary(
                        reservationId = "RES-101",
                        guestName = "Maria Lopez",
                        status = ReservationStatus.CONFIRMED,
                        checkInDate = "2026-11-16",
                        checkOutDate = "2026-11-19",
                        roomTypeName = "Deluxe King",
                        totalAmount = 540.0,
                        balanceDue = 140.0,
                        currency = "USD"
                    ),
                    onDismiss = {},
                    onSubmitPayment = { _, _, _, _, isDeposit ->
                        submittedDeposit = isDeposit
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        val depositNode = composeTestRule.onNodeWithTag("payment_booking_deposit_toggle")
            .performScrollTo()
        depositNode.assert(hasRole(Role.Switch))
        depositNode.assert(hasMergedText("Mark as Booking Deposit"))
        depositNode.assertIsOff()
        assertNoNestedInteractiveControls("payment_booking_deposit_toggle")

        // Tap by visible label text to verify label-in-name and full-row tap target
        composeTestRule.onNodeWithText("Mark as Booking Deposit")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        depositNode.assertIsOn()

        // Submit payment and verify isDeposit = true was passed through
        composeTestRule.onNodeWithTag("submit_payment_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(true, submittedDeposit)

        // Toggle back off
        depositNode.performClick()
        composeTestRule.waitForIdle()
        depositNode.assertIsOff()
    }

    @Test
    fun `accessible toggle and radio primitives enforce 48dp minimum height and disabled semantics`() {
        var toggleClicks = 0
        var radioClicks = 0

        composeTestRule.setContent {
            BedDeskTheme {
                Column {
                    AccessibleToggleRow(
                        title = "Single-line Toggle",
                        checked = false,
                        onCheckedChange = { toggleClicks++ },
                        enabled = false,
                        testTag = "disabled_toggle_row"
                    )
                    AccessibleRadioGroup(testTag = "primitive_radio_group") {
                        AccessibleRadioRow(
                            title = "Single-line Radio",
                            selected = false,
                            onClick = { radioClicks++ },
                            enabled = false,
                            testTag = "disabled_radio_row"
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val toggleNode = composeTestRule.onNodeWithTag("disabled_toggle_row")
        toggleNode.assertHeightIsAtLeast(48.dp)
        toggleNode.assert(hasRole(Role.Switch))
        toggleNode.assertIsNotEnabled()
        toggleNode.assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off)
        )
        toggleNode.performClick()

        val radioNode = composeTestRule.onNodeWithTag("disabled_radio_row")
        radioNode.assertHeightIsAtLeast(48.dp)
        radioNode.assert(hasRole(Role.RadioButton))
        radioNode.assertIsNotEnabled()
        radioNode.assertIsNotSelected()
        radioNode.performClick()

        composeTestRule.waitForIdle()
        assertEquals(0, toggleClicks)
        assertEquals(0, radioClicks)
    }
}
