package org.positronicbrain.robbie.core

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.positronicbrain.robbie.wearlink.WatchInbox
import org.positronicbrain.robbie.wearlink.WatchNoteHeader
import org.positronicbrain.robbie.wearlink.sha256Hex

/** Destinations, lost access and a phone that changes hands. */
class SpacesTest {
    @get:Rule val folder = TemporaryFolder()

    private val inesOwn = Space("ines-private", "Ines", "personal", "owner")
    private val luciaOwn = Space("lucia-private", "Lucia", "personal", "owner")
    private val porto = Space("porto", "Porto", "project", "editor")
    private val meridian = Space("meridian", "Meridian", "home", "reader")

    private var stored: String? = null
    /** [upgradedFrom] is the device id of a pairing older than the account book. */
    private fun store(upgradedFrom: String? = null) =
        AccountStore({ stored }, { stored = it }, { upgradedFrom })

    private val outbox = MemoryOutbox()
    private val commands = MemoryCommands()
    private val cache = MemoryCache()
    private fun sync(accounts: AccountStore) = AccountSync(accounts, outbox, commands, NoteCache(cache))

    private val team = Space("halcyon", "Halcyon", "team", "editor")

    private fun me(user: String, vararg spaces: Space) =
        MeResponse(user = User(user, user), deviceId = "device-1", spaces = spaces.toList())

    private fun recording(
        id: String,
        space: String,
        account: String?,
        state: String = OutboxNote.STATE_PENDING,
    ) = OutboxNote(
        id = id, filePath = "/nowhere/$id", mediaType = "audio/ogg", byteSize = 1,
        contentHash = "h", durationMs = 1, spaceId = space, title = "title of $id",
        diarize = false, recordedAtEpochMs = 1, state = state, accountId = account,
    )

    private fun typed(space: String, account: String?) =
        textCaptureCommand(space, "a thought", null).copy(accountId = account)

    // --- The destination ----------------------------------------------------------------------

    @Test
    fun `the private space is the default even when it is listed last`() {
        assertEquals(inesOwn, defaultDestination(listOf(porto, inesOwn)))
        assertEquals(porto, defaultDestination(listOf(meridian, porto)))
        assertNull(defaultDestination(listOf(meridian)))
    }

    @Test
    fun `a read-only space is never offered and one writable space needs no picker`() {
        assertEquals(porto, destinationFor(listOf(meridian, porto), "meridian"))
        assertFalse(offersDestinationChoice(listOf(inesOwn, meridian)))
        // The only place to write is shared: it is used, and named.
        assertTrue(offersDestinationChoice(listOf(porto, meridian)))
        assertTrue(offersDestinationChoice(listOf(inesOwn, porto)))
        assertTrue(showsSpaces(listOf(inesOwn, meridian)))
        assertFalse(showsSpaces(listOf(inesOwn)))
    }

    @Test
    fun `the choice is remembered per account across restarts`() {
        store().apply {
            signIn("ines", listOf(inesOwn, porto))
            chooseDestination("porto")
            chooseViewFilter("ines-private")
            signOut()
            signIn("lucia", listOf(luciaOwn, porto))
            assertEquals(luciaOwn, book.value.destination)
            assertNull(book.value.viewFilter)
            signOut()
        }
        val restarted = store()
        restarted.signIn("ines", listOf(inesOwn, porto))
        assertEquals(porto, restarted.book.value.destination)
        // Looking at one space does not move where captures go.
        assertEquals("ines-private", restarted.book.value.viewFilter)
        assertEquals(CaptureTarget("ines", "porto"), restarted.captureTarget("device-1"))
    }

    @Test
    fun `a choice that turns read-only falls back and does not come back by itself`() {
        val accounts = store()
        accounts.signIn("ines", listOf(inesOwn, porto))
        accounts.chooseDestination("porto")
        accounts.signIn("ines", listOf(inesOwn, porto.copy(role = "reader")))
        assertEquals(inesOwn, accounts.book.value.destination)
        accounts.signIn("ines", listOf(inesOwn, porto))
        assertEquals(inesOwn, accounts.book.value.destination)
    }

    // --- Fixed when captured ------------------------------------------------------------------

    @Test
    fun `changing the picker after recording starts does not move the recording`() {
        val accounts = store()
        accounts.signIn("ines", listOf(inesOwn, porto))
        accounts.chooseDestination("porto")
        val atStart = accounts.captureTarget("device-1")
        accounts.chooseDestination("ines-private")
        assertEquals(CaptureTarget("ines", "porto"), atStart)
    }

    @Test
    fun `an upgraded phone that has not synced yet files into the private space, not a shared one`() = runTest {
        val accounts = store(upgradedFrom = "device-1")
        val target = accounts.captureTarget("device-1")!!
        assertEquals(CaptureTarget("device:device-1", ""), target)
        outbox.insert(recording("offline", target.spaceId, target.accountId))
        outbox.insert(recording("old", "porto", null))

        // Unsendable until the server says who this is.
        assertEquals(0, Uploader(outbox, { "ines" }) { NeverUploads }.drain().sent)

        sync(accounts).apply(me("ines", porto, inesOwn))

        assertEquals("ines-private", outbox.row("offline").spaceId)
        assertEquals("ines", outbox.row("offline").accountId)
        assertEquals("porto", outbox.row("old").spaceId)
        assertEquals("ines", outbox.row("old").accountId)
    }

    @Test
    fun `watch notes go to the private space whatever the picker says, never to a shared one`() = runTest {
        val accounts = store()
        accounts.signIn("ines", listOf(porto, inesOwn))
        accounts.chooseDestination("porto")
        assertEquals(CaptureTarget("ines", "ines-private"), accounts.watchTarget(accounts.book.value.watchTag))

        val shared = store().apply { signIn("lucia", listOf(meridian, porto)) }
        // A new capture on the phone shows its destination, so the only writable space is used.
        assertEquals(CaptureTarget("lucia", "porto"), shared.captureTarget("device-1"))
        // A watch note showed none: a shared space is for the person to choose.
        assertEquals(CaptureTarget("lucia", ""), shared.watchTarget(shared.book.value.watchTag))
        assertEquals(CaptureTarget("lucia", ""), shared.claimTarget())
    }

    // --- Losing access ------------------------------------------------------------------------

    @Test
    fun `losing a space removes its cached content and refuses what was queued for it`() = runTest {
        val accounts = store()
        sync(accounts).apply(me("ines", inesOwn, porto))
        cache.notes += CachedNote("n1", "porto", "{}", 1, 1)
        cache.notes += CachedNote("n2", "ines-private", "{}", 1, 1)
        cache.transcripts["n1"] = CachedTranscript("n1", "[]", 1)
        cache.missions += CachedMission("m1", "Porto lease", "active", "porto")
        cache.missions += CachedMission("m2", "Mine", "active", "ines-private")
        NoteCache(cache).putNotifications(
            listOf(notification("a", "porto"), notification("b", "ines-private"), notification("c", null)),
        )
        outbox.insert(recording("queued", "porto", "ines"))
        outbox.insert(recording("sent", "porto", "ines", OutboxNote.STATE_SENT))
        commands.insert(typed("porto", "ines"))
        commands.insert(typed("porto", "ines").copy(clientCommandId = "done", state = PendingCommand.STATE_SENT))

        val lost = sync(accounts).apply(me("ines", inesOwn))

        assertEquals(setOf("porto"), lost)
        assertEquals(listOf("n2"), cache.notes.map { it.id })
        assertTrue(cache.transcripts.isEmpty())
        assertEquals(listOf("m2"), cache.missions.map { it.id })
        assertEquals(setOf("b", "c"), cache.notifications.keys)
        val refused = outbox.row("queued")
        assertEquals(OutboxNote.STATE_REFUSED, refused.state)
        assertEquals("porto", refused.spaceId)
        assertEquals("Not sent: you no longer have access to Porto.", refused.lastError)
        assertNull(outbox.row("sent").title)
        val command = commands.rows.single()
        assertEquals(PendingCommand.STATE_REFUSED, command.state)
        assertEquals("porto", command.spaceId)
    }

    @Test
    fun `becoming a reader refuses what was queued and says so`() = runTest {
        val accounts = store()
        sync(accounts).apply(me("ines", inesOwn, porto))
        outbox.insert(recording("queued", "porto", "ines"))

        sync(accounts).apply(me("ines", inesOwn, porto.copy(role = "reader")))

        assertEquals("Not sent: you can now only read Porto.", outbox.row("queued").lastError)
    }

    // --- A different person -------------------------------------------------------------------

    @Test
    fun `another account neither sends nor claims the previous one's queue`() = runTest {
        val accounts = store(upgradedFrom = "device-1")
        sync(accounts).apply(me("ines", inesOwn, porto))
        outbox.insert(recording("ines-note", "porto", "ines"))
        commands.insert(typed("porto", "ines"))
        accounts.signOut()

        sync(accounts).apply(me("lucia", luciaOwn, porto))
        val uploads = Uploader(outbox, { accounts.current }) { NeverUploads }
        val decisions = CommandSender(commands, { accounts.current }) { NeverSends }

        assertEquals(Uploader.Result(0, 0, 0), uploads.drain())
        assertEquals(CommandSender.Result(), decisions.drain())
        assertEquals("ines", outbox.row("ines-note").accountId)
        assertEquals(OutboxNote.STATE_PENDING, outbox.row("ines-note").state)
        assertEquals(PendingCommand.STATE_PENDING, commands.rows.single().state)
    }

    @Test
    fun `rows with no owner are not handed to someone who pairs afresh`() = runTest {
        val accounts = store(upgradedFrom = "device-1")
        accounts.signOut()
        outbox.insert(recording("orphan", "porto", null))
        outbox.insert(recording("orphan-blank", "", null))

        sync(accounts).apply(me("lucia", luciaOwn, porto).copy(deviceId = "lucia-device"))

        assertNull(outbox.row("orphan").accountId)
        assertNull(outbox.row("orphan-blank").accountId)
    }

    @Test
    fun `an answer that arrives after unpairing changes nothing`() = runTest {
        val accounts = store()
        cache.notes += CachedNote("n1", "porto", "{}", 1, 1)

        assertNull(sync(accounts).apply(me("ines", inesOwn), stillCurrent = { false }))

        assertNull(accounts.current)
        assertEquals(1, cache.notes.size)
    }

    @Test
    fun `a token minted for the previous pairing is neither stored nor used`() = runTest {
        val credentials = object : SessionStore {
            var session: SessionStore.Session? = SessionStore.Session("https://a", "org", "ines-device")
            var saved: SessionStore.Token? = null
            override fun load() = session
            override fun save(session: SessionStore.Session) { this.session = session }
            override fun token() = saved
            override fun saveToken(token: SessionStore.Token) { saved = token }
            override fun clearToken() { saved = null }
            override fun clear() { session = null; saved = null }
        }
        val api = object : DeviceAuthApi {
            override suspend fun enroll(body: EnrollDeviceBody): DeviceSession = throw IOException()
            override suspend fun challenge(body: ChallengeBody) = Challenge(nonce = "n", expiresIn = 60)
            override suspend fun token(body: DeviceTokenBody): DeviceSession {
                // The phone changes hands while the server is answering.
                credentials.session = SessionStore.Session("https://a", "org", "lucia-device")
                return DeviceSession(
                    deviceId = "ines-device", organizationId = "org", accessToken = "ines-token", expiresIn = 3600,
                )
            }
        }
        val key = object : SigningKey {
            override fun ensure() = "public"
            override fun publicKeyBase64() = "public"
            override fun sign(message: ByteArray) = "signature"
            override fun discard() = Unit
        }

        assertNull(DeviceAuth(credentials, key, { api }).token())
        assertNull(credentials.saved)
    }

    // --- Review findings ----------------------------------------------------------------------

    @Test
    fun `with no private space and several shared ones nothing is chosen for the person`() = runTest {
        val accounts = store()
        sync(accounts).apply(me("ines", porto, team))
        assertNull(accounts.book.value.destination)
        val held = accounts.captureTarget("device-1")!!
        assertEquals(CaptureTarget("ines", ""), held)
        assertEquals(CaptureTarget("ines", ""), accounts.watchTarget(accounts.book.value.watchTag))

        outbox.insert(recording("held", held.spaceId, held.accountId))
        commands.insert(typed(held.spaceId, held.accountId))
        assertEquals(Uploader.Result(0, 0, 0), Uploader(outbox, { "ines" }) { NeverUploads }.drain())
        assertEquals(CommandSender.Result(), CommandSender(commands, { "ines" }) { NeverSends }.drain())

        // A later sync leaves it alone, even once only one space is left to write to.
        sync(accounts).apply(me("ines", porto))
        assertEquals("", outbox.row("held").spaceId)
        assertEquals(OutboxNote.STATE_PENDING, outbox.row("held").state)

        assertTrue(sync(accounts).chooseForRecording("held", "porto"))
        assertEquals("porto", outbox.row("held").spaceId)
        assertFalse(sync(accounts).chooseForRecording("held", "porto"))
        assertTrue(sync(accounts).chooseForCommand(commands.rows.single().clientCommandId, "porto"))
        assertEquals("porto", commands.rows.single().spaceId)
    }

    @Test
    fun `old cache is gone before a new credential exists, and reads need the right owner`() = runTest {
        val accounts = store()
        sync(accounts).apply(me("ines", inesOwn))
        cache.notes += CachedNote("n1", "ines-private", "{}", 1, 1)

        val order = mutableListOf<String>()
        val credentials = MemorySession(onSave = { order += "credential" })
        val api = object : DeviceAuthApi {
            override suspend fun enroll(body: EnrollDeviceBody) = session("lucia-device")
            override suspend fun challenge(body: ChallengeBody): Challenge = throw IOException()
            override suspend fun token(body: DeviceTokenBody): DeviceSession = throw IOException()
        }
        DeviceAuth(credentials, Key, { api }).pair("https://a", "code", "Phone") {
            accounts.signOut()
            NoteCache(cache).clear()
            accounts.forgetCache()
            order += "cleared"
        }
        assertEquals(listOf("cleared", "credential"), order)
        assertTrue(cache.notes.isEmpty())

        // Dying right here: paired, nobody signed in, after a restart. Nothing may be read.
        assertFalse(store().book.value.mayReadCache("lucia-device"))
    }

    @Test
    fun `content cached for another account is neither read nor kept`() = runTest {
        val accounts = store()
        sync(accounts).apply(me("ines", inesOwn))
        val note = AudioEvidence(
            id = "n1", spaceId = "ines-private", ingestState = "available", createdAt = "2026-09-03T10:00:00Z",
        )
        var owner: String? = "ines-device"
        val gated = NoteCache(cache, readable = { accounts.book.value.mayReadCache(owner) })
        gated.putNotes(listOf("ines-private"), listOf(note))
        assertEquals(1, gated.notes().size)

        accounts.signOut()
        owner = "lucia-device"
        assertTrue(gated.notes().isEmpty())
        // The clear at pairing never ran; the first sync of the new account does it.
        sync(accounts).apply(me("lucia", luciaOwn))
        assertTrue(cache.notes.isEmpty())
    }

    @Test
    fun `rows from before the upgrade return to the same person after an unpair`() = runTest {
        val accounts = store(upgradedFrom = "old-device")
        outbox.insert(recording("legacy", "porto", null))
        commands.insert(typed("porto", null))
        accounts.signOut() // unpaired before the server was ever asked

        // Someone else: not their device, so kept, unseen and unsent.
        val lucia = me("lucia", luciaOwn, porto).copy(deviceId = "lucia-device")
        assertTrue(sync(accounts).needsDeviceProof(lucia))
        sync(accounts).apply(lucia, ownedDevices = setOf("lucia-device"))
        assertNull(outbox.row("legacy").accountId)
        val book = accounts.book.value
        assertFalse(book.showsRow(null, "lucia-device"))
        assertTrue(book.isUnclaimed(null, "lucia-device"))
        accounts.signOut()

        // The same person, on a new pairing: the server lists the old device as theirs.
        val again = me("ines", inesOwn, porto).copy(deviceId = "new-device")
        sync(accounts).apply(again, ownedDevices = setOf("old-device", "new-device"))
        assertEquals("ines", outbox.row("legacy").accountId)
        assertEquals("porto", outbox.row("legacy").spaceId)
        assertEquals("ines", commands.rows.single().accountId)
    }

    @Test
    fun `an answer asked under an older membership is neither cached nor current`() = runTest {
        val accounts = store()
        var pairing = 1L
        val fence = CacheFence({ pairing }, { accounts.version })
        val visible = { accounts.book.value.spaces.map { it.id }.toSet() }
        val notes = NoteCache(cache, visible = visible)
        sync(accounts).apply(me("ines", inesOwn, porto))
        val asked = accounts.version
        val late = AudioEvidence(
            id = "n1", spaceId = "porto", ingestState = "available", createdAt = "2026-09-03T10:00:00Z",
        )

        sync(accounts).apply(me("ines", inesOwn, porto))
        assertTrue("an unchanged list keeps answers valid", fence.holds(1, asked))

        sync(accounts).apply(me("ines", inesOwn))
        assertFalse(fence.holds(1, asked))
        fence.write(1, asked) { error("must not run") }
        // And a write that reaches the cache anyway cannot bring the space back.
        fence.write(1) { notes.putNotes(listOf("porto"), listOf(late)) }
        assertTrue(cache.notes.isEmpty())
        pairing = 2
        assertFalse(fence.holds(1))
    }

    @Test
    fun `a watch note belongs to whoever its mark stands for, whatever the watch's clock says`() = runTest {
        val accounts = store()
        accounts.signIn("ines", listOf(inesOwn))
        val inesTag = accounts.book.value.watchTag!!
        accounts.signIn("ines", listOf(inesOwn, porto))
        assertEquals("one mark per pairing", inesTag, accounts.book.value.watchTag)
        accounts.signOut()
        assertNull("withdrawn", accounts.book.value.watchTag)
        accounts.signIn("lucia", listOf(luciaOwn))
        val luciaTag = accounts.book.value.watchTag!!
        assertFalse(luciaTag == inesTag || "lucia" in luciaTag)

        val inbox = WatchInbox(File(folder.root, "inbox"))
        // The same nonsense time on all of them: it decides nothing.
        arrive(inbox, "watch-note-ines-1", recordedAt = 1, tag = inesTag)
        arrive(inbox, "watch-note-lucia1", recordedAt = 1, tag = luciaTag)
        arrive(inbox, "watch-note-old-app", recordedAt = 1, tag = null)
        arrive(inbox, "watch-note-unknown", recordedAt = 1, tag = "somebody-else")
        val handoff = WatchHandoff(
            inbox, File(folder.root, "recordings"), outbox,
            target = { accounts.watchTarget(it) }, byNobody = { accounts.watchNoteUnowned(it) },
        )

        assertEquals(2, handoff.adopt())
        assertEquals("ines", outbox.row("watch-note-ines-1").accountId)
        assertEquals("lucia", outbox.row("watch-note-lucia1").accountId)
        assertEquals(
            setOf("watch-note-old-app", "watch-note-unknown"),
            handoff.unowned().map { it.id }.toSet(),
        )

        assertTrue(handoff.claim("watch-note-old-app", accounts.claimTarget()!!))
        handoff.discard("watch-note-unknown")
        assertEquals("lucia" to "lucia-private", outbox.row("watch-note-old-app").let { it.accountId to it.spaceId })
        assertTrue(handoff.unowned().isEmpty())
        assertEquals(3, outbox.rows.size)
    }

    @Test
    fun `an undecided item is never filed into a shared space, even the only one`() = runTest {
        val accounts = store(upgradedFrom = "device-1")
        outbox.insert(recording("offline", "", "device:device-1"))
        commands.insert(typed("", "device:device-1"))

        sync(accounts).apply(me("ines", porto, meridian))

        assertEquals("ines" to "", outbox.row("offline").let { it.accountId to it.spaceId })
        assertEquals(OutboxNote.STATE_PENDING, outbox.row("offline").state)
        assertEquals("", commands.rows.single().spaceId)
        assertEquals(Uploader.Result(0, 0, 0), Uploader(outbox, { "ines" }) { NeverUploads }.drain())
        assertTrue(sync(accounts).chooseForRecording("offline", "porto"))
    }

    @Test
    fun `an answer to an older request cannot restore revoked access`() = runTest {
        val accounts = store()
        sync(accounts).apply(me("ines", inesOwn, porto))
        val older = accounts.beginSync()
        val newer = accounts.beginSync()
        sync(accounts).apply(me("ines", inesOwn), sync = newer)
        val version = accounts.version
        outbox.insert(recording("queued", "porto", "ines"))

        assertNull(sync(accounts).apply(me("ines", inesOwn, porto), sync = older))

        assertEquals(listOf(inesOwn), accounts.book.value.spaces)
        assertEquals(version, accounts.version)
        assertEquals(OutboxNote.STATE_PENDING, outbox.row("queued").state)
        // One begun afterwards counts again.
        sync(accounts).apply(me("ines", inesOwn, porto))
        assertEquals(listOf(inesOwn, porto), accounts.book.value.spaces)
    }

    @Test
    fun `rows nobody can be proven to own are claimed or discarded only by hand`() = runTest {
        val accounts = store(upgradedFrom = "old-device")
        accounts.signOut()
        val audio = folder.newFile().apply { writeText("x") }
        outbox.insert(recording("claim-me", "", null))
        outbox.insert(recording("delete-me", "porto", null).copy(filePath = audio.absolutePath))
        outbox.insert(recording("not-mine-to-take", "halcyon", null))
        commands.insert(typed("porto", null))
        val account = sync(accounts)
        account.apply(me("lucia", luciaOwn, porto).copy(deviceId = "lucia-device"))

        fun strays() = account.strays(outbox.rows.values.toList(), commands.rows, "lucia-device")
        assertEquals(4, strays().size)
        assertTrue("nothing is claimed by itself", outbox.rows.values.all { it.accountId == null })
        // Time and kind, nothing that was said or typed.
        assertFalse(strays().toString().let { "title of" in it || "a thought" in it })
        assertFalse(strays().first { it.id == "not-mine-to-take" }.claimable)

        assertFalse(account.claimStray("not-mine-to-take", "lucia-device"))
        assertTrue(account.claimStray("claim-me", "lucia-device"))
        assertEquals("lucia" to "lucia-private", outbox.row("claim-me").let { it.accountId to it.spaceId })
        val typedId = commands.rows.single().clientCommandId
        assertTrue(account.claimStray(typedId, "lucia-device"))
        assertEquals("lucia" to "porto", commands.rows.single().let { it.accountId to it.spaceId })
        assertTrue(account.discardStray("delete-me", "lucia-device"))
        assertFalse(audio.exists())
        assertEquals(listOf("not-mine-to-take"), strays().map { it.id })
        // Rows that have an owner are out of reach of both.
        assertFalse(account.discardStray("claim-me", "lucia-device"))
    }

    @Test
    fun `a finished recording is filed once, and recovered only when its owner is known`() = runTest {
        val dir = folder.newFolder("recordings")
        val recordings = FinishedRecordings(outbox, { listOf(inesOwn, porto) })
        fun record(name: String, to: CaptureTarget): File {
            val file = File(dir, "$name.ogg")
            recordings.begin(file, to, "audio/ogg", 500)
            file.writeBytes(ByteArray(8) { 1 })
            return file
        }

        val closed = record("closed", CaptureTarget("ines", "porto"))
        recordings.describe(closed, "Call", true)
        recordings.finish(closed, 900)
        record("still-open", CaptureTarget("ines", "porto"))
        recordings.finish(record("ownerless", CaptureTarget(null, "porto")), 900)
        File(dir, "stray.ogg").writeBytes(ByteArray(8))

        // The process died before any row was written.
        assertEquals(1, FinishedRecordings(outbox, { listOf(inesOwn, porto) }).recover(dir))
        val row = outbox.row("closed")
        assertEquals("ines" to "porto", row.accountId to row.spaceId)
        assertEquals("Call", row.title)
        assertTrue(row.diarize)
        assertEquals(500, row.recordedAtEpochMs)

        // Filing and recovering again, or racing each other, adds nothing.
        assertFalse(recordings.file(closed))
        assertEquals(0, recordings.recover(dir))
        assertEquals(setOf("closed"), outbox.rows.keys)
        assertTrue(File(dir, "stray.ogg").exists())
    }

    @Test
    fun `the migration only adds the three nullable columns`() {
        val statements = mutableListOf<String>()
        val db = java.lang.reflect.Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(androidx.sqlite.db.SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            check(method.name == "execSQL") { method.name }
            statements += args[0] as String
            null
        } as androidx.sqlite.db.SupportSQLiteDatabase

        OutboxDatabase.MIGRATION_5_6.migrate(db)

        assertEquals(
            listOf(
                "ALTER TABLE `outbox_notes` ADD COLUMN `accountId` TEXT",
                "ALTER TABLE `pending_commands` ADD COLUMN `accountId` TEXT",
                "ALTER TABLE `cached_missions` ADD COLUMN `spaceId` TEXT",
            ),
            statements,
        )
    }

    // --- Fakes --------------------------------------------------------------------------------

    private fun session(device: String) = DeviceSession(
        deviceId = device, organizationId = "org", accessToken = "token", expiresIn = 3600,
    )

    private class MemorySession(private val onSave: () -> Unit = {}) : SessionStore {
        var session: SessionStore.Session? = null
        var saved: SessionStore.Token? = null
        override fun load() = session
        override fun save(session: SessionStore.Session) { onSave(); this.session = session }
        override fun token() = saved
        override fun saveToken(token: SessionStore.Token) { saved = token }
        override fun clearToken() { saved = null }
        override fun clear() { session = null; saved = null }
    }

    private object Key : SigningKey {
        override fun ensure() = "public"
        override fun publicKeyBase64() = "public"
        override fun sign(message: ByteArray) = "signature"
        override fun discard() = Unit
    }

    private fun arrive(inbox: WatchInbox, id: String, recordedAt: Long, tag: String? = null) {
        val bytes = ByteArray(16) { 3 }
        val file = folder.newFile().apply { writeBytes(bytes) }
        val header = WatchNoteHeader(
            id = id, recordedAtEpochMs = recordedAt, durationMs = 1, mediaType = "audio/ogg",
            byteSize = bytes.size.toLong(), sha256 = sha256Hex(file), ownerTag = tag,
        )
        inbox.receive(header, ByteArrayInputStream(bytes)) { false }
    }

    private fun notification(id: String, space: String?) = Notification(
        id = id, spaceId = space, kind = "evidence.transcribed", title = "t", createdAt = "2026-09-03T10:00:00Z",
    )

    private object NeverUploads : UploadApi {
        override suspend fun createUpload(body: CreateUploadBody): UploadSession = error("must not be asked")
        override suspend fun uploadStatus(uploadId: String): UploadSession = error("must not be asked")
        override suspend fun uploadChunk(uploadId: String, offset: Long, chunk: ByteArray, length: Int): UploadSession =
            error("must not be asked")
    }

    private object NeverSends : CommandApi {
        override suspend fun me(): MeResponse = error("must not be asked")
        override suspend fun submitClientCommands(commands: List<CommandEnvelope>): ClientCommandBatchResult =
            error("must not be asked")
    }

    private class MemoryOutbox : OutboxDao {
        val rows = linkedMapOf<String, OutboxNote>()
        fun row(id: String) = rows.getValue(id)
        private fun change(id: String, to: (OutboxNote) -> OutboxNote) { rows[id] = to(row(id)) }

        override suspend fun insert(note: OutboxNote) { rows[note.id] = note }
        override suspend fun insertIfAbsent(note: OutboxNote) { rows.putIfAbsent(note.id, note) }
        override fun watchAll(): Flow<List<OutboxNote>> = flowOf(rows.values.toList())
        override suspend fun pending() = rows.values.filter { it.state == OutboxNote.STATE_PENDING }
        override fun watchPendingCount(): Flow<Int> = flowOf(rows.size)
        override suspend fun markSession(id: String, uploadId: String) = Unit
        override suspend fun markProgress(id: String, sent: Long) = Unit
        override suspend fun markSent(id: String, evidenceId: String) = Unit
        override suspend fun markFailure(id: String, state: String, error: String) =
            change(id) { it.copy(state = state, lastError = error) }
        override suspend fun retry(id: String) = Unit
        override suspend fun all() = rows.values.toList()
        override suspend fun claim(id: String, accountId: String) = change(id) { it.copy(accountId = accountId) }
        override suspend fun setSpace(id: String, spaceId: String) = change(id) { it.copy(spaceId = spaceId) }
        override suspend fun describe(id: String, title: String?, diarize: Boolean) = change(id) { it.copy(title = title, diarize = diarize) }
        override suspend fun clearTitle(id: String) = change(id) { it.copy(title = null) }
        override suspend fun delete(id: String) { rows.remove(id) }
        override suspend fun count(id: String) = if (id in rows) 1 else 0
        override suspend fun setListed(id: String) = change(id) { it.copy(listed = true) }
    }

    private class MemoryCommands : CommandDao {
        override suspend fun insertRow(command: PendingCommand) = error("insert is overridden")
        override suspend fun insertRowIfAbsent(command: PendingCommand) = error("insert is overridden")
        override suspend fun lastQueueOrder() = error("insert is overridden")
        override suspend fun setDecisionVersion(id: String, version: Int) = Unit
        val rows = mutableListOf<PendingCommand>()
        private fun change(id: String, to: (PendingCommand) -> PendingCommand) {
            rows.replaceAll { if (it.clientCommandId == id) to(it) else it }
        }

        override suspend fun insert(command: PendingCommand) { rows += command }
        override suspend fun insertIfAbsent(command: PendingCommand) { rows += command }
        override fun watchAll(): Flow<List<PendingCommand>> = flowOf(rows)
        override suspend fun pending(limit: Int) =
            rows.filter { it.state == PendingCommand.STATE_PENDING }.take(limit)
        override fun watchPendingCount(): Flow<Int> = flowOf(rows.size)
        override suspend fun markSent(id: String) = change(id) { it.copy(state = PendingCommand.STATE_SENT) }
        override suspend fun markRefused(id: String, reason: String) =
            change(id) { it.copy(state = PendingCommand.STATE_REFUSED, refusedReason = reason) }
        override suspend fun markSubmitted(id: String) = Unit
        override suspend fun markDeferred(id: String, error: String) = Unit
        override suspend fun refusedReason(id: String) = rows.first { it.clientCommandId == id }.refusedReason
        override suspend fun all() = rows.toList()
        override suspend fun claim(id: String, accountId: String) = change(id) { it.copy(accountId = accountId) }
        override suspend fun setSpace(id: String, spaceId: String) = change(id) { it.copy(spaceId = spaceId) }
        override suspend fun setPayload(id: String, payload: String, payloadHash: String) = change(id) { it.copy(payload = payload, payloadHash = payloadHash) }
        override suspend fun delete(id: String) { rows.removeAll { it.clientCommandId == id } }
        override suspend fun setEvidence(id: String, evidenceId: String) = change(id) { it.copy(evidenceId = evidenceId) }
        override suspend fun setListed(id: String) = change(id) { it.copy(listed = true) }
    }

    private class MemoryCache : CacheDao {
        val notes = mutableListOf<CachedNote>()
        val transcripts = mutableMapOf<String, CachedTranscript>()
        val missions = mutableListOf<CachedMission>()
        val notifications = linkedMapOf<String, CachedNotification>()

        override suspend fun putNotes(notes: List<CachedNote>) { this.notes += notes }
        override suspend fun notes(limit: Int) = notes.take(limit)
        override suspend fun pruneNotes(spaceIds: List<String>, keep: List<String>) = Unit
        override suspend fun pruneTranscripts() {
            transcripts.keys.retainAll(notes.map { it.id }.toSet())
        }
        override suspend fun putTranscript(transcript: CachedTranscript) { transcripts[transcript.evidenceId] = transcript }
        override suspend fun transcript(evidenceId: String) = transcripts[evidenceId]
        override suspend fun putMissions(missions: List<CachedMission>) { this.missions += missions }
        override suspend fun missions() = missions.toList()
        override suspend fun clearMissions() = missions.clear()
        override suspend fun deleteNotesOutside(keep: List<String>) { notes.removeAll { it.spaceId !in keep } }
        override suspend fun deleteMissionsOutside(keep: List<String>) { missions.removeAll { it.spaceId !in keep } }
        override suspend fun deleteNotifications(ids: List<String>) { ids.forEach { notifications.remove(it) } }
        override suspend fun clearNotes() = notes.clear()
        override suspend fun clearTranscripts() = transcripts.clear()
        override suspend fun putNotifications(notifications: List<CachedNotification>) {
            notifications.forEach { this.notifications[it.id] = it }
        }
        override suspend fun notifications(limit: Int) = notifications.values.take(limit)
        override suspend fun markAllRead(atEpochMs: Long) = Unit
        override suspend fun markRead(ids: List<String>, atEpochMs: Long) = Unit
        override suspend fun unreadCount() = 0
        override suspend fun pruneNotifications(keep: Int) = Unit
        override suspend fun clearNotifications() = notifications.clear()
        val items = mutableListOf<CachedNoteItem>()
        override suspend fun putNoteItems(items: List<CachedNoteItem>) {
            items.forEach { new -> this.items.removeAll { it.accountId == new.accountId && it.id == new.id } }
            this.items += items
        }
        override suspend fun noteItems(accountId: String) = items.filter { it.accountId == accountId }
        override suspend fun deleteNote(id: String) = Unit
        override suspend fun deleteTranscript(id: String) = Unit
        override suspend fun deleteMission(id: String) = Unit
        override suspend fun deleteNoteItem(accountId: String, id: String) {
            items.removeAll { it.accountId == accountId && it.id == id }
        }
        override suspend fun deleteNoteItems(accountId: String, spaceId: String) {
            items.removeAll { it.accountId == accountId && it.spaceId == spaceId }
        }
        override suspend fun deleteNoteItemsOutside(keep: List<String>) { items.removeAll { it.spaceId !in keep } }
        override suspend fun clearNoteItems() = items.clear()
    }

    @Test
    fun `a new mission starts in the organization the lists are narrowed to`() {
        val spaces = listOf(inesOwn, porto, meridian, team)
        fun starts(chosen: String?, filter: String?, recording: String?) =
            missionOrganization(spaces, chosen, filter, recording)?.id

        assertEquals("porto", starts(chosen = null, filter = "porto", recording = inesOwn.id))
        assertEquals("all organizations", inesOwn.id, starts(chosen = null, filter = null, recording = inesOwn.id))
        assertEquals("cannot write there", "halcyon", starts(chosen = null, filter = "meridian", recording = "halcyon"))
        assertEquals("the form wins", "halcyon", starts(chosen = "halcyon", filter = "porto", recording = inesOwn.id))
        assertEquals("a choice no longer writable", "porto", starts(chosen = "meridian", filter = "porto", recording = null))
        assertNull(missionOrganization(listOf(porto, team), null, null, null))
    }

    @Test
    fun `the form's organization is the target and leaves the recording destination alone`() {
        val accounts = store()
        accounts.signIn("ines", listOf(inesOwn, porto, meridian))

        assertEquals(CaptureTarget("ines", "porto"), accounts.organizationTarget("porto", "device"))
        assertEquals(inesOwn.id, accounts.captureTarget("device")?.spaceId)
        assertNull("read only", accounts.organizationTarget("meridian", "device"))
        assertNull("another account's", accounts.organizationTarget(luciaOwn.id, "device"))
        assertEquals(CaptureTarget("ines", ""), accounts.organizationTarget(null, "device"))
        accounts.signOut()
        assertNull(accounts.organizationTarget("porto", null))
    }
}
