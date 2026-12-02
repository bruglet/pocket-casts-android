package au.com.shiftyjelly.pocketcasts.wear.ui.player

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Action
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Reply
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Request
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Result
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Snapshot
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.isCurrent
import au.com.shiftyjelly.pocketcasts.wear.networking.PhoneConnectionMonitor
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

@HiltViewModel
class PhonePlaybackViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val connection: PhoneConnectionMonitor,
) : ViewModel() {
    private val preferences = context.getSharedPreferences("wear_playback_mode", Context.MODE_PRIVATE)
    private val messages by lazy { Wearable.getMessageClient(context) }
    private val _phoneMode = MutableStateFlow(preferences.getBoolean("phone_mode", false))
    val phoneMode = _phoneMode.asStateFlow()

    private val _state = MutableStateFlow(PhonePlaybackUiState())
    val state = _state.asStateFlow()

    private val refresh = MutableStateFlow(0)
    private var observation: Job? = null
    private var command: Job? = null
    private var activeSession: Session? = null
    private var revision = Long.MIN_VALUE

    private data class Session(val node: String, val id: String = UUID.randomUUID().toString())

    fun selectPhoneMode(enabled: Boolean) {
        preferences.edit().putBoolean("phone_mode", enabled).apply()
        _phoneMode.value = enabled
    }

    fun startObserving() {
        observation?.cancel()
        observation = viewModelScope.launch {
            combine(connection.reachablePhones, refresh) { nodes, _ -> nodes }
                .collectLatest { nodes ->
                    val node = nodes?.sortedWith(compareByDescending<Node> { it.isNearby }.thenBy { it.id })?.firstOrNull()
                    if (node == null) {
                        _state.value = _state.value.disconnected().copy(connecting = nodes == null, busy = false)
                    } else {
                        observe(Session(node.id))
                    }
                }
        }
    }

    fun stopObserving() {
        observation?.cancel()
        command?.cancel()
        activeSession = null
        _state.value = PhonePlaybackUiState()
    }

    fun retry() {
        connection.refresh()
        refresh.value += 1
    }

    fun setPlaying(play: Boolean) = control(if (play) Action.PLAY else Action.PAUSE)

    fun control(action: Action, episodeId: String? = null, value: Int? = null) {
        val session = activeSession ?: return
        val episode = episodeId ?: _state.value.snapshot?.episodeId ?: return
        if (!_state.value.connected || _state.value.busy) return
        _state.value = _state.value.copy(busy = true, commandFailed = false)
        command = viewModelScope.launch {
            val reply = request(session, action, episode, value = value)
            if (activeSession != session) return@launch
            if (reply == null || reply.result == Result.INVALID_REQUEST) {
                _state.value = _state.value.disconnected().copy(commandFailed = true)
                val fresh = request(session, Action.SUBSCRIBE)
                if (fresh != null) receive(session, fresh)
            } else {
                receive(session, reply)
                if (reply.result != Result.OK) {
                    _state.value = _state.value.copy(commandFailed = true)
                }
            }
            if (activeSession == session) _state.value = _state.value.copy(busy = false)
        }
    }

    suspend fun readVolume() {
        val session = activeSession ?: return
        val reply = request(session, Action.GET_VOLUME) ?: return
        if (activeSession == session && !_state.value.busy && reply.volume != null) {
            _state.value = _state.value.copy(volume = reply.volume)
        }
    }

    suspend fun browse(library: PhonePlaybackProtocol.Library, id: String?, offset: Int): Reply? {
        val session = activeSession ?: return null
        return request(session, Action.BROWSE, id, library, offset)?.takeIf { activeSession == session }
    }

    suspend fun requestEpisode(action: Action, episodeId: String, value: Int? = null): Reply? {
        val session = activeSession ?: return null
        val reply = request(session, action, episodeId, value = value)?.takeIf { activeSession == session }
        if (reply?.result == Result.ACCESS_REQUIRED) receive(session, reply)
        return reply
    }

    private suspend fun observe(session: Session) {
        activeSession = session
        revision = Long.MIN_VALUE
        _state.value = _state.value.disconnected().copy(connecting = true, accessRequired = false, busy = false, commandFailed = false)
        val rpc = MessageClient.RpcService { nodeId, path, bytes ->
            val reply = PhonePlaybackProtocol.decodeReply(bytes)
            if (nodeId == session.node && path == PhonePlaybackProtocol.UPDATE_PATH && reply?.sessionId == session.id) {
                viewModelScope.launch { receive(session, reply) }
                Tasks.forResult(byteArrayOf(1))
            } else {
                Tasks.forResult(byteArrayOf(0))
            }
        }

        var subscribed = false
        try {
            val registered = withTimeoutOrNull(5_000) {
                messages.addRpcService(rpc, PhonePlaybackProtocol.UPDATE_PATH).await()
                true
            } ?: false
            if (registered) {
                subscribed = true
                val initial = request(session, Action.SUBSCRIBE)
                if (initial != null) receive(session, initial)
            }
            if (activeSession == session) _state.value = _state.value.copy(connecting = false)
            awaitCancellation()
        } catch (exception: ApiException) {
            Timber.d(exception, "Phone playback listener unavailable")
            if (activeSession == session) _state.value = _state.value.copy(connecting = false)
        } finally {
            messages.removeRpcService(rpc)
            if (subscribed) {
                val bytes = PhonePlaybackProtocol.encode(Request(Action.UNSUBSCRIBE, session.id))
                messages.sendRequest(session.node, PhonePlaybackProtocol.REQUEST_PATH, bytes)
            }
            if (activeSession == session) {
                activeSession = null
                command?.cancel()
                _state.value = _state.value.disconnected().copy(busy = false)
            }
        }
    }

    private fun receive(session: Session, reply: Reply) {
        if (activeSession != session || !reply.isCurrent(session.id, revision)) return
        reply.snapshot?.let { revision = it.revision }
        _state.value = _state.value.withReply(reply, SystemClock.elapsedRealtime())
    }

    private suspend fun request(
        session: Session,
        action: Action,
        episode: String? = null,
        library: PhonePlaybackProtocol.Library? = null,
        offset: Int = 0,
        value: Int? = null,
    ): Reply? = try {
        withTimeoutOrNull(10_000) {
            val payload = PhonePlaybackProtocol.encode(Request(action, session.id, episode, library, offset, value))
            val bytes = messages.sendRequest(session.node, PhonePlaybackProtocol.REQUEST_PATH, payload).await()
            withContext(Dispatchers.Default) {
                PhonePlaybackProtocol.decodeReply(bytes)?.takeIf { it.sessionId == session.id }
            }
        }
    } catch (exception: ApiException) {
        Timber.d(exception, "Phone playback request unavailable")
        null
    }
}

data class PhonePlaybackUiState(
    val snapshot: Snapshot? = null,
    val receivedAtMs: Long = 0,
    val connecting: Boolean = true,
    val connected: Boolean = false,
    val busy: Boolean = false,
    val accessRequired: Boolean = false,
    val commandFailed: Boolean = false,
    val volume: PhonePlaybackProtocol.Volume? = null,
) {
    val canControl: Boolean
        get() = connected && !busy && snapshot?.episodeId != null

    fun withReply(reply: Reply, receivedAt: Long): PhonePlaybackUiState = when {
        reply.result == Result.ACCESS_REQUIRED -> PhonePlaybackUiState(connecting = false, accessRequired = true)

        reply.snapshot != null -> copy(
            snapshot = reply.snapshot,
            receivedAtMs = receivedAt,
            connecting = false,
            connected = true,
            accessRequired = false,
            volume = reply.volume ?: volume,
        )

        else -> copy(connecting = false, connected = false)
    }

    fun disconnected(now: Long = SystemClock.elapsedRealtime()): PhonePlaybackUiState = copy(snapshot = snapshot?.copy(positionMs = positionAt(now)), connected = false)

    fun positionAt(nowMs: Long): Int {
        val episode = snapshot ?: return 0
        val advancing = connected && episode.status == PhonePlaybackProtocol.Status.PLAYING
        val elapsedMs = if (advancing) (nowMs - receivedAtMs).coerceAtLeast(0) else 0
        return (episode.positionMs + elapsedMs * episode.speed).toInt().coerceIn(0, episode.durationMs.coerceAtLeast(0))
    }
}
