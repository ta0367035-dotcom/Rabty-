package com.example

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import com.example.firebase.FirestoreChatRepository
import com.example.localization.AppLanguage
import com.example.ui.MainTab
import com.example.ui.RabtaViewModel
import com.example.ui.Screen
import com.example.ui.components.UnifiedSimCallSmsBottomSheet
import com.example.ui.screens.AppLockOverlay
import com.example.ui.screens.ChatDetailScreen
import com.example.ui.screens.LanguagePickerScreen
import com.example.ui.screens.MainScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.OtpVerificationScreen
import com.example.ui.screens.PhoneRegistrationScreen
import com.example.ui.screens.StarredMessagesScreen
import com.example.ui.screens.TermsAndPrivacyScreen
import com.example.ui.theme.RabtaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class RabtaComposeUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `onboarding_and_phone_registration_country_switch_and_no_double_digits`() {
        val vm = RabtaViewModel(composeRule.activity.application)
        vm.navigateTo(Screen.ONBOARDING)

        composeRule.setContent {
            RabtaTheme {
                val screen by vm.currentScreen.collectAsState()
                when (screen) {
                    Screen.ONBOARDING -> OnboardingScreen(vm, AppLanguage.ENGLISH)
                    Screen.PHONE_REGISTRATION -> PhoneRegistrationScreen(vm, AppLanguage.ENGLISH)
                    else -> Unit
                }
            }
        }
        composeRule.waitForIdle()

        // Navigate from Onboarding -> Phone Registration
        composeRule.onNodeWithTag("btn_agree_continue")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(Screen.PHONE_REGISTRATION, vm.currentScreen.value)

        // Localized label "Phone number" must render (never literal "phone_number" key)
        assertEquals(0, composeRule.onAllNodesWithText("phone_number").fetchSemanticsNodes().size)
        assertTrue(composeRule.onAllNodesWithText("Phone number").fetchSemanticsNodes().isNotEmpty())

        // Open country picker and switch to Saudi Arabia (+966)
        composeRule.onNodeWithTag("country_selector_btn")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Saudi Arabia").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("country_dial_code_box").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("+966").fetchSemanticsNodes().size >= 2)

        // Type digits without IME doubling and verify inline validation error on too-short number
        composeRule.onNodeWithTag("phone_input").performScrollTo().performTextInput("50")
        composeRule.waitForIdle()
        assertEquals(1, composeRule.onAllNodesWithText("50").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("btn_next_otp").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("phone_auth_error_card").performScrollTo().assertIsDisplayed()
        assertEquals(Screen.PHONE_REGISTRATION, vm.currentScreen.value)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `phone_input_writes_one_digit_per_press_and_deletes_one_digit_per_backspace`() {
        val vm = RabtaViewModel(composeRule.activity.application)
        composeRule.setContent {
            RabtaTheme {
                PhoneRegistrationScreen(vm, AppLanguage.ENGLISH)
            }
        }
        composeRule.waitForIdle()

        val phoneNode = composeRule.onNodeWithTag("phone_input").performScrollTo()
        phoneNode.performTextInput("3")
        phoneNode.performTextInput("0")
        phoneNode.performTextInput("0")
        phoneNode.performTextInput("a") // non-digit rejected cleanly by InputTransformation
        phoneNode.performTextInput("1")
        composeRule.waitForIdle()
        assertEquals(1, composeRule.onAllNodesWithText("3001").fetchSemanticsNodes().size)

        // Single backspace deletes exactly 1 digit ("3001" -> "300")
        phoneNode.performKeyInput { pressKey(Key.Backspace) }
        composeRule.waitForIdle()
        assertEquals(1, composeRule.onAllNodesWithText("300").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("30").fetchSemanticsNodes().size)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `otp_verification_screen_renders_six_cells_and_enforces_single_digit_input_and_backspace`() {
        val vm = RabtaViewModel(composeRule.activity.application)
        composeRule.setContent {
            RabtaTheme {
                OtpVerificationScreen(vm, AppLanguage.ENGLISH)
            }
        }
        composeRule.waitForIdle()

        val otpNode = composeRule.onNodeWithTag("otp_input").performScrollTo().assertIsDisplayed()
        otpNode.performTextInput("1")
        otpNode.performTextInput("2")
        otpNode.performTextInput("x") // filtered out
        otpNode.performTextInput("3")
        composeRule.waitForIdle()
        assertEquals(1, composeRule.onAllNodesWithText("123").fetchSemanticsNodes().size)

        otpNode.performKeyInput { pressKey(Key.Backspace) }
        composeRule.waitForIdle()
        assertEquals(1, composeRule.onAllNodesWithText("12").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("btn_verify_otp").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_change_number").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(Screen.PHONE_REGISTRATION, vm.currentScreen.value)
    }

    @Test
    fun `deterministic_direct_chat_id_is_order_independent_for_both_participants`() {
        val idAB = FirestoreChatRepository.deterministicDirectChatId("uid_alice_1", "uid_bob_2")
        val idBA = FirestoreChatRepository.deterministicDirectChatId("uid_bob_2", "uid_alice_1")
        assertEquals(idAB, idBA)
        assertEquals("direct_uid_alice_1_uid_bob_2", idAB)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp")
    fun `compact_phone_main_screen_displays_bottom_nav_and_unified_sim_call_sms_sheet`() {
        val vm = RabtaViewModel(composeRule.activity.application)

        composeRule.setContent {
            RabtaTheme {
                val simSheetTarget by vm.simSheetTarget.collectAsState()
                MainScreen(vm, AppLanguage.ENGLISH)
                simSheetTarget?.let { target ->
                    UnifiedSimCallSmsBottomSheet(
                        target = target,
                        viewModel = vm,
                        language = AppLanguage.ENGLISH
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Verify ONE unified "Call / SMS" button in top bar opens Dual-SIM Call & SMS bottom sheet
        composeRule.onNodeWithTag("action_sim_call_sms").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("unified_sim_bottom_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_mode_sim_call").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_mode_direct_sms").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("unified_sim_sms_input").assertIsDisplayed()
        vm.dismissUnifiedSimSheet()
        composeRule.waitForIdle()

        // Verify compact phone shows NavigationBar items and NOT NavigationRail
        assertEquals(0, composeRule.onAllNodesWithTag("nav_rail").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("nav_chats").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_groups").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(MainTab.GROUPS, vm.activeTab.value)
        assertEquals(0, composeRule.onAllNodesWithTag("card_global_announcements").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("nav_status").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(MainTab.STATUS, vm.activeTab.value)
        composeRule.onNodeWithTag("card_my_status").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_calls").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(MainTab.CALLS, vm.activeTab.value)
        composeRule.onNodeWithTag("btn_calls_sim_call").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_settings").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(MainTab.SETTINGS, vm.activeTab.value)
        composeRule.onNodeWithTag("settings_profile_card").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w1024dp-h768dp")
    fun `expanded_tablet_main_screen_renders_navigation_rail_and_split_detail_pane`() {
        val vm = RabtaViewModel(composeRule.activity.application)

        composeRule.setContent {
            RabtaTheme {
                MainScreen(vm, AppLanguage.ENGLISH)
            }
        }
        composeRule.waitForIdle()

        // Verify NavigationRail & canonical List-Detail split pane render together on tablet width
        composeRule.onNodeWithTag("nav_rail").assertIsDisplayed()
        composeRule.onNodeWithTag("split_detail_chat_pane").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_text_input").assertIsDisplayed()

        // Switching to Settings hides split chat pane and renders Settings cleanly
        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("split_detail_chat_pane").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("settings_profile_card").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w1280dp-h800dp")
    fun `desktop_window_renders_navigation_rail_split_detail_and_unified_sim_button`() {
        val vm = RabtaViewModel(composeRule.activity.application)

        composeRule.setContent {
            RabtaTheme {
                MainScreen(vm, AppLanguage.ENGLISH)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("action_sim_call_sms").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_rail").assertIsDisplayed()
        composeRule.onNodeWithTag("split_detail_chat_pane").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_text_input").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_groups").performClick()
        composeRule.waitForIdle()
        assertEquals(MainTab.GROUPS, vm.activeTab.value)
        assertEquals(0, composeRule.onAllNodesWithTag("card_global_announcements").fetchSemanticsNodes().size)
    }

    @Test
    fun `language_picker_searches_and_selects_urdu_with_rtl_flag`() {
        val vm = RabtaViewModel(composeRule.activity.application)
        composeRule.setContent {
            RabtaTheme {
                LanguagePickerScreen(vm)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("language_search_input").assertIsDisplayed().performTextInput("Urdu")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("language_option_ur").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(AppLanguage.URDU, vm.repository.currentLanguage.value)
        assertTrue(AppLanguage.URDU.isRtl)
    }

    @Test
    fun `chat_detail_screen_renders_composer_voice_button_and_translate_dialog`() {
        val vm = RabtaViewModel(composeRule.activity.application)
        composeRule.setContent {
            RabtaTheme {
                ChatDetailScreen(
                    viewModel = vm,
                    chatId = "chat_2",
                    language = AppLanguage.ENGLISH,
                    isEmbeddedPane = false
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn_chat_back").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_record_voice").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_text_input").performTextInput("Salam Rabta")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_send_message").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertTrue(composeRule.onAllNodesWithText("Salam Rabta").fetchSemanticsNodes().isNotEmpty())

        composeRule.onNodeWithTag("btn_translate_chat").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat_translate_lang_search").assertIsDisplayed()
    }

    @Test
    fun `terms_and_privacy_screen_renders_tabs_and_records_acceptance`() {
        val vm = RabtaViewModel(composeRule.activity.application)
        vm.navigateTo(Screen.TERMS_PRIVACY)
        composeRule.setContent {
            RabtaTheme {
                TermsAndPrivacyScreen(viewModel = vm, language = AppLanguage.ENGLISH)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("tab_legal_terms").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_legal_privacy").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_legal_permissions").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn_accept_terms_footer").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(Screen.PHONE_REGISTRATION, vm.currentScreen.value)
        assertTrue(vm.repository.userPreferences.value.termsAcceptedEpoch > 0L)
    }

    @Test
    fun `unified_sim_sheet_prefills_offline_sms_and_applies_quick_templates`() {
        val vm = RabtaViewModel(composeRule.activity.application)
        vm.promptSimSms(
            name = "Ahmad Khan",
            phone = "+923001234567",
            initialSmsBody = "Salam, arriving in 10 mins",
            fallbackReason = "Offline mode — send your message as Direct SMS"
        )
        val target = vm.simSheetTarget.value!!

        composeRule.setContent {
            RabtaTheme {
                UnifiedSimCallSmsBottomSheet(
                    target = target,
                    viewModel = vm,
                    language = AppLanguage.ENGLISH
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sim_fallback_reason_banner").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Salam, arriving in 10 mins").fetchSemanticsNodes().isNotEmpty())

        composeRule.onNodeWithTag("quick_sms_template_1").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText("No data balance, please call back").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `starred_messages_screen_and_app_lock_overlay_work_cleanly`() {
        val vm = RabtaViewModel(composeRule.activity.application)
        val firstChatId = vm.repository.conversations.value.first().id
        val firstMsgId = vm.repository.messages.value[firstChatId]?.firstOrNull()?.id
        if (firstMsgId != null) {
            vm.repository.toggleStarMessage(firstChatId, firstMsgId)
        }
        vm.repository.setTwoStepPin(true, "135790")

        var showLock by androidx.compose.runtime.mutableStateOf(true)
        composeRule.setContent {
            RabtaTheme {
                if (showLock) {
                    AppLockOverlay(vm)
                } else {
                    StarredMessagesScreen(vm)
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("app_lock_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("app_lock_pin_input").performTextInput("135790")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_unlock_app").performClick()
        composeRule.waitForIdle()
        assertFalse(vm.isAppLocked.value)

        showLock = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("starred_search_input").assertIsDisplayed()
    }
}
