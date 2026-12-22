package org.positronicbrain.robbie.core

import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Where things this phone captures go, and whose they are.
 *
 * A person has one private space (`personal`) and may belong to shared ones. Two rules hold
 * everywhere: a capture names its destination when it is made and keeps it, and nothing that
 * belongs to one account is shown or sent under another.
 */

/** Only these roles may write. An unknown role is treated as read-only. */
private val WRITING_ROLES = setOf("owner", "editor", "contributor")

val Space.isWritable: Boolean get() = role in WRITING_ROLES

val Space.isPersonal: Boolean get() = kind == "personal"

/** What people read: a shared space is an organization under its own name, one's own is Personal. */
val Space.label: String get() = if (isPersonal) "Personal" else name

/** Stored as the graph's choice when the person looks at every organization at once. */
const val GRAPH_ALL = "all"

/** Personal first, then the organizations from the oldest: the order of selectors and colours. */
fun List<Space>.inDisplayOrder(): List<Space> = sortedWith(
    compareBy<Space> { !it.isPersonal }
        .thenBy { space -> space.createdAt?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: Instant.MAX }
        .thenBy { it.id },
)

/**
 * Which of [palette] colours an organization has, the same in every client. Null for Personal,
 * which is neutral, and for a space that is not in the list.
 */
fun List<Space>.colourIndex(spaceId: String, palette: Int): Int? {
    val at = inDisplayOrder().filterNot { it.isPersonal }.indexOfFirst { it.id == spaceId }
    return if (at < 0 || palette <= 0) null else at % palette
}

/**
 * The space the graph shows, or null for all of them. [stored] is what was looked at last on this
 * device; without it, or when it can no longer be seen, Personal.
 */
fun graphChoice(spaces: List<Space>, stored: String?): String? {
    if (stored == GRAPH_ALL && spaces.size > 1) return null
    val ordered = spaces.inDisplayOrder()
    return (ordered.firstOrNull { it.id == stored } ?: ordered.firstOrNull())?.id
}

fun List<Space>.writable(): List<Space> = filter { it.isWritable }

/**
 * The private space if it can be written, else the only space that can. Null when none can, or
 * when there are several shared ones and nothing says which: then the person chooses.
 */
fun defaultDestination(spaces: List<Space>): Space? =
    spaces.writable().let { open -> open.firstOrNull { it.isPersonal } ?: open.singleOrNull() }

/** The person's choice while it is still writable, else [defaultDestination]. */
fun destinationFor(spaces: List<Space>, chosen: String?): Space? =
    spaces.writable().firstOrNull { it.id == chosen } ?: defaultDestination(spaces)

/**
 * The organization a new mission goes to: the one [chosen] on its form; else the one the lists
 * are narrowed to ([filter]); else, or where that one cannot be written, the [recording]
 * destination. A mission is typed in front of the person with its organization shown, so the
 * filter may pick it. A recording never follows the filter: a forgotten one must not share it.
 */
fun missionOrganization(spaces: List<Space>, chosen: String?, filter: String?, recording: String?): Space? =
    spaces.writable().let { open -> open.firstOrNull { it.id == chosen } ?: open.firstOrNull { it.id == filter } }
        ?: destinationFor(spaces, recording)

/**
 * The destination is named whenever there is something to pick between, and whenever the only
 * place a capture can go is one other people read.
 */
fun offersDestinationChoice(spaces: List<Space>): Boolean =
    spaces.writable().let { open -> open.size >= 2 || open.singleOrNull()?.isPersonal == false }

/** Space labels and the view filter appear once a second space exists, readable ones included. */
fun showsSpaces(spaces: List<Space>): Boolean = spaces.size >= 2

/** Whether a row in [spaceId] is shown under [filter]; null is "All". */
fun inView(spaceId: String?, filter: String?): Boolean = filter == null || spaceId == filter

/** The graph narrowed to one space: its points, and the lines between two of them. */
fun BeliefGraph.inSpaces(keep: (String) -> Boolean): BeliefGraph {
    val kept = nodes.filter { keep(it.spaceId) }
    val ids = kept.map { it.id }.toSet()
    return copy(nodes = kept, edges = edges.filter { it.source in ids && it.target in ids })
}

/**
 * Who a capture belongs to and where it goes, fixed at the moment it starts.
 *
 * An empty [spaceId] means "not decided": the item is kept on the phone and not sent until the
 * person says where. [accountId] is `device:<id>` while the pairing has not yet been told who it
 * belongs to.
 */
data class CaptureTarget(val accountId: String?, val spaceId: String, val missionId: String? = null)

private const val DEVICE_OWNER = "device:"

/** The owner of a row made by a pairing that has not heard from the server yet. */
fun deviceOwner(deviceId: String): String = DEVICE_OWNER + deviceId

/** True for a row whose owner is a pairing and not (yet) an account. */
fun isUnresolvedOwner(owner: String?): Boolean = owner == null || owner.startsWith(DEVICE_OWNER)

@Serializable
data class AccountData(
    val spaces: List<Space> = emptyList(),
    /** The destination the person picked; null means the default. */
    val destination: String? = null,
    /** The space the lists are narrowed to; null means all of them. */
    val viewFilter: String? = null,
    /** What the graph showed last: a space id, [GRAPH_ALL], or null before the first choice. */
    val graphSpace: String? = null,
)

@Serializable
data class AccountBook(
    /** The signed-in account, null while unpaired or not yet asked. */
    val current: String? = null,
    /**
     * The opaque mark the watch stores with a note: random, one per pairing, null while nobody
     * is signed in. It carries no name and no id.
     */
    val watchTag: String? = null,
    /** Every mark this phone has handed out, to the account it stood for. */
    val watchTags: Map<String, String> = emptyMap(),
    val accounts: Map<String, AccountData> = emptyMap(),
    /**
     * The device id of the pairing that was live when this phone was upgraded. Rows written
     * before owners were recorded (null) belong to it. Null when the phone was not paired then,
     * and those rows can be proven to be nobody's.
     */
    val legacyDevice: String? = null,
    /** What the old build cached is still that pairing's to read. Ends at the first unpair. */
    val legacyCache: Boolean = false,
    /** Whose content the cache holds. */
    val cacheOwner: String? = null,
    /** Moves whenever who is signed in, or what they can see, changes. */
    val version: Long = 0,
) {
    val data: AccountData get() = current?.let { accounts[it] } ?: AccountData()
    val spaces: List<Space> get() = data.spaces
    val destination: Space? get() = destinationFor(data.spaces, data.destination)
    val viewFilter: String? get() = data.viewFilter?.takeIf { f -> data.spaces.any { it.id == f } }

    /** Whether cached content may be shown to the pairing [deviceId]: only to its owner. */
    fun mayReadCache(deviceId: String?): Boolean = when {
        deviceId == null -> false
        current != null -> cacheOwner == current
        else -> legacyCache && deviceId == legacyDevice
    }

    private fun deviceBehind(owner: String?): String? =
        if (owner == null) legacyDevice else owner.removePrefix(DEVICE_OWNER)

    /** Whether a queued row is this person's to see. */
    fun showsRow(owner: String?, deviceId: String?): Boolean = when {
        deviceId == null -> false
        current != null -> owner == current
        else -> isUnresolvedOwner(owner) && deviceBehind(owner) == deviceId
    }

    /** A row from a pairing that cannot be matched to whoever is here: counted, never shown. */
    fun isUnclaimed(owner: String?, deviceId: String?): Boolean =
        isUnresolvedOwner(owner) && !showsRow(owner, deviceId)

    /** The pairings, other than [deviceId], whose owner would have to be proven. */
    fun unprovenDevices(owners: List<String?>, deviceId: String?): Set<String> =
        owners.filter(::isUnresolvedOwner).mapNotNull(::deviceBehind).toSet() - setOfNotNull(deviceId)

    fun provenOwner(owner: String?, devices: Set<String>): Boolean =
        isUnresolvedOwner(owner) && deviceBehind(owner) in devices
}

/**
 * The account book, persisted as one string so it can be backed by preferences on a phone and by
 * a variable in a test. No credential is in it: ids, space names, and two choices per account.
 */
class AccountStore(
    read: () -> String?,
    /** Must be durable when it returns: what may be shown depends on it after a crash. */
    private val write: (String) -> Unit,
    /** Asked once, when there is no book yet: the device id of a pairing that predates it. */
    pairedBeforeFirstRun: () -> String?,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _book: MutableStateFlow<AccountBook>

    init {
        val stored = read()?.let { runCatching { json.decodeFromString(AccountBook.serializer(), it) }.getOrNull() }
        _book = MutableStateFlow(
            stored ?: pairedBeforeFirstRun().let { AccountBook(legacyDevice = it, legacyCache = it != null) },
        )
        if (stored == null) write(json.encodeToString(AccountBook.serializer(), _book.value))
    }

    /** In memory only: no request outlives the process that started it. */
    private var syncsBegun = 0L
    private var syncApplied = 0L

    /** Taken before asking `/v1/me`, so that a slow answer cannot undo a newer one. */
    @Synchronized
    fun beginSync(): Long = ++syncsBegun

    /** True when an answer to a request begun at [sync] is older than one already applied. */
    @Synchronized
    fun isSuperseded(sync: Long): Boolean = sync < syncApplied

    val book: StateFlow<AccountBook> = _book.asStateFlow()
    val current: String? get() = _book.value.current
    val version: Long get() = _book.value.version

    private fun put(next: AccountBook) {
        write(json.encodeToString(AccountBook.serializer(), next))
        _book.value = next
    }

    /**
     * Record what `/v1/me` said. Returns null, changing nothing, when [stillCurrent] says the
     * pairing that asked has ended or a request begun after [sync] has already been applied;
     * otherwise the ids this account could read before and cannot now.
     */
    @Synchronized
    fun signIn(
        accountId: String,
        spaces: List<Space>,
        sync: Long = beginSync(),
        stillCurrent: () -> Boolean = { true },
    ): Set<String>? {
        if (!stillCurrent() || isSuperseded(sync)) return null
        syncApplied = sync
        val book = _book.value
        val before = book.accounts[accountId] ?: AccountData()
        val tag = book.watchTag?.takeIf { book.current == accountId } ?: UUID.randomUUID().toString()
        val writable = spaces.writable().map { it.id }.toSet()
        val changed = accountId != book.current || spaces != before.spaces
        put(
            book.copy(
                current = accountId,
                watchTag = tag,
                watchTags = book.watchTags + (tag to accountId),
                cacheOwner = accountId,
                version = if (changed) book.version + 1 else book.version,
                accounts = book.accounts + (
                    accountId to AccountData(
                        spaces = spaces,
                        // Forgotten, not merely skipped: access that comes back later must not
                        // silently move captures to a shared space again.
                        destination = before.destination?.takeIf { it in writable },
                        viewFilter = before.viewFilter?.takeIf { f -> spaces.any { it.id == f } },
                        graphSpace = before.graphSpace?.takeIf { g -> g == GRAPH_ALL || spaces.any { it.id == g } },
                    )
                    ),
            ),
        )
        return before.spaces.map { it.id }.toSet() - spaces.map { it.id }.toSet()
    }

    @Synchronized
    fun signOut() {
        val book = _book.value
        put(book.copy(current = null, watchTag = null, legacyCache = false, version = book.version + 1))
    }

    /** The cache has been emptied: it is nobody's. */
    @Synchronized
    fun forgetCache() = put(_book.value.copy(cacheOwner = null, legacyCache = false))

    @Synchronized
    fun chooseDestination(spaceId: String) = update { data ->
        if (data.spaces.writable().any { it.id == spaceId }) data.copy(destination = spaceId) else data
    }

    @Synchronized
    fun chooseViewFilter(spaceId: String?) = update { it.copy(viewFilter = spaceId) }

    /** Null is all of them. */
    @Synchronized
    fun chooseGraphSpace(spaceId: String?) = update { it.copy(graphSpace = spaceId ?: GRAPH_ALL) }

    private fun update(change: (AccountData) -> AccountData) {
        val book = _book.value
        val id = book.current ?: return
        put(book.copy(accounts = book.accounts + (id to change(book.data))))
    }

    /**
     * The target of a capture starting now on the pairing [deviceId]. Null when nothing here may
     * be written; an empty space when the person has to choose.
     */
    fun captureTarget(deviceId: String?): CaptureTarget? {
        val book = _book.value
        val account = book.current ?: return deviceId?.let { CaptureTarget(deviceOwner(it), "") }
        if (book.spaces.writable().isEmpty()) return null
        return CaptureTarget(account, book.destination?.id.orEmpty())
    }

    /**
     * The target of something whose form names its organization, which is not the recording
     * destination. Null when this account cannot write there. With none named, the person
     * chooses before it is sent.
     */
    fun organizationTarget(spaceId: String?, deviceId: String?): CaptureTarget? {
        if (spaceId == null) return captureTarget(deviceId)?.copy(spaceId = "")
        val book = _book.value
        val account = book.current ?: return null
        if (book.spaces.writable().none { it.id == spaceId }) return null
        return CaptureTarget(account, spaceId)
    }

    /** For a capture made from a mission: its own space, or nowhere. Never the picker's. */
    fun missionTarget(missionId: String, spaceId: String): CaptureTarget? {
        val book = _book.value
        val account = book.current ?: return null
        if (book.spaces.writable().none { it.id == spaceId }) return null
        return CaptureTarget(account, spaceId, missionId)
    }

    /**
     * Where something captured without a destination on screen goes: the private space, or
     * nowhere yet. A shared space is never picked for the person.
     */
    private fun undecidedTargetOf(accountId: String): CaptureTarget = CaptureTarget(
        accountId,
        _book.value.accounts[accountId]?.spaces.orEmpty().writable().firstOrNull { it.isPersonal }?.id.orEmpty(),
    )

    /**
     * Where a note from the watch goes, by the mark stored with it: to the account it stands for,
     * whatever the phone's picker says. Null while nobody is signed in, or when the mark is
     * missing or unknown: then only a person can say whose it is ([watchNoteUnowned]).
     */
    fun watchTarget(ownerTag: String?): CaptureTarget? {
        val book = _book.value
        if (book.current == null) return null
        return book.watchTags[ownerTag]?.let(::undecidedTargetOf)
    }

    fun watchNoteUnowned(ownerTag: String?): Boolean =
        _book.value.let { it.current != null && it.watchTags[ownerTag] == null }

    /** The target for a note the signed-in person says is theirs. */
    fun claimTarget(): CaptureTarget? = current?.let(::undecidedTargetOf)
}

/**
 * An unsent item from an earlier pairing that cannot be proven to be anyone's. When and what
 * kind, never its content or title. [command] is null for a recording; [claimable] is false when
 * it was meant for a space the signed-in person cannot write.
 */
data class Stray(val id: String, val command: String?, val atEpochMs: Long, val claimable: Boolean)

/**
 * Bring what this phone holds into line with what the account may see now.
 *
 * Run after every `/v1/me` that answers. Content of a space that is gone leaves the phone; work
 * still queued for a space that cannot be written is marked refused, with the reason, where the
 * person will see it. Nothing is ever moved to another space.
 */
class AccountSync(
    private val accounts: AccountStore,
    private val outbox: OutboxDao,
    private val commands: CommandDao,
    private val cache: NoteCache,
) {
    /** One answer at a time: an older one must not finish writing after a newer one. */
    private val applying = Mutex()

    /**
     * Spaces lost since the last time, or null when the answer arrived too late to use.
     * [ownedDevices] are this account's earlier devices as the server lists them, which is what
     * proves that rows from an earlier pairing are theirs; see [needsDeviceProof].
     */
    suspend fun apply(
        me: MeResponse,
        ownedDevices: Set<String> = emptySet(),
        sync: Long = accounts.beginSync(),
        stillCurrent: () -> Boolean = { true },
    ): Set<String>? = applying.withLock {
        if (!stillCurrent() || accounts.isSuperseded(sync)) return null
        val account = me.user.id
        val owner = accounts.book.value.cacheOwner
        if (owner != null && owner != account) cache.clear()
        val known = accounts.book.value.accounts[account]?.spaces.orEmpty()
        val lost = accounts.signIn(account, me.spaces, sync, stillCurrent) ?: return null

        val book = accounts.book.value
        val readable = me.spaces.map { it.id }.toSet()
        val writable = me.spaces.writable().map { it.id }.toSet()
        val personal = me.spaces.firstOrNull { it.isPersonal }?.id
        // What was never given a destination goes to the private space or waits for a choice.
        val fallback = personal?.takeIf { it in writable }
        val names = (known + me.spaces).associate { it.id to it.label }
        val proven = ownedDevices + setOfNotNull(me.deviceId)

        // The same pairing, or a device the server says is this person's; a private space has
        // only one person who could have written for it.
        fun claims(rowOwner: String?, spaceId: String) =
            book.provenOwner(rowOwner, proven) || (isUnresolvedOwner(rowOwner) && spaceId == personal)

        fun refusal(spaceId: String): String = when {
            spaceId in readable -> "Not sent: you can now only read ${names[spaceId]}."
            spaceId.isEmpty() -> "Not sent: there is nowhere you can save to."
            else -> "Not sent: you no longer have access to ${names[spaceId] ?: "the organization it was for"}."
        }

        // An empty space waits for a choice, unless there is nowhere it could be sent at all.
        fun unsendable(spaceId: String) = if (spaceId.isEmpty()) writable.isEmpty() else spaceId !in writable

        for (note in outbox.all()) {
            var space = note.spaceId
            if (claims(note.accountId, space)) {
                outbox.claim(note.id, account)
                if (space.isEmpty() && fallback != null) {
                    outbox.setSpace(note.id, fallback)
                    space = fallback
                }
            } else if (note.accountId != account) {
                continue
            }
            when (note.state) {
                OutboxNote.STATE_PENDING, OutboxNote.STATE_SENDING ->
                    if (unsendable(space)) {
                        outbox.markFailure(note.id, OutboxNote.STATE_REFUSED, refusal(space))
                    }
                OutboxNote.STATE_SENT -> if (space !in readable) outbox.clearTitle(note.id)
            }
        }

        for (command in commands.all()) {
            var space = command.spaceId
            if (claims(command.accountId, space)) {
                commands.claim(command.clientCommandId, account)
                if (space.isEmpty() && fallback != null) {
                    commands.setSpace(command.clientCommandId, fallback)
                    space = fallback
                }
            } else if (command.accountId != account) {
                continue
            }
            when (command.state) {
                PendingCommand.STATE_PENDING ->
                    if (unsendable(space)) commands.markRefused(command.clientCommandId, refusal(space))
                // A sent command still holds its text; it goes with the space.
                PendingCommand.STATE_SENT -> if (space !in readable) commands.delete(command.clientCommandId)
            }
        }

        cache.keepOnly(readable)
        lost
    }

    /** What [deviceId] holds that nobody can be proven to own, oldest first. */
    fun strays(notes: List<OutboxNote>, queued: List<PendingCommand>, deviceId: String?): List<Stray> {
        val book = accounts.book.value
        if (book.current == null || deviceId == null) return emptyList()
        fun claimable(spaceId: String) = spaceId.isEmpty() || mayChoose(spaceId)
        val recordings = notes
            .filter { it.state != OutboxNote.STATE_SENT && book.isUnclaimed(it.accountId, deviceId) }
            .map { Stray(it.id, null, it.recordedAtEpochMs, claimable(it.spaceId)) }
        val decisions = queued
            .filter { it.state != PendingCommand.STATE_SENT && book.isUnclaimed(it.accountId, deviceId) }
            .map { Stray(it.clientCommandId, it.commandType, it.issuedAtEpochMs, claimable(it.spaceId)) }
        return (recordings + decisions).sortedBy { it.atEpochMs }
    }

    /** "This is mine", said by the person. Never called on its own. */
    suspend fun claimStray(id: String, deviceId: String?): Boolean {
        val account = accounts.current ?: return false
        val notes = outbox.all()
        val queued = commands.all()
        val stray = strays(notes, queued, deviceId).firstOrNull { it.id == id && it.claimable } ?: return false
        val personal = accounts.claimTarget()?.spaceId.orEmpty()
        if (stray.command == null) {
            outbox.claim(id, account)
            if (personal.isNotEmpty() && notes.first { it.id == id }.spaceId.isEmpty()) outbox.setSpace(id, personal)
        } else {
            commands.claim(id, account)
            if (personal.isNotEmpty() && queued.first { it.clientCommandId == id }.spaceId.isEmpty()) {
                commands.setSpace(id, personal)
            }
        }
        return true
    }

    /** Delete a stray and its audio. */
    suspend fun discardStray(id: String, deviceId: String?): Boolean {
        val notes = outbox.all()
        val stray = strays(notes, commands.all(), deviceId).firstOrNull { it.id == id } ?: return false
        if (stray.command == null) {
            File(notes.first { it.id == id }.filePath).delete()
            outbox.delete(id)
        } else {
            commands.delete(id)
        }
        return true
    }

    /** Whether the device list is worth asking for: rows exist from a pairing other than this. */
    suspend fun needsDeviceProof(me: MeResponse): Boolean =
        accounts.book.value.unprovenDevices(
            outbox.all().map { it.accountId } + commands.all().map { it.accountId },
            me.deviceId,
        ).isNotEmpty()

    private fun mayChoose(spaceId: String): Boolean =
        accounts.book.value.spaces.writable().any { it.id == spaceId }

    /** File a recording that was waiting for a destination. Only its owner, only once. */
    suspend fun chooseForRecording(id: String, spaceId: String): Boolean {
        if (!mayChoose(spaceId)) return false
        val row = outbox.all().firstOrNull {
            it.id == id && it.spaceId.isEmpty() && it.accountId == accounts.current &&
                it.state == OutboxNote.STATE_PENDING
        } ?: return false
        outbox.setSpace(row.id, spaceId)
        return true
    }

    /** The same, for a typed note or a mission. */
    suspend fun chooseForCommand(id: String, spaceId: String): Boolean {
        if (!mayChoose(spaceId)) return false
        val row = commands.all().firstOrNull {
            it.clientCommandId == id && it.spaceId.isEmpty() && it.accountId == accounts.current &&
                it.state == PendingCommand.STATE_PENDING
        } ?: return false
        commands.setSpace(row.clientCommandId, spaceId)
        return true
    }
}
