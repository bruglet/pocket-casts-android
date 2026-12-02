package au.com.shiftyjelly.pocketcasts

import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol
import au.com.shiftyjelly.pocketcasts.shared.WatchPhoneCommunication
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class PocketCastsWearListenerService : WearableListenerService() {

    @Inject lateinit var watchPhoneCommunication: WatchPhoneCommunication.Phone

    @Inject lateinit var phonePlayback: WearPhonePlayback

    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray>? = if (path == PhonePlaybackProtocol.REQUEST_PATH) {
        phonePlayback.handleRequest(nodeId, request)
    } else {
        super.onRequest(nodeId, path, request)
    }

    override fun onMessageReceived(event: MessageEvent) {
        watchPhoneCommunication.handleMessage(event)
        super.onMessageReceived(event)
    }
}
