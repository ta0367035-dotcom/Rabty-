package com.example.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.local.RabtaDatabase
import com.example.data.preferences.RabtaPreferencesManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Background WorkManager worker that syncs device phone contacts with Rabta's registered
 * user directory and persists results locally into Room.
 */
class ContactSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val hasContactsPermission = ContextCompat.checkSelfPermission(
            applicationContext,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasContactsPermission) {
            return Result.success(
                workDataOf(
                    KEY_STATUS to STATUS_PERMISSION_REQUIRED,
                    KEY_TOTAL_SCANNED to 0,
                    KEY_RABTA_MATCHED to 0,
                    KEY_NEW_ADDED to 0
                )
            )
        }

        return withContext(Dispatchers.IO) {
            try {
                val database = RabtaDatabase.getInstance(applicationContext)
                val prefsManager = RabtaPreferencesManager(applicationContext)
                val prefs = runCatching { prefsManager.preferencesFlow.first() }.getOrNull()
                val userDialCode = inputData.getString(KEY_DEFAULT_DIAL_CODE)
                    ?: PhoneNumberHelper.inferCountryFromE164(
                        prefs?.currentUserPhone.orEmpty()
                    ).dialCode

                val matcher = matcherOverrideForTesting
                    ?: CompositeRabtaRegistrationMatcher(applicationContext, database)

                val report = ContactSyncEngine.syncContactsIntoRoom(
                    context = applicationContext,
                    database = database,
                    defaultDialCode = userDialCode,
                    matcher = matcher
                )

                val summary = if (report.totalScanned == 0) {
                    "No device contacts found • ${report.rabtaMatchedCount} on Rabta"
                } else {
                    "Synced ${report.totalScanned} contacts • ${report.rabtaMatchedCount} on Rabta"
                }
                prefsManager.updateContactSyncStatus(report.syncedAtEpoch, summary)

                Result.success(
                    workDataOf(
                        KEY_STATUS to STATUS_SYNCED,
                        KEY_TOTAL_SCANNED to report.totalScanned,
                        KEY_RABTA_MATCHED to report.rabtaMatchedCount,
                        KEY_NEW_ADDED to report.newContactsAdded
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (runAttemptCount < 3) Result.retry() else Result.failure()
            }
        }
    }

    companion object {
        const val KEY_DEFAULT_DIAL_CODE = "default_dial_code"
        const val KEY_STATUS = "sync_status"
        const val KEY_TOTAL_SCANNED = "total_scanned"
        const val KEY_RABTA_MATCHED = "rabta_matched"
        const val KEY_NEW_ADDED = "new_added"

        const val STATUS_SYNCED = "SYNCED"
        const val STATUS_PERMISSION_REQUIRED = "PERMISSION_REQUIRED"

        @Volatile
        internal var matcherOverrideForTesting: RabtaRegistrationMatcher? = null
    }
}
