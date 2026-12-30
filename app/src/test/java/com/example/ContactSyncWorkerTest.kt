package com.example

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.ContactsContract
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.example.contacts.ContactSyncScheduler
import com.example.contacts.ContactSyncWorker
import com.example.contacts.PhoneNumberHelper
import com.example.contacts.RabtaDirectoryMatch
import com.example.contacts.RabtaRegistrationMatcher
import com.example.data.local.ContactEntity
import com.example.data.local.RabtaDatabase
import com.example.data.preferences.RabtaPreferencesManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ContactSyncWorkerTest {

    private lateinit var context: Application

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        ContactSyncWorker.matcherOverrideForTesting = null
    }

    @After
    fun tearDown() {
        ContactSyncWorker.matcherOverrideForTesting = null
    }

    @Test
    fun `phone number helper normalizes pakistan saudi and international formats to e164`() {
        assertEquals("+923001234567", PhoneNumberHelper.normalizeToE164("0300-1234567", "+92"))
        assertEquals("+923001234567", PhoneNumberHelper.normalizeToE164("+92 300 1234567", "+92"))
        assertEquals("+923001234567", PhoneNumberHelper.normalizeToE164("923001234567", "+92"))
        assertEquals("+966501234567", PhoneNumberHelper.normalizeToE164("00966 50 123 4567", "+92"))
        assertEquals("+966501234567", PhoneNumberHelper.normalizeToE164("050 123 4567", "+966"))
        assertNull(PhoneNumberHelper.normalizeToE164("", "+92"))
        assertNull(PhoneNumberHelper.normalizeToE164("123", "+92"))

        val hash1 = PhoneNumberHelper.sha256Hex("+923001234567")
        val hash2 = PhoneNumberHelper.sha256Hex("+923001234567")
        assertEquals(64, hash1.length)
        assertEquals(hash1, hash2)
        assertTrue(hash1.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun `worker returns permission required cleanly when READ_CONTACTS is missing`() = runBlocking {
        Shadows.shadowOf(context).denyPermissions(Manifest.permission.READ_CONTACTS)

        val worker = TestListenableWorkerBuilder<ContactSyncWorker>(context).build()
        val result = worker.doWork()

        assertTrue(result is ListenableWorker.Result.Success)
        val output = (result as ListenableWorker.Result.Success).outputData
        assertEquals(
            ContactSyncWorker.STATUS_PERMISSION_REQUIRED,
            output.getString(ContactSyncWorker.KEY_STATUS)
        )
        assertEquals(0, output.getInt(ContactSyncWorker.KEY_TOTAL_SCANNED, -1))
    }

    @Test
    fun `worker syncs device contacts identifies rabta users preserves block flag and stores in room`() = runBlocking {
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)

        val fakeProvider = FakeContactsContentProvider(
            rows = listOf(
                Triple("lk_1", "Bilal Rabta", "0321-7654321"),
                Triple("lk_2", "Bilal Duplicate", "+92 321 7654321"),
                Triple("lk_3", "Tariq Saudi SMS", "+966 55 888 9999"),
                Triple("lk_4", "Blocked Friend", "0300-1112233")
            )
        )
        fakeProvider.onCreate()
        ShadowContentResolver.registerProviderInternal(ContactsContract.AUTHORITY, fakeProvider)

        val db = RabtaDatabase.getInstance(context)
        val blockedSeed = ContactEntity(
            id = "ct_blocked_existing",
            name = "Blocked Friend",
            phoneNumber = "+923001112233",
            countryName = "Pakistan",
            countryFlag = "🇵🇰",
            statusBio = "Muted & Blocked",
            isBlocked = true,
            isRegisteredOnRabta = false
        )
        db.contactDao().upsert(blockedSeed)

        ContactSyncWorker.matcherOverrideForTesting = object : RabtaRegistrationMatcher {
            override suspend fun findRegisteredMatches(
                normalizedPhones: Set<String>
            ): Map<String, RabtaDirectoryMatch> {
                val hits = mutableMapOf<String, RabtaDirectoryMatch>()
                if ("+923217654321" in normalizedPhones) {
                    hits["+923217654321"] = RabtaDirectoryMatch(
                        displayName = "Bilal Verified",
                        statusBio = "On Rabta • Signal E2EE"
                    )
                }
                if ("+923001112233" in normalizedPhones) {
                    hits["+923001112233"] = RabtaDirectoryMatch(
                        displayName = "Blocked Friend",
                        statusBio = "On Rabta"
                    )
                }
                return hits
            }
        }

        val worker = TestListenableWorkerBuilder<ContactSyncWorker>(context)
            .setInputData(workDataOf(ContactSyncWorker.KEY_DEFAULT_DIAL_CODE to "+92"))
            .build()

        val result = worker.doWork()
        assertTrue(result is ListenableWorker.Result.Success)
        val output = (result as ListenableWorker.Result.Success).outputData
        assertEquals(ContactSyncWorker.STATUS_SYNCED, output.getString(ContactSyncWorker.KEY_STATUS))
        assertEquals(3, output.getInt(ContactSyncWorker.KEY_TOTAL_SCANNED, -1))
        assertTrue(output.getInt(ContactSyncWorker.KEY_RABTA_MATCHED, 0) >= 2)

        val storedBilal = db.contactDao().getByNormalizedPhone("+923217654321")
        assertNotNull(storedBilal)
        assertTrue(storedBilal!!.isRegisteredOnRabta)
        assertEquals("DEVICE_SYNC", storedBilal.source)
        assertFalse(storedBilal.isBlocked)

        val storedTariq = db.contactDao().getByNormalizedPhone("+966558889999")
        assertNotNull(storedTariq)
        assertFalse(storedTariq!!.isRegisteredOnRabta)
        assertEquals("Saudi Arabia", storedTariq.countryName)
        assertEquals("🇸🇦", storedTariq.countryFlag)
        assertEquals("DEVICE_SYNC", storedTariq.source)

        val storedBlocked = db.contactDao().getByNormalizedPhone("+923001112233")
        assertNotNull(storedBlocked)
        assertTrue("Block state must survive contact sync", storedBlocked!!.isBlocked)
        assertTrue("Rabta registration flag should update", storedBlocked.isRegisteredOnRabta)

        val prefs = RabtaPreferencesManager(context).preferencesFlow.first()
        assertTrue(prefs.lastContactSyncEpoch > 0L)
        assertTrue(prefs.lastContactSyncSummary.contains("Synced 3 contacts"))
    }

    @Test
    fun `scheduler enqueues periodic and immediate unique work requests`() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val workManager = WorkManager.getInstance(context)

        ContactSyncScheduler.schedulePeriodicSync(context, "+966")
        ContactSyncScheduler.enqueueImmediateSync(context, "+966")

        val periodicInfos = workManager
            .getWorkInfosForUniqueWork(ContactSyncScheduler.UNIQUE_PERIODIC_WORK)
            .get()
        assertEquals(1, periodicInfos.size)
        assertTrue(
            periodicInfos.first().state in setOf(
                WorkInfo.State.ENQUEUED,
                WorkInfo.State.RUNNING
            )
        )

        val immediateInfos = workManager
            .getWorkInfosForUniqueWork(ContactSyncScheduler.UNIQUE_IMMEDIATE_WORK)
            .get()
        assertEquals(1, immediateInfos.size)
    }

    @Test
    fun `room migration 2 to 3 adds contact sync columns and index cleanly`() {
        val dbName = "test_migration_v2_to_v3.db"
        context.getDatabasePath(dbName).delete()

        val callback = object : SupportSQLiteOpenHelper.Callback(2) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS contacts (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        phoneNumber TEXT NOT NULL,
                        countryName TEXT NOT NULL,
                        countryFlag TEXT NOT NULL,
                        statusBio TEXT NOT NULL,
                        isBlocked INTEGER NOT NULL,
                        isRegisteredOnRabta INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO contacts (id, name, phoneNumber, countryName, countryFlag, statusBio, isBlocked, isRegisteredOnRabta)
                    VALUES ('legacy_1', 'Usman Legacy', '+923001234567', 'Pakistan', '🇵🇰', 'Hey', 0, 1)
                    """.trimIndent()
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(callback)
                .build()
        )
        val sqliteDb = helper.writableDatabase
        RabtaDatabase.MIGRATION_2_3.migrate(sqliteDb)

        sqliteDb.query("SELECT id, normalizedPhone, syncedAtEpoch, source FROM contacts WHERE id = 'legacy_1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("legacy_1", c.getString(0))
            assertEquals("", c.getString(1))
            assertEquals(0L, c.getLong(2))
            assertEquals("SEED", c.getString(3))
        }

        sqliteDb.query("PRAGMA index_list('contacts')").use { idxCursor ->
            val indexNames = mutableListOf<String>()
            val nameCol = idxCursor.getColumnIndex("name")
            while (idxCursor.moveToNext()) {
                if (nameCol >= 0) indexNames += idxCursor.getString(nameCol)
            }
            assertTrue(indexNames.contains("index_contacts_normalizedPhone"))
        }

        helper.close()
        context.getDatabasePath(dbName).delete()
    }

    private class FakeContactsContentProvider(
        private val rows: List<Triple<String, String, String>>
    ) : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val cols = arrayOf(
                ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            return MatrixCursor(cols).apply {
                rows.forEach { (lookup, name, num) ->
                    addRow(arrayOf(lookup, name, num))
                }
            }
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?
        ): Int = 0
    }
}
