package com.example.contacts

import android.content.Context
import android.provider.ContactsContract
import com.example.data.local.ContactEntity
import com.example.data.local.RabtaDatabase
import com.example.firebase.UserProfileRepository
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class DevicePhoneContact(
    val lookupKey: String,
    val displayName: String,
    val rawPhone: String,
    val normalizedPhone: String
)

data class RabtaDirectoryMatch(
    val displayName: String? = null,
    val statusBio: String? = null
)

data class ContactSyncReport(
    val totalScanned: Int,
    val rabtaMatchedCount: Int,
    val newContactsAdded: Int,
    val syncedAtEpoch: Long
)

interface RabtaRegistrationMatcher {
    suspend fun findRegisteredMatches(normalizedPhones: Set<String>): Map<String, RabtaDirectoryMatch>
}

class CompositeRabtaRegistrationMatcher(
    private val context: Context,
    private val database: RabtaDatabase
) : RabtaRegistrationMatcher {

    override suspend fun findRegisteredMatches(normalizedPhones: Set<String>): Map<String, RabtaDirectoryMatch> {
        if (normalizedPhones.isEmpty()) return emptyMap()
        val matches = mutableMapOf<String, RabtaDirectoryMatch>()

        // 1. Cross-check known Rabta directory / verified users cached locally in Room
        val knownUsers = database.adminDao().getAllUsersOnce()
        knownUsers.filter { it.accountStatus == "APPROVED" || it.otpVerified }.forEach { user ->
            val e164 = PhoneNumberHelper.normalizeToE164(user.phoneNumber) ?: return@forEach
            if (e164 in normalizedPhones) {
                matches[e164] = RabtaDirectoryMatch(
                    displayName = user.name,
                    statusBio = "On Rabta"
                )
            }
        }

        // Cross-check existing registered contacts cached locally
        database.contactDao().getAllContactsOnce()
            .filter { it.isRegisteredOnRabta }
            .forEach { contact ->
                val e164 = contact.normalizedPhone.ifBlank {
                    PhoneNumberHelper.normalizeToE164(contact.phoneNumber).orEmpty()
                }
                if (e164 in normalizedPhones && !matches.containsKey(e164)) {
                    matches[e164] = RabtaDirectoryMatch(
                        displayName = contact.name,
                        statusBio = contact.statusBio.ifBlank { "On Rabta" }
                    )
                }
            }

        // 2. Query Firestore /rabta_directory/{sha256} when signed in with Firebase Auth
        val remainingPhones = normalizedPhones.filterNot { matches.containsKey(it) }
        if (remainingPhones.isNotEmpty() && isFirebaseSignedIn()) {
            // Batch the remote lookup as well: lookupDirectoryByHashes caps
            // a single call, so one big call would silently skip everyone
            // past the cap.
            val repository = UserProfileRepository(context)
            for (batch in remainingPhones.chunked(ContactSyncEngine.DIRECTORY_LOOKUP_BATCH_SIZE)) {
                val hashToPhone = batch.associateBy { PhoneNumberHelper.sha256Hex(it) }
                val remoteHits = runCatching {
                    repository.lookupDirectoryByHashes(hashToPhone.keys)
                }.getOrDefault(emptyMap())

                remoteHits.forEach { (hash, remoteName) ->
                    val phone = hashToPhone[hash] ?: return@forEach
                    matches[phone] = RabtaDirectoryMatch(
                        displayName = remoteName.ifBlank { null },
                        statusBio = "On Rabta"
                    )
                }
            }
        }

        return matches
    }

    private fun isFirebaseSignedIn(): Boolean {
        return runCatching {
            FirebaseApp.getApps(context).isNotEmpty() && FirebaseAuth.getInstance().currentUser != null
        }.getOrDefault(false)
    }
}

object ContactSyncEngine {

    /** Hashes per directory-lookup batch (kept under the lookup's own cap). */
    const val DIRECTORY_LOOKUP_BATCH_SIZE = 100

    private const val UPSERT_CHUNK_SIZE = 500

    /**
     * Reads phone numbers from Android's ContactsContract provider (requires READ_CONTACTS)
     * and deduplicates by normalized E.164 phone number.
     */
    suspend fun readDeviceContacts(
        context: Context,
        defaultDialCode: String = "+92"
    ): List<DevicePhoneContact> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val deduplicated = LinkedHashMap<String, DevicePhoneContact>()

        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} ASC"
            )?.use { cursor ->
                val lookupIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)

                while (cursor.moveToNext()) {
                    val rawNumber = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                    val normalized = PhoneNumberHelper.normalizeToE164(rawNumber, defaultDialCode) ?: continue
                    if (deduplicated.containsKey(normalized)) continue

                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty().trim() else ""
                    val lookupKey = if (lookupIdx >= 0) cursor.getString(lookupIdx).orEmpty() else normalized
                    deduplicated[normalized] = DevicePhoneContact(
                        lookupKey = lookupKey.ifBlank { normalized },
                        displayName = name.ifBlank { normalized },
                        rawPhone = rawNumber.trim(),
                        normalizedPhone = normalized
                    )
                }
            }
        }
        deduplicated.values.toList()
    }

    /**
     * Syncs device contacts against Rabta's registered directory and stores all contacts
     * (preserving block state and flagging `isRegisteredOnRabta`) locally in Room.
     */
    suspend fun syncContactsIntoRoom(
        context: Context,
        database: RabtaDatabase,
        defaultDialCode: String = "+92",
        matcher: RabtaRegistrationMatcher = CompositeRabtaRegistrationMatcher(context, database)
    ): ContactSyncReport = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val deviceContacts = readDeviceContacts(context, defaultDialCode)
        val existingRoomContacts = database.contactDao().getAllContactsOnce()

        // Index existing Room contacts by normalized E.164 phone number so we preserve IDs and block flags
        val existingByNormalized = mutableMapOf<String, ContactEntity>()
        val existingNormalizedUpdates = mutableListOf<ContactEntity>()
        existingRoomContacts.forEach { entity ->
            val e164 = entity.normalizedPhone.ifBlank {
                PhoneNumberHelper.normalizeToE164(entity.phoneNumber, defaultDialCode).orEmpty()
            }
            if (e164.isNotBlank()) {
                existingByNormalized[e164] = entity
                if (entity.normalizedPhone.isBlank()) {
                    existingNormalizedUpdates += entity.copy(normalizedPhone = e164)
                }
            }
        }

        val allNormalizedToCheck = (
            deviceContacts.map { it.normalizedPhone } + existingByNormalized.keys
            ).toSet()
        // Check in batches: the directory lookup underneath only handles a
        // limited number of hashes per call (it used to stop at the first
        // 150, so contacts after that were never matched). Batching here
        // means every contact is checked, however large the address book.
        val rabtaMatches = mutableMapOf<String, RabtaDirectoryMatch>()
        for (batch in allNormalizedToCheck.chunked(DIRECTORY_LOOKUP_BATCH_SIZE)) {
            rabtaMatches.putAll(matcher.findRegisteredMatches(batch.toSet()))
        }

        var newAdded = 0
        val toUpsert = mutableListOf<ContactEntity>()

        // Backfill normalizedPhone & Rabta registration status on existing stored contacts
        existingNormalizedUpdates.forEach { updated ->
            val isOnRabta = updated.isRegisteredOnRabta || rabtaMatches.containsKey(updated.normalizedPhone)
            toUpsert += updated.copy(
                isRegisteredOnRabta = isOnRabta,
                syncedAtEpoch = now
            )
        }

        deviceContacts.forEach { deviceContact ->
            val existing = existingByNormalized[deviceContact.normalizedPhone]
            val match = rabtaMatches[deviceContact.normalizedPhone]
            val isOnRabta = match != null || (existing?.isRegisteredOnRabta == true)
            val country = PhoneNumberHelper.inferCountryFromE164(deviceContact.normalizedPhone)

            val resolvedName = deviceContact.displayName.ifBlank {
                match?.displayName ?: existing?.name ?: deviceContact.normalizedPhone
            }
            val resolvedBio = when {
                isOnRabta -> match?.statusBio ?: existing?.statusBio?.takeIf { it.isNotBlank() }
                    ?: "On Rabta"
                existing != null && existing.statusBio.isNotBlank() -> existing.statusBio
                else -> "Not on Rabta yet • Tap for Direct SMS"
            }

            if (existing == null) {
                newAdded++
            }

            val deterministicId = existing?.id
                ?: "sync_${PhoneNumberHelper.sha256Hex(deviceContact.normalizedPhone).take(16)}"

            toUpsert += ContactEntity(
                id = deterministicId,
                name = resolvedName,
                phoneNumber = deviceContact.rawPhone.ifBlank { deviceContact.normalizedPhone },
                countryName = existing?.countryName?.ifBlank { country.name } ?: country.name,
                countryFlag = existing?.countryFlag?.ifBlank { country.flag } ?: country.flag,
                statusBio = resolvedBio,
                isBlocked = existing?.isBlocked ?: false,
                isRegisteredOnRabta = isOnRabta,
                normalizedPhone = deviceContact.normalizedPhone,
                syncedAtEpoch = now,
                source = if (existing?.source == "SEED") "SEED" else "DEVICE_SYNC"
            )
        }

        // Upsert in chunks so a very large address book does not become
        // one giant Room transaction.
        for (chunk in toUpsert.chunked(UPSERT_CHUNK_SIZE)) {
            database.contactDao().upsertAll(chunk)
        }

        val finalContacts = database.contactDao().getAllContactsOnce()
        val matchedCount = finalContacts.count { it.isRegisteredOnRabta }

        ContactSyncReport(
            totalScanned = deviceContacts.size,
            rabtaMatchedCount = matchedCount,
            newContactsAdded = newAdded,
            syncedAtEpoch = now
        )
    }
}
