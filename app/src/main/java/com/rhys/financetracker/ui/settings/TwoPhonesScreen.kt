package com.rhys.financetracker.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rhys.financetracker.core.time.DateUtils
import com.rhys.financetracker.data.sync.PhoneSync
import com.rhys.financetracker.data.sync.SyncPairing
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

@HiltViewModel
class TwoPhonesViewModel @Inject constructor(
    private val sync: PhoneSync,
    private val pairing: SyncPairing,
) : ViewModel() {
    val state = sync.state

    /** Read each time: it changes as pairing finishes. */
    fun paired(): SyncPairing.Paired? = pairing.paired

    fun start(mode: PhoneSync.Mode) = sync.start(mode)
    fun stop() = sync.stop()
    fun digitsMatch() = sync.digitsMatch()
    fun digitsDiffer() = sync.digitsDiffer()
    fun forget() {
        sync.stop()
        pairing.forget()
    }

    override fun onCleared() {
        sync.stop()
    }
}

/** The permissions Nearby needs on this version of Android. */
private fun syncPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 33 -> arrayOf(
        Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.NEARBY_WIFI_DEVICES,
    )
    Build.VERSION.SDK_INT >= 31 -> arrayOf(
        Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.BLUETOOTH_SCAN,
        // Android 12 ignores a request for precise location on its own.
        Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION,
    )
    else -> arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
}

/**
 * Settings → Two phones: pair once, then sync whenever the two phones are
 * together.
 */
@Composable
fun TwoPhonesScreen(
    onBack: () -> Unit,
    viewModel: TwoPhonesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    // Re-read when a sync or pairing finishes.
    val paired = remember(state) { viewModel.paired() }
    var waitingToStart by remember { mutableStateOf<PhoneSync.Mode?>(null) }
    var confirmJoin by remember { mutableStateOf(false) }
    var confirmForget by remember { mutableStateOf(false) }
    var permissionNote by remember { mutableStateOf<String?>(null) }

    val askPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val mode = waitingToStart
        waitingToStart = null
        if (results.values.all { it } && mode != null) {
            permissionNote = null
            viewModel.start(mode)
        } else {
            permissionNote = "The phones can't find each other without these. Allow them, then tap again."
        }
    }

    fun begin(mode: PhoneSync.Mode) {
        val missing = syncPermissions().filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            viewModel.start(mode)
        } else {
            waitingToStart = mode
            askPermissions.launch(missing.toTypedArray())
        }
    }

    SettingsSubScreen(title = "Two phones", onBack = onBack, snackbarHostState = snackbarHostState) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                text = "Keep both your phones up to date with each other. Hold them near each other, open this page on " +
                    "both, with Bluetooth and Wi-Fi on. They talk straight to each other, so nothing goes through the " +
                    "internet, and it's all encrypted so that only your two phones can read it. Pictures of receipts " +
                    "come across too.",
                style = MaterialTheme.typography.bodyMedium,
            )

            when (val now = state) {
                is PhoneSync.State.Looking -> Busy(
                    when (now.mode) {
                        PhoneSync.Mode.SYNC -> "Looking for the other phone… Open Two phones on it and tap Sync now."
                        PhoneSync.Mode.PAIR_HOST -> "Waiting for the other phone… On it, open Two phones and tap Take the other phone's."
                        PhoneSync.Mode.PAIR_JOIN -> "Looking for the other phone… On it, open Two phones and tap This phone has our money."
                    },
                ) { viewModel.stop() }
                is PhoneSync.State.Working -> Busy(now.what) { viewModel.stop() }
                is PhoneSync.State.Done -> Note(now.summary, ok = true)
                is PhoneSync.State.Failed -> Note(now.reason, ok = false)
                else -> Unit
            }
            permissionNote?.let { Note(it, ok = false) }

            val busy = state is PhoneSync.State.Looking || state is PhoneSync.State.Working || state is PhoneSync.State.Confirm
            // A phone that goes to sleep part-way drops the link.
            val view = LocalView.current
            DisposableEffect(busy) {
                view.keepScreenOn = busy
                onDispose { view.keepScreenOn = false }
            }
            if (paired != null) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Paired with ${paired.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                        Text(
                            text = paired.lastSyncAt?.let { "Last synced " + lastSynced(it) } ?: "Not synced yet",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = { begin(PhoneSync.Mode.SYNC) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                            Text("Sync now")
                        }
                        Text(
                            text = "Each phone gets what the other added, changed or deleted. If you both changed the same payment, the later change is kept.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = { confirmForget = true }, enabled = !busy) { Text("Stop syncing with this phone") }
                    }
                }
            } else {
                Text("Pair the phones", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                Text(
                    text = "Once, to start: on the phone with your household's money, tap the first button; on the other, the second. " +
                        "The other phone's own records are replaced — a copy is kept, to put back from Backup and restore.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = { begin(PhoneSync.Mode.PAIR_HOST) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("This phone has our money")
                }
                OutlinedButton(onClick = { confirmJoin = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Take the other phone's")
                }
            }
        }
    }

    (state as? PhoneSync.State.Confirm)?.let { confirm ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Do both phones show this code?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(confirm.digits, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                    Text("Look at both screens. The other phone says it's ${confirm.otherName}, and should show exactly the same six digits. If it doesn't, say No: nothing has been sent.")
                }
            },
            confirmButton = { TextButton(onClick = viewModel::digitsMatch) { Text("Yes, the same") } },
            dismissButton = { TextButton(onClick = viewModel::digitsDiffer) { Text("No") } },
        )
    }

    if (confirmJoin) {
        AlertDialog(
            onDismissRequest = { confirmJoin = false },
            title = { Text("Replace this phone's records?") },
            text = {
                Text(
                    "This phone takes the other phone's household: its people, accounts, payments, budget and receipts. " +
                        "What's on this phone now is replaced. A copy is kept first, and Backup and restore can put it back for a week — that also stops the two phones syncing.",
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmJoin = false; begin(PhoneSync.Mode.PAIR_JOIN) }) { Text("Take the other phone's") }
            },
            dismissButton = { TextButton(onClick = { confirmJoin = false }) { Text("Cancel") } },
        )
    }

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Stop syncing?") },
            text = { Text("Both phones keep everything they have now. To sync again you'll pair them again, from the phone that should keep its records.") },
            confirmButton = { TextButton(onClick = { confirmForget = false; viewModel.forget() }) { Text("Stop syncing") } },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Busy(text: String, onCancel: (() -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        CircularProgressIndicator(modifier = Modifier.padding(4.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        onCancel?.let { TextButton(onClick = it) { Text("Stop") } }
    }
}

@Composable
private fun Note(text: String, ok: Boolean) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

private fun lastSynced(at: Long): String {
    val date = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    return when (date) {
        DateUtils.today() -> "today"
        DateUtils.today().minusDays(1) -> "yesterday"
        else -> "on " + DateUtils.formatShort(date)
    }
}
