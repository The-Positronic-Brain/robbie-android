# robbie-android

Robbie for Android — Kotlin and Jetpack Compose. See
[ADR 0017](https://github.com/The-Positronic-Brain/robbie/blob/main/adr/0017-mobile-and-watch-clients.md) for why this is native rather than
shared with the web and desktop clients.

## What it does

Records a voice note and gets it to the Brain Server, including when there is no network at
the moment you speak — then lets you fix what the transcript misheard and turn a line of it
into a claim. That is Fase 5's gate (§27): _"a voice capture made offline syncs, becomes
reviewable evidence, and appears in a context pack"_.

The last clause is the one that needs the citing. A context pack is compiled from claims and
the evidence those claims cite, so a recording nobody cites is searchable and never part of
what an agent is told.

```
:core    the wire client, the device credential, the outbox and sync. No UI, so it is
         testable on the JVM.
:phone   the app: pair, record, queue, listen, correct, cite.
:wear    the Wear OS app: record on the wrist, hand the file to the phone.
:wearlink the watch↔phone wire format and file queues (pure JVM, shared by :core and :wear).
```

## This phone has a credential of its own

The app used to ask for a bearer token minted for a _person_ and an organization UUID, both
typed in by hand. §7.5 forbids exactly that — _"nunca sesiones humanas reutilizadas"_ — and it
had every problem the rule exists to prevent: revoking a lost phone meant revoking the person,
the token did not meaningfully expire, and it sat in preferences as the whole credential.

Now the phone generates a **P-256 key pair in the Android Keystore** and sends only the public
half, redeeming a single-use pairing code from `pnpm dev:pair` or the web app's "Pair a
device". Every session after that is a signature over a nonce the server chose. The private key
cannot be read out of the process, the access token lasts an hour, and the device is revoked on
its own without touching anything else the person is signed in to.

P-256 rather than Ed25519 is not a cryptographic preference — Ed25519 is the better curve. It
is that the key has to be _in hardware_ to be worth anything, and P-256 is what the Android
Keystore holds in hardware across every version this app runs on.

`DeviceAuth` refreshes a minute before expiry rather than after a 401, and holds a mutex while
it does: each challenge is single-use, so two coroutines waking together on a new connection
would otherwise spend a signature on a nonce the other had already redeemed — at exactly the
moment the connection is worst.

## Notifications are polled, not pushed

No Firebase. A push service would deliver a transcript's arrival faster and would also mean
that a self-hosted, air-gapped Brain Server could not notify its owner's phone without routing
every notification through Google, which is the opposite of what this project is.

`InboxWorker` asks every fifteen minutes — WorkManager's floor, not a tuning choice — plus
immediately whenever the app comes to the foreground. It fetches
`GET /v1/notifications?undelivered=true`, which the server marks as delivered in the same
request, and posts only what this phone has not already shown. Two filters, not one: the
server's mark stops a _second device_ repeating the news, and a local `postedAtEpochMs` stops a
_restarted poll on this phone_ repeating it before the server's mark arrived.

Whether something is allowed to interrupt at all is the server's decision, taken once when the
notification was created and carried on the row as `interrupt` (ADR 0020). This app obeys it
and never recomputes it — a phone and a laptop applying the same rule at different moments
disagree, and the person is then interrupted by whichever is more permissive.

## Capture never touches the network

A recording becomes a row in a local database the instant the microphone stops, before any
network call is attempted. Everything else follows from that ordering:

- **§17.3 requires capture to work with the server unreachable.** The only way to guarantee it
  is for the capture path never to touch the network, so it does not.
- **The upload session id is persisted.** A force-quit mid-upload resumes _that_ session rather
  than opening a second one, which is what stops one recording becoming two notes.
- **The server decides where to resume, not the phone.** `sentBytes` on the device is a hint
  for the progress bar. Before sending anything, the uploader asks
  `GET /v1/uploads/{id}` how far it got. The phone cannot tell a chunk that never arrived from
  one whose response was lost, and guessing wrong in that direction produces a recording of
  the right length that is wrong in the middle.
- **A refusal is distinguished from a network failure.** A 4xx is the server's considered
  answer and repeating it forever only drains the battery; the note is marked refused, the
  reason is shown, and the recording stays on the phone. A 5xx or a dropped socket leaves it
  queued.

`WorkManager` drains the queue: it survives the app being closed, survives a reboot, and waits
for connectivity rather than failing on it.

## There are two outboxes

Recordings were never the hard part. A recording carries a file, and files had a resumable
protocol from the start (§17.2). Everything _else_ a person does to a recording — correcting a
transcript, citing a line — was a direct call that simply failed with no signal, which made
"works offline" true of one write out of three.

So decisions queue too, in `pending_commands`, and drain through
`POST /v1/client-commands/batch` (§17.2, §17.3). A row is written **before** any network call is
attempted, exactly as a recording is, and for the same reason: the only way to guarantee §17.3
is for the path never to depend on reaching the server. The drain that follows is an
optimisation for the case where there is signal, not the mechanism.

`BrainClient` deliberately has **no** method for correcting a transcript or proposing a claim
directly, even though both endpoints exist. A second, synchronous path to the same writes would
be a way to bypass the queue by accident.

Two properties are worth knowing:

- **Order is kept, inside each queue and between them.** Recordings drain before decisions,
  because a citation of a transcript is a claim about evidence the server has to have already.
- **A lost response costs nothing.** `clientCommandId` is minted when the row is written and
  never regenerated, so the retry is recognised as the same command and returns the first
  result (§10.4) instead of correcting the same line twice.

`payload_hash` is computed at enqueue, over the same canonical JSON the server recomputes —
keys sorted recursively, no whitespace. `CommandHashTest` pins that agreement against digests
generated by `packages/domain/src/hashing.ts`, because two implementations in two languages
silently disagreeing is a queue that never delivers.

**Pulling the list down means "sync now", and does the sending itself** — inline, right then,
after the list call has proven there is a connection. Not through WorkManager, and that
distinction is load-bearing: a worker that failed while offline waits out a doubling backoff,
and `ExistingWorkPolicy.KEEP` drops any request to run sooner. Coming back into signal could
therefore leave a recording and a correction sitting there with no gesture available to make
them go. WorkManager is the path for when nobody is watching; pulling down is the path for when
someone is.

Anything that does not go out schedules a worker on its way past, including a correction or a
citation. Recording used to be the only thing that enqueued one, so a decision made offline had
nothing scheduled to send it and waited for the next cold start.

Refreshing is also how a transcript arrives: it is written by a compute worker completing a job,
which is not a change this app is subscribed to, so there is a real gap between a transcript
existing and this screen knowing about it.

## What the phone remembers

Recording offline worked from the start; opening an old note did not, because that was a bare
network call. Which meant the queue for corrections and citations was unreachable exactly when
it mattered: a person on a train could record, but could not get to the screen those commands
come from.

So notes, their transcripts and the open missions are cached locally (§17.1 permits a
"non-sensitive UI cache" and `recent_mission_summaries`; it forbids "la memoria completa"). The
cache answers first and the server second — when both answer, the server wins; when only the
cache does, the screen says so, which is §17.3's _"mostrar claramente que el contexto puede
estar obsoleto"_.

**Text only.** Recordings are never cached: the line §17.1 draws between a cache and an archive
is the point, and a phone holding every recording it has seen is the archive.

A correction is applied to the cached copy immediately, using the same rule the server applies —
`applyCorrection` in `:core`, with the cases `voice-notes.test.ts` asserts against the real
handler. That is server logic living on a client, which is the kind of duplication that drifts,
and it is here because the alternative is worse: a line someone just fixed still reading the way
the machine heard it, which is indistinguishable from the edit having been discarded. The
server's answer replaces it on the next successful refresh, including when the command was
refused.

Signing out empties the cache. Queued work is deliberately kept — it belongs to whoever signs
back in to the same server, and discarding it would delete something a person did.

## Correcting a transcript, and citing a line

Open a note and every line carries its timestamp, its voice, and whether a person has been
through it.

**Correct the words.** ASR mishears names and jargon, and a transcript nobody can fix is one
nobody should cite. Correcting sends only the lines that actually changed, in one command —
one editing pass is one act of judgement, and a journal entry per keystroke would bury that.
The recording never changes: audio is content-addressed evidence and a transcript is derived
material (§3.9). What the model produced is kept, shown, and restorable.

The rule for which lines count as changed lives in `:core` as `transcriptPatches`, not in the
screen. It is wire logic — it decides what a request contains — and it is the part that can be
quietly wrong in a way that still succeeds. It has tests.

**Tap a line to cite it.** That proposes a claim citing both the recording and the segment, so
provenance can play back the seconds the claim came from. The statement starts as the line and
is meant to be edited: "so yeah I think we should probably move to eighteen" is what was said,
and "we are moving to PostgreSQL 18" is what was meant.

It lands as `proposed`. Nothing on this phone can accept a claim — §3.4 — so the confirmation
says where it went rather than pretending it is settled. Correcting a transcript is not queued
when offline either: it is an edit of something the server already holds, and it needs the
current text to merge against. `POST /v1/client-commands/batch` (§17.2) is where that belongs
when it exists.

## Writing a note

The pencil on the main screen opens a plain editor: a title, if you want one, and the text.
It is saved through the same command queue as every other write, so a note typed with no signal
is kept and sent in order. It is declared as Markdown, so headings and code blocks are understood
by the brain, and prose reads the same either way. Written notes are searchable from every
client; this screen lists voice notes only.

A decision the brain refused stays on the main screen with the server's reason until you dismiss
it, so a refusal is never silent and never permanent clutter.

## Deleting a note

"Delete note" sits at the end of an open note, and shows only when the server says this person may
delete it. It is online only and never queued. What is still waiting to be sent is erased on the
phone; if its last part had already left and no answer came back, the server is asked first. When
the server says a note is gone, its cached text, audio, inbox lines and queued changes go too.
Server backups keep a deleted note until they expire.

## Reviewing claims

The check-mark on the main screen opens the review queue: the claims waiting on you. It is the
phone's half of "models propose, a person accepts" — the server takes an acceptance only from a
person (core ADR 0023), so without it a claim proposed on the phone waited for the web app.

Two groups, the urgent one first. **Held, but in doubt** are claims already accepted whose
premise was since corrected or withdrawn (core ADR 0012); "Still holds" clears the doubt.
**Proposed** are suggestions nothing relies on yet. A claim with no evidence attached says
"Accept on my word", because accepting it records your assertion rather than a source.

Decisions go through the same command queue as corrections and citations, so a review done with
no signal is kept, shown as "waiting to send" in place of the buttons, and sent in order when the
phone reconnects. The list itself is not cached: a list remembered from yesterday would offer
claims someone has since withdrawn elsewhere. When the server refuses a decision, its reason is
shown on the screen.

## What the brain believes

The (i) icon opens **What I know**: every claim you accepted and have not taken back, newest
first, with a filter that ignores case and accents. Each one can be withdrawn with a reason (it
was wrong, it no longer holds, it is a duplicate, or your own). Withdrawing keeps the claim and
marks it, and flags what rested on it for re-reading (core ADR 0012). It goes through the same
command queue, so it waits for signal like any other decision. The list is read live from the
server and not cached; past 500 claims it shows the most recent 500 and says that older ones
exist. A server older than this app may ignore that order and send its oldest 500; the screen
says so when the server does not confirm the order it applied.

## How it connects

**Connections**, at the top of What I know, draws the newest 200 accepted claims as a graph:
the notes and files each one rests on, the missions they belong to, and what depends on or
contradicts what. Evidence that counts against a claim is drawn in red. Pinch to zoom, drag to
move, tap a point to read everything one line away as text — each of which can be tapped in
turn, and a voice note from this phone opens from there. With nothing picked, the panel lists
the most connected points, so the graph can be walked without hitting a dot. People, organisations,
projects and places named by your claims are drawn in purple, so two notes about the same
person meet at that person (core ADR 0025; older servers simply send none). It is read live
from the server (`GET /v1/graph`, core 0.1.2 or later) and laid out the same way as in the web
app, so the same graph lands in the same place on every visit.

## Searching

The magnifier opens a search over everything you captured, from any client: voice notes, typed
notes, imported files. Each result quotes the passage that matched, so you see why it came up; a
voice note from this phone opens on tap. Search needs the server (the phone keeps no index), and
when the server can only match words, not meaning, the screen says so instead of letting a thin
result read as "not in my notes".

## Sharing into Robbie

Robbie is in the system share sheet for text and links. Sharing opens the editor already filled
in, and nothing is saved until you press Save: a share sheet is one tap from the wrong app. From
there it is an ordinary written note, queued and sent like any other.

## Recording

A foreground service with `foregroundServiceType="microphone"`. A voice note outlives the
screen — someone starts talking, pockets the phone, keeps talking — and a recording that lived
in the activity would stop the moment it was backgrounded. From Android 14 the service type and
its permission are both required or the system kills the service.

Audio is OGG/Opus, 16 kHz mono at 24 kbps: about 180 KB a minute, and what
[faster-whisper](https://github.com/The-Positronic-Brain/robbie/blob/main/adr/0018-transcription-and-diarization.md) handles best.

The service is driven by intents rather than by a binder. Binding is asynchronous, which leaves
a dead window under the record button in the moment after launch — which is exactly when
someone is most likely to press it.

## Building it

Open `robbie-android` in Android Studio (Ladybug or newer) and run the `phone`
configuration, or build it from the command line — the Gradle wrapper is committed:

```bash
./gradlew :phone:assembleDebug
./gradlew :core:testDebugUnitTest
```

The build needs an SDK with `platforms/android-35` and `build-tools/34.0.0`, named in
`local.properties` as `sdk.dir`. That file is per-machine and is not committed; Android Studio
writes it when it opens the project and offers to install any missing SDK package.

Gradle itself must run on **Java 21**. `gradle/gradle-daemon-jvm.properties` pins that, so a
newer Java on your `PATH`, or the one bundled with a recent Android Studio, is enough to start
the wrapper: it finds a JDK 21 for the daemon, or downloads one on first run (Gradle 8.14). If your IDE still reports an
unsupported Java version, set Settings → Build Tools → Gradle → Gradle JDK to a 21.

### Checking a Room migration before someone's phone does

The database holds unsent recordings and unsent decisions, so its migrations are hand-written
rather than destructive — and a hand-written `CREATE TABLE` that does not match what Room
expects crashes on upgrade. A fresh install never runs the migration at all, so building and
running the app proves nothing about it.

Room will tell you what it expects. Temporarily set `exportSchema = true` on `OutboxDatabase`
and add to `core/build.gradle.kts`:

```kotlin
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
```

Compile, then compare the `createSql` of each entity in `schemas/…/<version>.json` against the
DDL in the migration, ignoring whitespace. Revert both changes afterwards. Every migration in
this file has been checked that way.

`:core` is a library module with no UI, which is what makes its 72 tests runnable with no
device and no emulator. They cover where an interrupted upload resumes from, what happens to a
queued decision when the server refuses one of a batch or answers for none of them, which lines
a transcript correction actually sends, what a correction does to the cached copy, what appears
in a request body, and — since the credential moved into the keystore — a cached token used
without a round trip, one refreshed a minute early, a forced refresh after a 401, two
coroutines racing for one nonce, and a failed pairing that must leave nothing behind.

`SessionStore` and `SigningKey` are interfaces for that last group. Their only production
implementations are `Credentials` (EncryptedSharedPreferences) and `KeystoreSigningKey`, both
of which need a device; the interfaces are what let the interesting behaviour be tested on an
ordinary JVM.

That last group is not paranoia. `kind` once had a Kotlin default, this client encodes with
`encodeDefaults = false`, and a property equal to its default is dropped before it leaves the
phone — so every upload declaration went out without a field the server requires. The Kotlin
looked right and the app compiled. `ContractsTest` asserts that each required field is present
_in the JSON_, which is not the same claim as "the object has it set".

The same lesson applies to the assertions themselves. `firstOffset` is a `Long?`, so
`assertEquals(20_000, …)` resolves to JUnit's `(Object, Object)` overload and compares an
`Integer` to a `Long` — which is never equal. The test guarding server-authoritative resume,
the single most important property of the outbox, failed on every run for that reason while the
behaviour it guards was correct. Widen the literal: `20_000L`.

### Connecting to your server

In the web app, open the account menu and choose **Pair a device**. On the phone, press **Scan
QR code**, point it at the screen, check the address it shows and press **Connect**. The address
and code can also be typed. A code works once and expires after a few minutes.

The QR holds `robbie://pair?v=1&server=<origin>&code=<code>`. The app reads it only through its
own scanner: it declares no link handler, so a `robbie://` link from another app does nothing.
Scanning runs on the phone, with no network and no Google Play services. The camera is asked
for when the button is pressed and is not required to install the app.

**Debug builds allow plain HTTP** so they can reach a server on your local network. Release
builds do not, and say so: `src/main/res/xml/network_security_config.xml` requires HTTPS, and
`src/debug/.../network_security_config.xml` overrides it for development only. On an emulator
the host machine is `http://10.0.2.2:8080`.

## Organizations

A shared space is shown as an **organization**; your own space is **Personal**. The button above
the record button says where the next recording goes, and the choice is remembered.
Organizations are created and managed in the web app. **Connections** shows one organization at
a time (or all of them, each in its own colour and under its name), remembered on the phone.

## Release builds

```sh
./gradlew :phone:assembleRelease :wear:assembleRelease
```

The APKs are signed when these are set, as Gradle properties (in `~/.gradle/gradle.properties`,
never in the repository) or environment variables, and unsigned otherwise:

| Name | Value |
| --- | --- |
| `ROBBIE_KEYSTORE_FILE` | path to the keystore |
| `ROBBIE_KEYSTORE_PASSWORD` | its password |
| `ROBBIE_KEY_ALIAS` | the key's alias |
| `ROBBIE_KEY_PASSWORD` | the key's password, if it differs from the keystore's |

Phone and watch must be signed with the same key, or they cannot pair with each other. Keep
that key: an update signed with another one cannot be installed over the app.

## Not built yet

- **Missions and approvals** (§2.3). Claims can be proposed from a transcript and reviewed
  here; missions themselves are only chosen, not run, on the phone.
- **Notifications** (§2.3) — needs a device-token table and an FCM sender on the server.
- **Device registration** (§7.5). The app authenticates as the person, not as a device, so
  per-device revocation is not possible yet.
- **The Wear OS module** (ADR 0017) — record on the wrist, hand the file to the phone over the
  Wearable Data Layer. It belongs in this project rather than a separate one, because the Data
  Layer pairs apps by application id and signing key.

## Core repository

This app lives apart from the Brain Server. Architecture decisions, the threat model and the API
are in [https://github.com/The-Positronic-Brain/robbie](https://github.com/The-Positronic-Brain/robbie). `contract/openapi.json` is a pinned copy of the core's `docs/openapi.json`;
refresh it deliberately when you adopt a newer core release.

## Watch app

`:wear` is a Wear OS app (Compose for Wear OS, minSdk 30: Galaxy Watch4 / Watch FE class) with
one screen: a record/stop button, the elapsed time, and a line saying how many recordings are
still waiting to reach the phone. Recording runs in a `microphone` foreground service, so it
continues with the screen off, in the same OGG/Opus format as the phone recorder.

**The watch never talks to the Brain Server and holds no credentials.** A finished recording
sits in a queue directory on the watch and is sent to the paired phone over the Wearable Data
Layer (`ChannelClient`, path `/robbie/voice-note`), found through the `robbie_phone_receiver`
capability the phone app advertises. The file is deleted from the watch only after the phone
acknowledges it (`/robbie/voice-note-ack`, after checking size and SHA-256). The note id is
generated on the watch, so retries are idempotent: the phone recognises an id it already has,
acknowledges it, and does not queue it twice. On the phone the note enters the normal outbox and
is uploaded like any phone recording; if the phone is not paired yet it waits in a local inbox
and is queued once a space is known. The upload contract has no field for the recording device,
so notes from the watch are not marked as such on the server.

### Quick access on the watch

Three ways to start a recording in one or two taps. All of them open the app, which starts the
microphone foreground service while it is visible (Android 14+ does not allow starting a
`microphone` service from the background), then show the timer. Starting twice is harmless: if
a recording is already running the app just shows it. The recording notification also has a
**Stop** button.

- **Tile**: swipe to the end of the tile carousel (or long-press the watch face → swipe to the
  end → **+**) and add **Robbie**. Tap the mic to record; the tile then shows Stop and the
  "N waiting for phone" line.
- **Complication**: long-press the watch face → Edit/Customize → pick a complication slot →
  **Record voice note** (mic icon, supported types: short text and monochromatic image).
- **Home key** (Samsung): Settings → Advanced features → Customize keys → Double press → choose
  **Robbie: record**. The normal **Robbie** launcher entry only opens the screen, without
  recording.

Both apps must share the application id and signing key; debug builds use the debug key, so
install both debug builds:

```sh
./gradlew :phone:assembleDebug :wear:assembleDebug
adb install phone/build/outputs/apk/debug/phone-debug.apk
# On the watch: Developer options → ADB debugging + Debug over Wi-Fi, then
adb connect <watch-address:port>
adb -s <watch-address:port> install wear/build/outputs/apk/debug/wear-debug.apk
```

**Status: built and unit-tested on the JVM only; not yet run on a watch.** The Data Layer
transfer, the microphone service with the screen off, and the phone-side receiver have not been
exercised on hardware.

## Notices

The pairing scanner uses [ZXing](https://github.com/zxing/zxing) core and
[Android CameraX](https://developer.android.com/jetpack/androidx/releases/camera), both under
the Apache License 2.0 (https://www.apache.org/licenses/LICENSE-2.0).

The phone's and the watch's icons (`phone/src/main/res/drawable/ic_lucide_*.xml`,
`wear/src/main/res/drawable/ic_lucide_*.xml`) are
[Lucide](https://lucide.dev) icons converted to Android vector drawables. Lucide is licensed
under the ISC licence (Copyright (c) for Lucide Contributors; portions Copyright (c) 2013-2022
Cole Bemis, Feather, MIT). The licence text is at https://github.com/lucide-icons/lucide/blob/main/LICENSE.
