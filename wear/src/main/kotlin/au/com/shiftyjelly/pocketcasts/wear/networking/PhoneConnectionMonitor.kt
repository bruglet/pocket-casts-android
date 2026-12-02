package au.com.shiftyjelly.pocketcasts.wear.networking

import android.content.Context
import androidx.core.net.toUri
import au.com.shiftyjelly.pocketcasts.coroutines.di.ApplicationScope
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import timber.log.Timber

/**
 * Monitors whether a paired phone running Pocket Casts is reachable.
 *
 * Uses the Wearable [CapabilityClient] with [CapabilityClient.FILTER_REACHABLE] so the
 * phone is detected over any transport (Bluetooth, Wi-Fi or cloud), rather than assuming
 * a Bluetooth connection.
 */
@Singleton
class PhoneConnectionMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val coroutineScope: CoroutineScope,
) {
    private val nodes = MutableStateFlow<Set<Node>?>(null)
    val reachablePhones = nodes.asStateFlow()

    // null means the capability has not been queried yet.
    val isPhoneConnected: StateFlow<Boolean?> = reachablePhones
        .map { it?.isNotEmpty() }
        .stateIn(coroutineScope, SharingStarted.Lazily, null)

    private val listener = CapabilityClient.OnCapabilityChangedListener { info ->
        nodes.value = info.nodes
    }

    init {
        Wearable.getCapabilityClient(context).addListener(
            listener,
            "wear://*/$CAPABILITY_NAME".toUri(),
            CapabilityClient.FILTER_LITERAL,
        )
        refresh()
    }

    fun refresh() {
        coroutineScope.launch {
            val previous = nodes.value
            try {
                val capabilityInfo = Wearable.getCapabilityClient(context)
                    .getCapability(CAPABILITY_NAME, CapabilityClient.FILTER_REACHABLE)
                    .await()
                nodes.compareAndSet(previous, capabilityInfo.nodes)
            } catch (e: Exception) {
                nodes.compareAndSet(previous, emptySet())
                Timber.e(e, "Failed to query phone capability")
            }
        }
    }

    companion object {
        private const val CAPABILITY_NAME = "pocket_casts_wear_listener"
    }
}
