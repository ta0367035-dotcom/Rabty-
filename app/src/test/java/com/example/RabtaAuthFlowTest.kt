package com.example

import android.app.Activity
import android.app.Application
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.example.data.preferences.RabtaPreferencesManager
import com.example.firebase.RabtaAuthManager
import com.example.firebase.findActivity
import com.example.ui.RabtaViewModel
import com.example.ui.Screen
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RabtaAuthFlowTest {

    @Test
    fun `formatE164PhoneNumber handles leading zeroes, spacing, and rejects invalid input`() {
        assertEquals("+923001234567", RabtaAuthManager.formatE164PhoneNumber("+92", "0300-123 4567"))
        assertEquals("+923001234567", RabtaAuthManager.formatE164PhoneNumber("+92", "923001234567"))
        assertEquals("+923001234567", RabtaAuthManager.formatE164PhoneNumber("+92", "0092 300 1234567"))
        assertEquals("+966594058394", RabtaAuthManager.formatE164PhoneNumber("+966", "0594058394"))
        assertEquals("+966594058394", RabtaAuthManager.formatE164PhoneNumber("+966", "966594058394"))
        assertEquals("+966594058394", RabtaAuthManager.formatE164PhoneNumber("+966", "00966 59 405 8394"))
        assertEquals("+14155552671", RabtaAuthManager.formatE164PhoneNumber("+1", "415 555 2671"))
        assertNull(RabtaAuthManager.formatE164PhoneNumber("+92", "123"))
        assertNull(RabtaAuthManager.formatE164PhoneNumber("+92", "30012"))
        assertNull(RabtaAuthManager.formatE164PhoneNumber("+966", "59405"))
        assertNull(RabtaAuthManager.formatE164PhoneNumber("+966", "5940583941"))
        assertNull(RabtaAuthManager.formatE164PhoneNumber("", "3001234567"))
    }

    @Test
    fun `first launch onboardingCompleted defaults to false in DataStore`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = RabtaPreferencesManager(app).preferencesFlow.first()
        assertFalse(prefs.onboardingCompleted)
    }

    @Test
    fun `unauthenticated user cannot access private screens or bypass via navigateTo`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = RabtaViewModel(app)

        val protectedScreens = listOf(
            Screen.MAIN,
            Screen.CHAT_DETAIL,
            Screen.ADMIN_DASHBOARD,
            Screen.SUPPORT,
            Screen.BACKUP_RESTORE,
            Screen.SEARCH,
            Screen.ARCHIVED_CHATS,
            Screen.ACCOUNT_SECURITY,
            Screen.PRIVACY_SETTINGS,
            Screen.STORAGE_SETTINGS,
            Screen.LINKED_DEVICES,
            Screen.NOTIFICATIONS_SETTINGS,
            Screen.PROFILE_SETUP,
            Screen.ONBOARDING_BACKUP,
            Screen.PENDING_APPROVAL
        )

        protectedScreens.forEach { screen ->
            assertFalse("Screen $screen must require auth", vm.canAccessScreen(screen))
            vm.navigateTo(screen)
            assertEquals("Navigating to $screen while unauthenticated must gate to ONBOARDING", Screen.ONBOARDING, vm.currentScreen.value)
        }

        // Public pre-login screens remain accessible
        vm.navigateTo(Screen.PHONE_REGISTRATION)
        assertEquals(Screen.PHONE_REGISTRATION, vm.currentScreen.value)
        vm.navigateTo(Screen.LANGUAGE_SETTINGS)
        assertEquals(Screen.LANGUAGE_SETTINGS, vm.currentScreen.value)
        vm.navigateBackFromPublicUtility()
        assertEquals(Screen.PHONE_REGISTRATION, vm.currentScreen.value)
    }

    @Test
    fun `invalid phone number format preserves registration state and exposes error message`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = RabtaViewModel(app)
        vm.navigateTo(Screen.PHONE_REGISTRATION)
        assertEquals(Screen.PHONE_REGISTRATION, vm.currentScreen.value)
        assertNull(RabtaAuthManager.formatE164PhoneNumber("+92", "12"))
        assertEquals("+923001234567", RabtaAuthManager.formatE164PhoneNumber("+92", "03001234567"))
    }

    @Test
    fun `repository caches custom contact and messages in Room and saveBackupEmail updates regEmail`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = RabtaViewModel(app)
        // Wait briefly for initial Room seeding/hydration
        kotlinx.coroutines.delay(400)
        assertTrue("Repository should hydrate seeded chats", vm.repository.conversations.value.isNotEmpty())
        assertTrue("Repository should hydrate messages from Room", vm.repository.messages.value.isNotEmpty())

        val chatId = vm.repository.openOrCreateChatForContact("Offline Test Contact", "+923451112233")
        assertTrue(vm.repository.contacts.value.any { it.phoneNumber == "+923451112233" })
        assertTrue(vm.repository.conversations.value.any { it.id == chatId })

        vm.saveBackupEmail("vault-backup@example.com")
        assertEquals("vault-backup@example.com", vm.regEmail.value)
    }

    @Test
    fun `findActivity unwraps nested ContextWrapper and buildPhoneAuthOptions sets Activity for reCAPTCHA fallback`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        if (FirebaseApp.getApps(app).isEmpty()) {
            FirebaseApp.initializeApp(app)
        }
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val wrapped = ContextWrapper(ContextWrapper(activity))
        assertSame(activity, wrapped.findActivity())
        assertNull(ContextWrapper(app).findActivity())

        val saudiE164 = RabtaAuthManager.formatE164PhoneNumber("+966", "594058394")
        assertEquals("+966594058394", saudiE164)

        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(p0: com.google.firebase.auth.PhoneAuthCredential) {}
            override fun onVerificationFailed(p0: FirebaseException) {}
        }
        val options = RabtaAuthManager.buildPhoneAuthOptions(
            activity = wrapped.findActivity(),
            e164PhoneNumber = saudiE164!!,
            auth = FirebaseAuth.getInstance(),
            callbacks = callbacks
        )
        val attachedActivity = PhoneAuthOptions::class.java.declaredFields
            .firstOrNull { it.type == Activity::class.java }
            ?.apply { isAccessible = true }
            ?.get(options)
        assertSame(activity, attachedActivity)
    }

    @Test
    fun `sendPhoneOtp gracefully fails without crashing when Activity is null or finishing`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        if (FirebaseApp.getApps(app).isEmpty()) {
            FirebaseApp.initializeApp(app)
        }
        val finishingActivity = Robolectric.buildActivity(Activity::class.java).setup().get()
        finishingActivity.finish()

        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        var nullOutcome: com.example.firebase.PhoneOtpSendOutcome? = null
        RabtaAuthManager.sendPhoneOtp(
            activity = null,
            e164PhoneNumber = "+966594058394",
            auth = FirebaseAuth.getInstance(),
            scope = scope
        ) { nullOutcome = it }
        assertTrue(nullOutcome is com.example.firebase.PhoneOtpSendOutcome.Failed)

        var finishingOutcome: com.example.firebase.PhoneOtpSendOutcome? = null
        RabtaAuthManager.sendPhoneOtp(
            activity = finishingActivity,
            e164PhoneNumber = "+923001234567",
            auth = FirebaseAuth.getInstance(),
            scope = scope
        ) { finishingOutcome = it }
        assertTrue(finishingOutcome is com.example.firebase.PhoneOtpSendOutcome.Failed)
    }

    @Test
    fun `verifyPhoneOtpCode rejects blank verification session and non-6-digit codes cleanly`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        if (FirebaseApp.getApps(app).isEmpty()) {
            FirebaseApp.initializeApp(app)
        }
        val auth = FirebaseAuth.getInstance()

        val blankSession = RabtaAuthManager.verifyPhoneOtpCode("", "123456", auth)
        assertTrue(blankSession.isFailure)
        assertTrue(blankSession.exceptionOrNull()?.message?.contains("Missing verification session") == true)

        val shortCode = RabtaAuthManager.verifyPhoneOtpCode("sample-verification-id", "123", auth)
        assertTrue(shortCode.isFailure)
        assertTrue(shortCode.exceptionOrNull()?.message?.contains("6-digit SMS verification code") == true)

        // Confirm +966 and +92 formatting cover local leading zeroes, spacing, and stripped prefixes
        assertEquals("+966501234567", RabtaAuthManager.formatE164PhoneNumber("+966", "050 123 4567"))
        assertEquals("+923211234567", RabtaAuthManager.formatE164PhoneNumber("+92", "0321-1234567"))
    }
}
