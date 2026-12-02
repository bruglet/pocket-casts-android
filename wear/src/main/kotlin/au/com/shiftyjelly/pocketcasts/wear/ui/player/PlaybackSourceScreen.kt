package au.com.shiftyjelly.pocketcasts.wear.ui.player

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import au.com.shiftyjelly.pocketcasts.wear.ui.component.ScreenHeaderChip
import au.com.shiftyjelly.pocketcasts.wear.ui.component.WatchListChip
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.rememberResponsiveColumnState
import au.com.shiftyjelly.pocketcasts.images.R as IR
import au.com.shiftyjelly.pocketcasts.localization.R as LR

object PlaybackSourceScreen {
    const val ROUTE = "wear_playback_source"
}

@DrawableRes
internal fun playSourceIcon(phoneMode: Boolean): Int = if (phoneMode) IR.drawable.wear_play_source_phone else IR.drawable.wear_play_source_watch

@Composable
fun PlaybackSourceScreen(
    phoneMode: Boolean,
    onSelect: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    ScalingLazyColumn(columnState = rememberResponsiveColumnState(), modifier = modifier) {
        item { ScreenHeaderChip(LR.string.wear_playback_source) }
        item {
            WatchListChip(
                title = stringResource(LR.string.wear_phone_playback_phone),
                secondaryLabel = if (phoneMode) stringResource(LR.string.wear_playback_source_selected) else null,
                iconRes = playSourceIcon(phoneMode = true),
                onClick = { onSelect(true) },
            )
        }
        item {
            WatchListChip(
                title = stringResource(LR.string.wear_phone_playback_watch),
                secondaryLabel = if (!phoneMode) stringResource(LR.string.wear_playback_source_selected) else null,
                iconRes = playSourceIcon(phoneMode = false),
                onClick = { onSelect(false) },
            )
        }
    }
}
