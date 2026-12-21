package org.positronicbrain.robbie.phone

import android.app.Application
import androidx.room.Room
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.positronicbrain.robbie.core.BrainClient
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
import org.positronicbrain.robbie.wearlink.WatchInbox
import java.io.File

/**
 * What the app owns for its whole life.
 *
 * Hand-wired rather than injected. The graph is eight objects and one of them is a database;
 * a dependency-injection framework here would be more machinery than the thing it wires.
 */
class RobbieApp : Application() {

    private val pairingGeneration = AtomicLong()
    private val pairingPostLock = Any()
    private val cacheMutex = Mutex()

    val pairing: Long get() = pairingGeneration.get()

    /** Synchronous so in-flight work sees unpairing before the cache clear is scheduled. */
    fun invalidatePairing() {
        synchronized(pairingPostLock) { pairingGeneration.incrementAndGet() }
    }

    suspend fun cacheIfCurrent(started: Long, write: suspend () -> Unit) {
        cacheMutex.withLock { if (started == pairing) write() }
    }

    suspend fun clearPairingCache() {
        cacheMutex.withLock { cache.clear() }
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
    fun client(): BrainClient? = credentials.load()?.let { session ->
        BrainClient(
            baseUrl = session.baseUrl,
            organizationId = session.organizationId,
            accessToken = { force -> deviceAuth.token(force) },
        )
    }

    val uploader: Uploader by lazy { Uploader(database.outbox()) { client() } }

    /** The other half of the outbox: decisions, not bytes (§17.3). */
    val commands: CommandSender by lazy { CommandSender(database.commands()) { client() } }

    /** What this phone remembers between connections (§17.1). */
    val cache: NoteCache by lazy { NoteCache(database.cache()) }

    /** Where notes from the watch land first (ADR 0017); see [WatchHandoff]. */
    val watchInbox: WatchInbox by lazy { WatchInbox(File(filesDir, "watch-inbox")).also { it.sweep() } }

    /**
     * Moves notes received from the watch into the outbox, the same one phone recordings use.
     * The space is the one `/v1/me` or the last cached note names; null until the phone has
     * been paired and has seen one, in which case the notes simply wait in the inbox.
     */
    val watchHandoff: WatchHandoff by lazy {
        WatchHandoff(watchInbox, File(filesDir, "recordings"), database.outbox()) {
            cache.notes().firstOrNull()?.spaceId
                ?: runCatching { client()?.me()?.spaces?.firstOrNull()?.id }.getOrNull()
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Channels are declared once and are cheap; doing it here means a notification posted
        // by a background worker never races the first launch of the interface.
        notifier.ensureChannels()
    }
}
