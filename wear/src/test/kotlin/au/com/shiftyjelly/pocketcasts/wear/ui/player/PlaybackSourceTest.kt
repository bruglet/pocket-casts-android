package au.com.shiftyjelly.pocketcasts.wear.ui.player

import au.com.shiftyjelly.pocketcasts.wear.networking.PhoneConnectionMonitor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class PlaybackSourceTest {
    @Test
    fun `watch is the initial source and a new view model restores the selected source`() {
        val context = RuntimeEnvironment.getApplication()
        val connection = mock<PhoneConnectionMonitor>()
        val first = PhonePlaybackViewModel(context, connection)

        assertFalse(first.phoneMode.value)
        first.selectPhoneMode(true)
        assertTrue(PhonePlaybackViewModel(context, connection).phoneMode.value)
        first.selectPhoneMode(false)
        assertFalse(PhonePlaybackViewModel(context, connection).phoneMode.value)
    }
}
