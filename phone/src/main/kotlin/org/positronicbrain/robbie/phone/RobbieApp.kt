package org.positronicbrain.robbie.phone

import android.app.Application
import android.media.MediaMetadataRetriever
import android.os.SystemClock
import androidx.room.Room
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.positronicbrain.robbie.core.AccountStore
import org.positronicbrain.robbie.core.AccountSync
import org.positronicbrain.robbie.core.BrainClient
import org.positronicbrain.robbie.core.CacheFence
import org.positronicbrain.robbie.core.CaptureSession
import org.positronicbrain.robbie.core.DurableWriter
import org.positronicbrain.robbie.core.FinishedRecordings
import org.positronicbrain.robbie.core.CommandSender
import org.positronicbrain.robbie.core.Credentials
import org.positronicbrain.robbie.core.DeviceAuth
import org.positronicbrain.robbie.core.HttpDeviceAuthApi
import org.positronicbrain.robbie.core.KeystoreSigningKey
import org.positronicbrain.robbie.core.NoteCache
import org.positronicbrain.robbie.core.Notification
import org.positronicbrain.robbie.core.OutboxDatabase
import org.positronicbrain.robbie.core.Uploader
import org.positronicbrain.robbie.core.WatchHandoff
import org.positronicbrain.robbie.phone.notify.Notifier
import org.positronicbrain.robbie.phone.sync.UploadWorker
import org.positronicbrain.robbie.wearlink.WatchInbox
import org.positronicbrain.robbie.wearlink.WatchLink
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher

/**
 * What the app owns for its whole life.
 *
 * Hand-wired rather than injected. The graph is eight objects and one of them is a database;
 * a dependency-injection framework here would be more machinery than the thing it wires.
 */
class RobbieApp : Application() {

    private val pairingGeneration = AtomicLong()
    private val pairingPostLock = Any()
    private val fence by lazy { CacheFence({ pairing }, { accounts.version }) }

    /** A recording stopped on this phone that the person has not been told of yet. */
    val savedRecording = MutableStateFlow<String?>(null)

    /** Outlives any screen: what must finish once started. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Bumped when a note arrives from the watch, so an open screen looks again. */
    val watchArrivals = MutableStateFlow(0)

    private fun deviceId(): String? = credentials.load()?.deviceId

    val pairing: Long get() = pairingGeneration.get()

    /** Synchronous so in-flight work sees unpairing before the cache clear is scheduled. */
    fun invalidatePairing() {
        synchronized(pairingPostLock) { pairingGeneration.incrementAndGet() }
        accounts.signOut()
    }

    /** `commit`, not `apply`: after a crash the book decides what may be shown. */
    val accountsWriter = DurableWriter { book ->
        getSharedPreferences("robbie.accounts", MODE_PRIVATE).edit().putString("book", book).commit()
    }

    /** Spaces, choices and who holds the phone. */
    val accounts: AccountStore by lazy {
        val prefs = getSharedPreferences("robbie.accounts", MODE_PRIVATE)
        AccountStore(
            read = { prefs.getString("book", null) },
            // Off the main thread, in order; await `accountsWriter.durable()` where it matters.
            write = accountsWriter::write,
            pairedBeforeFirstRun = { credentials.load()?.deviceId },
        )
    }

    val accountSync: AccountSync by lazy {
        AccountSync(accounts, database.outbox(), database.commands(), cache)
    }

    /** What the account may see after a sync, and the version that says so. */
    data class Membership(val spaceIds: List<String>, val version: Long)

    /**
     * Ask `/v1/me` and apply the answer: drop what is no longer visible, refuse what can no
     * longer be sent. An answer overtaken by a newer request changes nothing, and what stands is
     * returned. Null when the pairing that asked has ended.
     */
    suspend fun syncAccount(started: Long, client: BrainClient): Membership? {
        val sync = accounts.beginSync()
        val me = client.me()
        val devices = if (accountSync.needsDeviceProof(me)) {
            runCatching { client.devices().items.map { it.id }.toSet() }.getOrDefault(emptySet())
        } else {
            emptySet()
        }
        var lost = emptySet<String>()
        var membership: Membership? = null
        cacheIfCurrent(started) {
            lost = accountSync.apply(me, devices, sync, stillCurrent = { started == pairing }).orEmpty()
            if (started == pairing) {
                membership = Membership(accounts.book.value.spaces.map { it.id }, accounts.version)
            }
        }
        if (lost.isNotEmpty()) {
            // Titles already on the shade, and audio kept for replay, go too.
            notifier.cancelAll()
            deletePlaybackFiles()
        }
        // Whose cache it is goes to disk before anything is cached under it.
        accountsWriter.durable()
        return membership
    }

    fun deletePlaybackFiles() {
        cacheDir.listFiles { file -> file.name.startsWith("playback-") }?.forEach { it.delete() }
    }

    fun holds(started: Long, version: Long? = null): Boolean = fence.holds(started, version)

    suspend fun cacheIfCurrent(started: Long, version: Long? = null, write: suspend () -> Unit) =
        fence.write(started, version, write)

    suspend fun clearPairingCache() {
        fence.locked {
            cache.clear()
            accounts.forgetCache()
        }
        accountsWriter.durable()
    }

    /** Before a new credential is stored: nothing of an earlier pairing is left to show. */
    suspend fun forgetPreviousPairing() {
        accounts.signOut()
        clearPairingCache()
        notifier.cancelAll()
        deletePlaybackFiles()
    }

    /** Serialize posting with invalidation; the coroutine mutex also guards the posted mark. */
    fun postIfCurrent(started: Long, notification: Notification): Boolean =
        synchronized(pairingPostLock) {
            started == pairing && notifier.post(notification)
        }

    val credentials: Credentials by lazy { Credentials(this) }

    val database: OutboxDatabase by lazy {
        Room.databaseBuilder(this, OutboxDatabase::class.java, "robbie-outbox.db")
            .addMigrations(
                OutboxDatabase.MIGRATION_1_2,
                OutboxDatabase.MIGRATION_2_3,
                OutboxDatabase.MIGRATION_3_4,
                OutboxDatabase.MIGRATION_4_5,
                OutboxDatabase.MIGRATION_5_6,
                OutboxDatabase.MIGRATION_6_7,
                OutboxDatabase.MIGRATION_7_8,
                OutboxDatabase.MIGRATION_8_9,
                OutboxDatabase.MIGRATION_9_10,
            )
            .build()
    }

    /**
     * This phone's own credential (spec §7.5).
     *
     * The private key is in the Android Keystore and is never handed to anything below; every
     * other object here asks [DeviceAuth] for a token and knows nothing about how one is made.
     */
    val deviceAuth: DeviceAuth by lazy {
        DeviceAuth(
            credentials = credentials,
            key = KeystoreSigningKey(),
            apiFor = { baseUrl -> HttpDeviceAuthApi(baseUrl) },
        )
    }

    val notifier: Notifier by lazy { Notifier(this) }

    /**
     * A client, if this phone is paired.
     *
     * Built per call rather than cached, so unpairing takes effect immediately everywhere —
     * including inside a worker that is mid-drain. The token, unlike the client, IS cached:
     * see [DeviceAuth].
     */
    fun client(): BrainClient? {
        val started = pairing
        val session = credentials.load() ?: return null
        return BrainClient(
            baseUrl = session.baseUrl,
            organizationId = session.organizationId,
            // Bound to this pairing: a request still running after the phone changes hands
            // fails as a network error (retried, never refused) instead of borrowing the next
            // person's token.
            accessToken = { force ->
                fun check() {
                    if (started != pairing) throw IOException("This phone was paired again.")
                }
                check()
                deviceAuth.tokenFor(session, force).also { check() }
            },
        )
    }

    /** A client for draining the queues: none until the server has said whose they are. */
    private fun sendingClient(): BrainClient? = if (accounts.current == null) null else client()

    val uploader: Uploader by lazy {
        Uploader(database.outbox(), accountFor = { accounts.current }) { sendingClient() }
    }

    /** The other half of the outbox: decisions, not bytes (§17.3). */
    val commands: CommandSender by lazy {
        CommandSender(database.commands(), accountFor = { accounts.current }) { sendingClient() }
    }

    /** What this phone remembers between connections (§17.1). */
    val cache: NoteCache by lazy {
        NoteCache(
            database.cache(),
            readable = { accounts.book.value.mayReadCache(deviceId()) },
            visible = {
                accounts.book.value.takeIf { it.current != null }?.spaces?.map { it.id }?.toSet()
            },
        )
    }

    val recordings: FinishedRecordings by lazy {
        FinishedRecordings(database.outbox(), { accounts.book.value.accounts[it]?.spaces }, ::audioDuration)
    }

    /** The one microphone. Outlives the recording service, so a slow close is never cut off. */
    val capture: CaptureSession by lazy {
        CaptureSession(
            recordings,
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            Dispatchers.IO,
            Executors.newSingleThreadExecutor().asCoroutineDispatcher(),
            SystemClock::elapsedRealtime,
            onFiled = {
                savedRecording.value = it.nameWithoutExtension
                UploadWorker.enqueue(this)
            },
        )
    }

    private fun audioDuration(file: File): Long? {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(file.absolutePath)
            reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }
        } catch (error: RuntimeException) {
            null
        } finally {
            reader.release()
        }
    }

    /** Tell the watch which mark to put on its notes; an empty one withdraws it. */
    private suspend fun publishOwnerTag(tag: String?) {
        val item = PutDataMapRequest.create(WatchLink.PATH_OWNER_TAG)
        item.dataMap.putString(WatchLink.KEY_OWNER_TAG, tag.orEmpty())
        // A phone without Wear support has no watch to tell.
        runCatching { Wearable.getDataClient(this).putDataItem(item.asPutDataRequest().setUrgent()).await() }
    }

    /** Where notes from the watch land first (ADR 0017); see [WatchHandoff]. */
    val watchInbox: WatchInbox by lazy { WatchInbox(File(filesDir, "watch-inbox")).also { it.sweep() } }

    /**
     * Moves notes received from the watch into the outbox, the same one phone recordings use.
     * They go to the account whose mark the watch stored with them; without a known mark they
     * wait in the inbox for a person to claim them.
     */
    val watchHandoff: WatchHandoff by lazy {
        WatchHandoff(
            watchInbox,
            File(filesDir, "recordings"),
            database.outbox(),
            target = { accounts.watchTarget(it) },
            byNobody = { accounts.watchNoteUnowned(it) },
        )
    }

    private val notices by lazy { getSharedPreferences("robbie.notices", MODE_PRIVATE) }

    /** Set after a recording was cut off by the app being stopped; kept until acknowledged. */
    val interrupted by lazy { MutableStateFlow(notices.getString("interrupted", null)) }

    private fun noteInterrupted(kept: Boolean) {
        val words = if (kept) {
            "A recording was interrupted. What was captured up to then is kept."
        } else {
            "A recording was interrupted and could not be kept."
        }
        notices.edit().putString("interrupted", words).apply()
        interrupted.value = words
    }

    fun acknowledgeInterrupted() {
        notices.edit().remove("interrupted").apply()
        interrupted.value = null
    }

    override fun onCreate() {
        super.onCreate()
        // Channels are declared once and are cheap; doing it here means a notification posted
        // by a background worker never races the first launch of the interface.
        notifier.ensureChannels()
        // Read now, before anything can unpair: it records which pairing predates the book.
        accounts
        scope.launch {
            accounts.book.map { it.watchTag }.distinctUntilChanged().collect { tag ->
                publishOwnerTag(tag.takeIf { credentials.load() != null })
            }
        }
        // Recordings closed by a process that died before writing their row.
        scope.launch {
            val filed = recordings.recover(File(filesDir, "recordings")) { kept -> noteInterrupted(kept) }
            if (filed > 0) UploadWorker.enqueue(this@RobbieApp)
        }
    }
}
