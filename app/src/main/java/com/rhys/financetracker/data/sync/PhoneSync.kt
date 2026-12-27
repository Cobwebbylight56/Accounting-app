package com.rhys.financetracker.data.sync

import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import com.rhys.financetracker.data.local.AppDatabase
import com.rhys.financetracker.data.receipts.ReceiptRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Two phones talking, side by side, over Bluetooth and Wi-Fi — Google's
 * Nearby Connections, which comes with Play services. Nothing goes through
 * the internet, and Nearby encrypts the link.
 *
 * Both phones look for each other at once ([start]); the one whose name
 * sorts first asks to connect. This finds the other phone and carries the
 * messages, one at a time in order each way; what they say, and what each
 * has to prove first, is SyncConversation's.
 */
@Singleton
class PhoneSync @Inject constructor(
    @ApplicationContext private val context: Context,
    private val pairing: SyncPairing,
    private val household: HouseholdSync,
    private val receipts: ReceiptRepository,
) {

    enum class Mode {
        /** Pairing: this phone has the household, and gives it to the other. */
        PAIR_HOST,

        /** Pairing: this phone takes the other's household, replacing its own. */
        PAIR_JOIN,

        /** Paired already: swap changes. */
        SYNC,
    }

    sealed interface State {
        data object Idle : State
        data object Looking : State

        /** Pairing: the four digits both screens show, to be checked. */
        data class Confirm(val digits: String, val otherName: String) : State
        data class Working(val what: String) : State
        data class Done(val summary: String) : State
        data class Failed(val reason: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    private val client by lazy { Nearby.getConnectionsClient(context) }

    /** The try under way. What an earlier one's callbacks still say is ignored. */
    @Volatile
    private var session: Session? = null

    /** This phone's name as the other phone sees it. */
    private val displayName: String
        get() = listOfNotNull(Build.MANUFACTURER?.replaceFirstChar { it.uppercase() }, Build.MODEL).joinToString(" ").replace("|", " ").ifBlank { "Phone" }

    @Synchronized
    fun start(mode: Mode) {
        session?.end()
        _state.value = State.Looking
        val next = Session(mode)
        session = next
        next.look()
    }

    @Synchronized
    fun stop() {
        session?.end()
        session = null
        if (_state.value !is State.Done && _state.value !is State.Failed) _state.value = State.Idle
    }

    /** Both people said the four digits match: pairing goes ahead. */
    fun digitsMatch() {
        session?.accept()
    }

    fun digitsDiffer() {
        session?.refuse()
    }

    private val keys = object : SyncConversation.Keys {
        override val pairedDevice: String? get() = pairing.paired?.device
        override fun newSecret() = pairing.newSecret()
        override fun pair(device: String, name: String, secret: String) = pairing.pair(device, name, secret)
        override fun proof(words: String) = pairing.proof(words)
    }

    private val pictures = object : SyncConversation.Pictures {
        override fun have(name: String) = placeFor(name)?.isFile == true
        override fun filesFor(name: String): List<File> = receipts.filesFor(name)

        /** Only a plain file name, into the receipts folder. */
        override fun placeFor(name: String): File? =
            name.takeIf { PLAIN_NAME.matches(it) && ".." !in it }?.let(receipts::fileFor)?.takeIf(receipts::isReceiptFile)
    }

    /** One try at finding the other phone and talking to it. */
    private inner class Session(private val mode: Mode) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val inbox = Channel<InputStream>(Channel.UNLIMITED)

        /** Messages on their way, by Nearby's number for them, to know when each has gone. */
        private val going = ConcurrentHashMap<Long, CompletableDeferred<Boolean>>()

        /** The phone being connected to, or connected. */
        @Volatile private var endpoint: String? = null
        @Volatile private var connected = false
        @Volatile private var askingDigits = false

        /** Nearby's token for this link, the same on both phones. */
        @Volatile private var link = ""

        /** When something last came or went. */
        @Volatile private var lastHeard = SystemClock.elapsedRealtime()

        /** Busy here, so a silence isn't the other phone's doing. */
        @Volatile private var busyHere = false
        @Volatile private var ended = false

        private val current: Boolean get() = session === this && !ended

        private fun say(state: State) {
            if (current) _state.value = state
        }

        fun look() {
            val name = listOf(pairing.device, mode.name, displayName).joinToString("|")
            val strategy = Strategy.P2P_POINT_TO_POINT
            client.startAdvertising(name, SERVICE_ID, lifecycle, AdvertisingOptions.Builder().setStrategy(strategy).build())
                .addOnFailureListener { fail("Couldn't make this phone visible. Check Bluetooth and Wi-Fi are on.") }
            client.startDiscovery(SERVICE_ID, discovery, DiscoveryOptions.Builder().setStrategy(strategy).build())
                .addOnFailureListener { fail("Couldn't look for the other phone. Check Bluetooth and Wi-Fi are on.") }
            scope.launch { watch() }
        }

        /** Gives up on a phone that isn't there, or has stopped answering. */
        private suspend fun watch() {
            while (current) {
                delay(1_000)
                val quiet = SystemClock.elapsedRealtime() - lastHeard
                when {
                    askingDigits || busyHere -> lastHeard = SystemClock.elapsedRealtime()
                    !connected && quiet > LOOKING_MILLIS ->
                        fail("Couldn't find the other phone. Open Two phones on it, tap the same button at the same time, and check Bluetooth and Wi-Fi are on for both.")
                    connected && quiet > SILENT_MILLIS -> fail("The other phone stopped answering. Try again with the two close together.")
                }
            }
        }

        fun end() {
            if (ended) return
            ended = true
            going.values.forEach { it.complete(false) }
            runCatching {
                client.stopAdvertising()
                client.stopDiscovery()
                client.stopAllEndpoints()
            }
            scope.cancel()
        }

        private fun fail(reason: String) {
            if (!current || _state.value is State.Done) return
            _state.value = State.Failed(reason)
            end()
        }

        // -------------------------------------------------------- finding

        private val discovery = object : EndpointDiscoveryCallback() {
            override fun onEndpointFound(id: String, info: DiscoveredEndpointInfo) {
                val (device, theirMode) = info.endpointName.split("|").let { it.getOrNull(0) to it.getOrNull(1) }
                if (!current || endpoint != null || device == null || !fits(device, theirMode)) return
                // One asks, the other answers: the lower name asks.
                if (pairing.device < device) scope.launch { ask(id) }
            }

            override fun onEndpointLost(id: String) = Unit
        }

        /** Asks to connect, a few times: the first try often fails while both phones are still looking. */
        private suspend fun ask(id: String) {
            val name = listOf(pairing.device, mode.name, displayName).joinToString("|")
            repeat(ASK_TIMES) { time ->
                if (!current || endpoint != null) return
                val asked = CompletableDeferred<Exception?>()
                client.requestConnection(name, id, lifecycle)
                    .addOnSuccessListener { asked.complete(null) }
                    .addOnFailureListener { asked.complete(it) }
                val error = asked.await() ?: return
                if ((error as? ApiException)?.statusCode == ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT) return
                delay(1_000L + 700L * time)
            }
            if (endpoint == null) fail("Found the other phone but couldn't connect to it. Turn Bluetooth off and on on both, then try again.")
        }

        /** Whether the phone found is the one to talk to. */
        private fun fits(device: String, theirMode: String?): Boolean = device != pairing.device && when (mode) {
            Mode.SYNC -> theirMode == Mode.SYNC.name && pairing.paired?.device == device
            Mode.PAIR_HOST -> theirMode == Mode.PAIR_JOIN.name
            Mode.PAIR_JOIN -> theirMode == Mode.PAIR_HOST.name
        }

        private val lifecycle = object : ConnectionLifecycleCallback() {
            override fun onConnectionInitiated(id: String, info: ConnectionInfo) {
                val parts = info.endpointName.split("|")
                // One phone at a time, and only the one looked for.
                if (!current || endpoint != null || !fits(parts.getOrNull(0).orEmpty(), parts.getOrNull(1))) {
                    client.rejectConnection(id)
                    return
                }
                endpoint = id
                link = info.rawAuthenticationToken.joinToString("") { "%02x".format(it) }
                lastHeard = SystemClock.elapsedRealtime()
                if (mode == Mode.SYNC) {
                    // The secret proves it, once connected.
                    client.acceptConnection(id, payloads)
                } else {
                    askingDigits = true
                    say(State.Confirm(info.authenticationDigits, parts.getOrNull(2) ?: "the other phone"))
                }
            }

            override fun onConnectionResult(id: String, result: ConnectionResolution) {
                if (!current || id != endpoint) return
                askingDigits = false
                if (result.status.statusCode != ConnectionsStatusCodes.STATUS_OK) {
                    fail(
                        if (result.status.statusCode == ConnectionsStatusCodes.STATUS_CONNECTION_REJECTED) {
                            "The other phone said no, so nothing was sent."
                        } else {
                            "The two phones couldn't connect. Try again with them close together."
                        },
                    )
                    return
                }
                connected = true
                lastHeard = SystemClock.elapsedRealtime()
                client.stopAdvertising()
                client.stopDiscovery()
                say(State.Working("Connected"))
                scope.launch { talk(id) }
            }

            override fun onDisconnected(id: String) {
                if (id == endpoint) fail("The other phone went away before it finished. Try again: anything already in isn't added twice.")
            }
        }

        fun accept() {
            val id = endpoint ?: return
            if (!current || !askingDigits) return
            askingDigits = false
            lastHeard = SystemClock.elapsedRealtime()
            say(State.Working("Waiting for the other phone to say yes…"))
            client.acceptConnection(id, payloads).addOnFailureListener { fail("The other phone went away.") }
        }

        fun refuse() {
            endpoint?.let { client.rejectConnection(it) }
            fail("The codes didn't match, so nothing was sent. Try again with the other phone close by.")
        }

        // -------------------------------------------------------- talking

        private val payloads = object : PayloadCallback() {
            override fun onPayloadReceived(id: String, payload: Payload) {
                if (!current || id != endpoint) return
                lastHeard = SystemClock.elapsedRealtime()
                payload.asStream()?.asInputStream()?.let { inbox.trySend(it) }
            }

            override fun onPayloadTransferUpdate(id: String, update: PayloadTransferUpdate) {
                if (!current || id != endpoint) return
                lastHeard = SystemClock.elapsedRealtime()
                when (update.status) {
                    PayloadTransferUpdate.Status.SUCCESS -> going.remove(update.payloadId)?.complete(true)
                    PayloadTransferUpdate.Status.FAILURE, PayloadTransferUpdate.Status.CANCELED -> {
                        going.remove(update.payloadId)?.complete(false)
                        fail("The connection dropped part-way. Try again: anything already in isn't added twice.")
                    }
                }
            }
        }

        private suspend fun talk(id: String) {
            val conversation = SyncConversation(
                mode = mode,
                me = SyncConversation.Me(pairing.device, displayName, AppDatabase.DATABASE_VERSION),
                keys = keys,
                household = household,
                pictures = pictures,
                link = link,
                now = System::currentTimeMillis,
                working = { say(State.Working(it)) },
            )
            conversation.begin()
            scope.launch {
                try {
                    deliver(id, conversation)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    fail("Something went wrong, so it stopped: ${error.message ?: error.javaClass.simpleName}")
                }
            }
            try {
                for (stream in inbox) {
                    busyHere = true
                    try {
                        stream.use { conversation.receive(it) }
                    } finally {
                        busyHere = false
                        lastHeard = SystemClock.elapsedRealtime()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (stopped: SyncConversation.Stopped) {
                // Let the other phone hear it from its own checks before the link goes.
                delay(PARTING_MILLIS)
                fail(stopped.message.orEmpty())
            } catch (error: Exception) {
                fail("Something went wrong, so it stopped: ${error.message ?: error.javaClass.simpleName}")
            }
        }

        /** Sends what the conversation has to say, each message gone before the next. */
        private suspend fun deliver(id: String, conversation: SyncConversation) {
            for (message in conversation.outbox) {
                val stream = try {
                    message.open()
                } catch (gone: FileNotFoundException) {
                    // A receipt deleted since the other phone asked for it.
                    continue
                }
                val payload = Payload.fromStream(stream)
                val gone = CompletableDeferred<Boolean>().also { going[payload.id] = it }
                client.sendPayload(id, payload).addOnFailureListener { fail("Couldn't send to the other phone. Try again with the two close together.") }
                if (!gone.await()) return
                if (message.last) {
                    finish(conversation)
                    return
                }
            }
        }

        private suspend fun finish(conversation: SyncConversation) {
            pairing.synced(System.currentTimeMillis())
            if (mode == Mode.PAIR_JOIN) household.adoptionFinished()
            val outcome = conversation.outcome
            say(
                State.Done(
                    when {
                        mode == Mode.PAIR_HOST -> "Paired. The other phone now has this household."
                        mode == Mode.PAIR_JOIN -> "Paired. This phone now has the household."
                        outcome == null || outcome.added + outcome.updated + outcome.deleted == 0 -> "Synced. Nothing had changed on the other phone."
                        else -> "Synced: ${outcome.added} added, ${outcome.updated} changed and ${outcome.deleted} deleted here."
                    },
                ),
            )
            // The other phone may still be putting things in: the link stays until it says it's done.
            withTimeoutOrNull(SILENT_MILLIS) { while (!conversation.otherFinished) delay(250) }
            delay(PARTING_MILLIS)
            end()
        }
    }

    private companion object {
        const val SERVICE_ID = "com.rhys.financetracker.sync"
        const val LOOKING_MILLIS = 2 * 60_000L
        const val SILENT_MILLIS = 3 * 60_000L
        const val PARTING_MILLIS = 3_000L
        const val ASK_TIMES = 5
        val PLAIN_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._ -]{0,200}")
    }
}
