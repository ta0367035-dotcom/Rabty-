package com.example.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import androidx.core.content.ContextCompat
import com.example.model.CallDirection
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Real device call history from Android's call log (READ_CALL_LOG).
 *
 * This is the only honest source for incoming/missed SIM calls and their
 * real duration: Rabta cannot see a SIM call it did not start, and even
 * for calls it starts the carrier dialer owns the actual talk time.
 * Without the permission the UI must say so instead of inventing
 * "45 seconds / Just now" entries.
 */
data class DeviceCallEntry(
    val id: Long,
    val name: String,
    val number: String,
    val direction: CallDirection,
    val typeLabel: String,
    val dateEpoch: Long,
    val durationSeconds: Int
)

object DeviceCallLog {

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED

    /** Most recent device calls first; empty when permission is missing. */
    fun readRecent(context: Context, limit: Int = 100): List<DeviceCallEntry> {
        if (!hasPermission(context)) return emptyList()
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION
        )
        val entries = mutableListOf<DeviceCallEntry>()
        runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(CallLog.Calls._ID)
                val numberIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                val nameIdx = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
                val typeIdx = cursor.getColumnIndex(CallLog.Calls.TYPE)
                val dateIdx = cursor.getColumnIndex(CallLog.Calls.DATE)
                val durationIdx = cursor.getColumnIndex(CallLog.Calls.DURATION)
                while (cursor.moveToNext() && entries.size < limit) {
                    val type = if (typeIdx >= 0) cursor.getInt(typeIdx) else 0
                    val (direction, label) = when (type) {
                        CallLog.Calls.INCOMING_TYPE -> CallDirection.INCOMING to "Incoming"
                        CallLog.Calls.OUTGOING_TYPE -> CallDirection.OUTGOING to "Outgoing"
                        CallLog.Calls.MISSED_TYPE -> CallDirection.MISSED to "Missed"
                        CallLog.Calls.REJECTED_TYPE -> CallDirection.MISSED to "Rejected"
                        CallLog.Calls.VOICEMAIL_TYPE -> CallDirection.INCOMING to "Voicemail"
                        CallLog.Calls.BLOCKED_TYPE -> CallDirection.MISSED to "Blocked"
                        else -> continue
                    }
                    val number = if (numberIdx >= 0) cursor.getString(numberIdx).orEmpty() else ""
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    entries.add(
                        DeviceCallEntry(
                            id = if (idIdx >= 0) cursor.getLong(idIdx) else entries.size.toLong(),
                            name = name.ifBlank { number.ifBlank { "Unknown" } },
                            number = number,
                            direction = direction,
                            typeLabel = label,
                            dateEpoch = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L,
                            durationSeconds = if (durationIdx >= 0) {
                                maxOf(0, cursor.getInt(durationIdx))
                            } else 0
                        )
                    )
                }
            }
        }
        return entries
    }

    /** "Today, 3:45 PM" / "Yesterday, 9:10 AM" / "12 Jan, 3:45 PM" — real date. */
    fun formatCallTime(epoch: Long): String {
        if (epoch <= 0L) return "Time not recorded"
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = epoch }
        val time = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(epoch))
        val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
        val yesterday = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, -1)
        }
        val wasYesterday = yesterday.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
            yesterday.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
        return when {
            sameDay -> "Today, $time"
            wasYesterday -> "Yesterday, $time"
            now.get(Calendar.YEAR) == then.get(Calendar.YEAR) ->
                SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date(epoch))
            else ->
                SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(Date(epoch))
        }
    }

    /** Real talk time; 0 means the call never connected. */
    fun formatDuration(durationSeconds: Int, direction: CallDirection): String = when {
        direction == CallDirection.MISSED -> "Missed"
        durationSeconds <= 0 -> "Not answered"
        else -> RabtaMediaLimits.formatDuration(durationSeconds)
    }
}
