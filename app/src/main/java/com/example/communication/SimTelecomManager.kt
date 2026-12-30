package com.example.communication

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import com.example.model.SimSlotInfo
import com.example.model.SmsDeliveryState

data class SimDetectionResult(
    val hasPhoneStatePermission: Boolean,
    val sims: List<SimSlotInfo>,
    val statusNote: String
)

/**
 * Handles active Dual-SIM detection via SubscriptionManager,
 * native cellular calling via TelecomManager / Dialer Intent,
 * and offline Direct SMS via SmsManager with SENT/DELIVERED tracking.
 */
object SimTelecomManager {

    @SuppressLint("MissingPermission")
    fun detectActiveSims(context: Context): SimDetectionResult {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPerm) {
            return SimDetectionResult(
                hasPhoneStatePermission = false,
                sims = emptyList(),
                statusNote = "Grant Phone permission to detect active SIM 1 / SIM 2 slots."
            )
        }

        return try {
            val subManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            val infoList: List<SubscriptionInfo> = subManager?.activeSubscriptionInfoList ?: emptyList()

            if (infoList.isEmpty()) {
                SimDetectionResult(
                    hasPhoneStatePermission = true,
                    sims = emptyList(),
                    statusNote = "No active physical or eSIM subscription detected on this device."
                )
            } else {
                val mapped = infoList.sortedBy { it.simSlotIndex }.map { info ->
                    val carrier = info.carrierName?.toString()?.takeIf { it.isNotBlank() }
                        ?: info.displayName?.toString()?.takeIf { it.isNotBlank() }
                        ?: "Mobile Network"
                    @Suppress("DEPRECATION")
                    val numHint = runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            subManager?.getPhoneNumber(info.subscriptionId) ?: ""
                        } else {
                            info.number ?: ""
                        }
                    }.getOrDefault("")

                    SimSlotInfo(
                        slotIndex = info.simSlotIndex.coerceAtLeast(0),
                        subscriptionId = info.subscriptionId,
                        displayName = info.displayName?.toString() ?: "SIM ${info.simSlotIndex + 1}",
                        carrierName = carrier,
                        numberHint = numHint
                    )
                }
                SimDetectionResult(
                    hasPhoneStatePermission = true,
                    sims = mapped,
                    statusNote = "Detected ${mapped.size} active SIM subscription(s)."
                )
            }
        } catch (se: SecurityException) {
            SimDetectionResult(
                hasPhoneStatePermission = false,
                sims = emptyList(),
                statusNote = "Phone permission required to query SIM cards."
            )
        } catch (e: Exception) {
            SimDetectionResult(
                hasPhoneStatePermission = true,
                sims = emptyList(),
                statusNote = "SIM status unavailable: ${e.message}"
            )
        }
    }

    /**
     * Initiates a cellular call using TelecomManager PhoneAccountHandle when available and CALL_PHONE granted,
     * otherwise gracefully opens the system Dialer with the target number and SIM slot hint.
     */
    @SuppressLint("MissingPermission")
    fun initiateCellularCall(
        context: Context,
        phoneNumber: String,
        selectedSim: SimSlotInfo?
    ): Result<String> {
        val cleanPhone = phoneNumber.replace(" ", "").trim()
        if (cleanPhone.isEmpty()) {
            return Result.failure(IllegalArgumentException("Valid phone number is required."))
        }

        val hasCallPhone = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        return try {
            val uri = Uri.fromParts("tel", cleanPhone, null)
            val intentAction = if (hasCallPhone) Intent.ACTION_CALL else Intent.ACTION_DIAL
            val callIntent = Intent(intentAction, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (selectedSim != null) {
                    putExtra("com.android.phone.extra.slot", selectedSim.slotIndex)
                    putExtra("simSlot", selectedSim.slotIndex)
                    putExtra("subscription", selectedSim.subscriptionId)

                    // Match TelecomManager PhoneAccountHandle if permission permits
                    if (hasCallPhone) {
                        val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                        val accounts: List<PhoneAccountHandle> = runCatching {
                            telecom?.callCapablePhoneAccounts ?: emptyList()
                        }.getOrDefault(emptyList())
                        val matchedAccount = accounts.getOrNull(selectedSim.slotIndex)
                        if (matchedAccount != null) {
                            putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, matchedAccount)
                        }
                    }
                }
            }
            context.startActivity(callIntent)
            val simLabel = selectedSim?.label ?: "System Default SIM"
            Result.success(
                if (hasCallPhone) "Dialing $cleanPhone via $simLabel"
                else "Opened system dialer for $cleanPhone ($simLabel)"
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Sends a Direct SMS offline via Android SmsManager for the chosen SIM subscription,
     * tracking SENT and DELIVERED callbacks via PendingIntent broadcasts.
     */
    fun sendDirectSms(
        context: Context,
        phoneNumber: String,
        messageBody: String,
        selectedSim: SimSlotInfo?,
        onStatusUpdate: (SmsDeliveryState, String) -> Unit
    ) {
        val cleanPhone = phoneNumber.replace(" ", "").trim()
        if (cleanPhone.isEmpty() || messageBody.isBlank()) {
            onStatusUpdate(SmsDeliveryState.FAILED, "Phone number and message cannot be empty.")
            return
        }

        val hasSmsPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasSmsPermission) {
            val opened = openSmsComposerFallback(context, cleanPhone, messageBody)
            if (opened) {
                onStatusUpdate(SmsDeliveryState.FALLBACK_COMPOSER, "Opened default SMS app. Grant SEND_SMS to send directly from Rabta.")
            } else {
                onStatusUpdate(SmsDeliveryState.FAILED, "No SMS app found on this device. Tap 'Grant SMS & SIM Permission' above to send via Rabta.")
            }
            return
        }

        onStatusUpdate(SmsDeliveryState.SENDING, "Dispatching SMS via mobile network...")

        val requestId = (System.currentTimeMillis() and 0x7FFFFFFF).toInt()
        val sentAction = "com.example.RABTA_SMS_SENT_$requestId"
        val deliveredAction = "com.example.RABTA_SMS_DELIVERED_$requestId"

        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val sentIntent = PendingIntent.getBroadcast(
            context,
            requestId,
            Intent(sentAction).setPackage(context.packageName),
            piFlags
        )
        val deliveredIntent = PendingIntent.getBroadcast(
            context,
            requestId + 1,
            Intent(deliveredAction).setPackage(context.packageName),
            piFlags
        )

        val appContext = context.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    sentAction -> {
                        when (resultCode) {
                            Activity.RESULT_OK -> onStatusUpdate(SmsDeliveryState.SENT, "SMS sent via carrier network.")
                            SmsManager.RESULT_ERROR_NO_SERVICE -> onStatusUpdate(SmsDeliveryState.FAILED, "No mobile carrier service.")
                            SmsManager.RESULT_ERROR_RADIO_OFF -> onStatusUpdate(SmsDeliveryState.FAILED, "Cellular radio is turned off.")
                            else -> onStatusUpdate(SmsDeliveryState.FAILED, "SMS failed (code $resultCode).")
                        }
                    }
                    deliveredAction -> {
                        if (resultCode == Activity.RESULT_OK) {
                            onStatusUpdate(SmsDeliveryState.DELIVERED, "SMS delivered to recipient device.")
                        }
                        runCatching { appContext.unregisterReceiver(this) }
                    }
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(sentAction)
            addAction(deliveredAction)
        }
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        try {
            val smsManager: SmsManager = resolveSmsManager(context, selectedSim?.subscriptionId)
            val parts = smsManager.divideMessage(messageBody)
            if (parts.size > 1) {
                val sentList = ArrayList<PendingIntent>(parts.size).apply { repeat(parts.size) { add(sentIntent) } }
                val delivList = ArrayList<PendingIntent>(parts.size).apply { repeat(parts.size) { add(deliveredIntent) } }
                smsManager.sendMultipartTextMessage(cleanPhone, null, parts, sentList, delivList)
            } else {
                smsManager.sendTextMessage(cleanPhone, null, messageBody, sentIntent, deliveredIntent)
            }
        } catch (e: Exception) {
            runCatching { appContext.unregisterReceiver(receiver) }
            onStatusUpdate(SmsDeliveryState.FAILED, "Carrier SMS error: ${e.message}")
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveSmsManager(context: Context, subscriptionId: Int?): SmsManager {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = context.getSystemService(SmsManager::class.java)
            if (subscriptionId != null && subscriptionId > 0) base.createForSubscriptionId(subscriptionId)
            else base
        } else {
            if (subscriptionId != null && subscriptionId > 0) SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
            else SmsManager.getDefault()
        }
    }

    fun openSmsComposerFallback(context: Context, phoneNumber: String, messageBody: String): Boolean {
        val cleanPhone = phoneNumber.replace(" ", "").trim()
        val smsIntent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:$cleanPhone")
            putExtra("sms_body", messageBody)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(smsIntent)
            true
        }.getOrDefault(false)
    }
}
