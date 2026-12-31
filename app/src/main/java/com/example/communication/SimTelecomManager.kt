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
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.model.SimSlotInfo
import com.example.model.SmsDeliveryState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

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
/**
 * Result of starting a cellular call. [startedDirectly] is true only when
 * Rabta itself placed the call (CALL_PHONE granted, ACTION_CALL). When it
 * is false the system dialer was merely opened with the number filled in:
 * the user may cancel there, so NO call-history entry must be written for
 * it. Callers that log history must use initiateCellularCallDetailed and
 * log only when startedDirectly is true.
 */
data class CellularCallResult(
    val startedDirectly: Boolean,
    val message: String
)

object SimTelecomManager {

    private val smsRequestCounter = AtomicInteger(0)

    /** SMS sends currently in flight, keyed by number+body+SIM, so a
     *  double-tap (or a recomposed button) cannot send/log the same SMS
     *  twice. Entries clear when the send finishes or times out. */
    private val smsInFlight = ConcurrentHashMap.newKeySet<String>()

    private const val SMS_RECEIVER_TIMEOUT_MS = 5 * 60 * 1000L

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
    fun initiateCellularCall(
        context: Context,
        phoneNumber: String,
        selectedSim: SimSlotInfo?
    ): Result<String> =
        initiateCellularCallDetailed(context, phoneNumber, selectedSim)
            .map { it.message }

    @SuppressLint("MissingPermission")
    fun initiateCellularCallDetailed(
        context: Context,
        phoneNumber: String,
        selectedSim: SimSlotInfo?
    ): Result<CellularCallResult> {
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
                        // Prefer the account whose id carries this
                        // subscription id; slot order is only a fallback
                        // (it is a guess and cannot guarantee the SIM).
                        val matchedAccount = accounts.firstOrNull {
                            it.id.contains(selectedSim.subscriptionId.toString())
                        } ?: accounts.getOrNull(selectedSim.slotIndex)
                        if (matchedAccount != null) {
                            putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, matchedAccount)
                        }
                    }
                }
            }
            context.startActivity(callIntent)
            val simLabel = selectedSim?.label ?: "System Default SIM"
            Result.success(
                CellularCallResult(
                    startedDirectly = hasCallPhone,
                    message = if (hasCallPhone) "Dialing $cleanPhone via $simLabel"
                    else "Opened system dialer for $cleanPhone ($simLabel)"
                )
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

        // Duplicate guard: the same SMS (number + body + SIM) already in
        // flight is not sent again. This stops double-tap duplicates,
        // which cost money and used to log the message twice in chat.
        val inFlightKey = "$cleanPhone|${selectedSim?.subscriptionId ?: -1}|${messageBody.trim()}"
        if (!smsInFlight.add(inFlightKey)) {
            onStatusUpdate(SmsDeliveryState.SENDING, "This SMS is already being sent.")
            return
        }

        onStatusUpdate(SmsDeliveryState.SENDING, "Dispatching SMS via mobile network...")

        // Unique per send (millisecond ids collided on fast double sends).
        val requestId = smsRequestCounter.incrementAndGet() * 2 +
            (System.nanoTime() and 0x3FFFFFFF).toInt()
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
        // Multipart SMS fires one callback per part; forward SENT and
        // DELIVERED at most once each so callers never log duplicates.
        val sentReported = AtomicBoolean(false)
        val deliveredReported = AtomicBoolean(false)
        val finished = AtomicBoolean(false)
        val timeoutHandler = Handler(Looper.getMainLooper())
        lateinit var receiver: BroadcastReceiver
        fun finish() {
            if (finished.compareAndSet(false, true)) {
                timeoutHandler.removeCallbacksAndMessages(null)
                smsInFlight.remove(inFlightKey)
                runCatching { appContext.unregisterReceiver(receiver) }
            }
        }
        receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    sentAction -> {
                        if (!sentReported.compareAndSet(false, true)) return
                        when (resultCode) {
                            Activity.RESULT_OK -> {
                                // Send is done; allow the same text to be
                                // sent again later. The receiver stays
                                // registered for the delivery report.
                                smsInFlight.remove(inFlightKey)
                                onStatusUpdate(SmsDeliveryState.SENT, "SMS sent via carrier network.")
                            }
                            SmsManager.RESULT_ERROR_NO_SERVICE -> {
                                onStatusUpdate(SmsDeliveryState.FAILED, "No mobile carrier service.")
                                finish()
                            }
                            SmsManager.RESULT_ERROR_RADIO_OFF -> {
                                onStatusUpdate(SmsDeliveryState.FAILED, "Cellular radio is turned off.")
                                finish()
                            }
                            else -> {
                                onStatusUpdate(SmsDeliveryState.FAILED, "SMS failed (code $resultCode).")
                                finish()
                            }
                        }
                    }
                    deliveredAction -> {
                        if (resultCode == Activity.RESULT_OK &&
                            deliveredReported.compareAndSet(false, true)
                        ) {
                            onStatusUpdate(SmsDeliveryState.DELIVERED, "SMS delivered to recipient device.")
                        }
                        finish()
                    }
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(sentAction)
            addAction(deliveredAction)
        }
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        // A delivery report may never arrive; without this the receiver
        // (and the in-flight entry) would leak for the life of the process.
        timeoutHandler.postDelayed({ finish() }, SMS_RECEIVER_TIMEOUT_MS)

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
            finish()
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
