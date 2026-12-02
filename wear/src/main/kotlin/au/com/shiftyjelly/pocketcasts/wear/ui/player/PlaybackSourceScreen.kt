package au.com.shiftyjelly.pocketcasts.wear.ui.player

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.Divider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import au.com.shiftyjelly.pocketcasts.models.to.RefreshState
import au.com.shiftyjelly.pocketcasts.models.type.SignInState
import au.com.shiftyjelly.pocketcasts.wear.ui.authentication.RequirePlusViewModel
import au.com.shiftyjelly.pocketcasts.wear.ui.component.LoadingSpinner
import au.com.shiftyjelly.pocketcasts.wear.ui.component.ScreenHeaderChip
import au.com.shiftyjelly.pocketcasts.wear.ui.component.WatchListChip
import au.com.shiftyjelly.pocketcasts.wear.ui.formatRefreshTime
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.rememberResponsiveColumnState
import au.com.shiftyjelly.pocketcasts.images.R as IR
import au.com.shiftyjelly.pocketcasts.localization.R as LR
import au.com.shiftyjelly.pocketcasts.ui.R as UR

object PlaybackSourceScreen {
    const val ROUTE = "wear_playback_source"
}

@DrawableRes
internal fun playSourceIcon(phoneMode: Boolean): Int = if (phoneMode) IR.drawable.wear_play_source_phone else IR.drawable.wear_play_source_watch

@Composable
fun PlaybackSourceScreen(
    phoneMode: Boolean,
    signInState: SignInState,
    accountRefreshing: Boolean,
    dataRefreshState: RefreshState?,
    onSelect: (Boolean) -> Unit,
    onRefreshAccount: () -> Unit,
    onRefreshData: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: RequirePlusViewModel = hiltViewModel(),
) {
    val watchAvailable = signInState.isSignedInAsPlusOrPatron
    LaunchedEffect(watchAvailable) {
        if (!watchAvailable) viewModel.onShown()
    }

    ScalingLazyColumn(columnState = rememberResponsiveColumnState(), modifier = modifier) {
        item { ScreenHeaderChip(LR.string.wear_playback_source) }
        item {
            PlaySourceChip(LR.string.wear_phone_playback_phone, playSourceIcon(true), phoneMode, onClick = { onSelect(true) })
        }
        item {
            PlaySourceChip(
                title = LR.string.wear_phone_playback_watch,
                icon = playSourceIcon(false),
                selected = !phoneMode,
                plusOnly = !watchAvailable,
                onClick = { onSelect(false) },
            )
        }
        if (watchAvailable) {
            item { SourceFooter(stringResource(LR.string.wear_play_source_output)) }
            item {
                WatchListChip(
                    title = stringResource(LR.string.wear_play_source_refresh_data),
                    iconRes = IR.drawable.ic_retry,
                    onClick = onRefreshData,
                )
            }
            item {
                val status = when (dataRefreshState) {
                    is RefreshState.Success -> {
                        val timeText = formatRefreshTime(dataRefreshState.date, LocalContext.current)
                        stringResource(LR.string.profile_last_refresh_at, timeText)
                    }

                    RefreshState.Refreshing -> stringResource(LR.string.profile_refreshing)

                    is RefreshState.Failed -> stringResource(LR.string.profile_refresh_failed)

                    RefreshState.Never, null -> stringResource(LR.string.profile_refreshed_never)
                }
                SourceFooter(status)
            }
        }
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Icon(
                    painterResource(if (watchAvailable) IR.drawable.ic_profile_badge else IR.drawable.ic_profile_circle_solid),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
                Column {
                    if (signInState is SignInState.SignedIn) {
                        Text(
                            stringResource(LR.string.profile_signed_in_as),
                            color = MaterialTheme.colors.onSecondary,
                            style = MaterialTheme.typography.caption2,
                        )
                    }
                    Text(
                        (signInState as? SignInState.SignedIn)?.email ?: stringResource(LR.string.wear_play_source_signed_out),
                        style = MaterialTheme.typography.body2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (signInState.isSignedOut) {
            item { SourceFooter(stringResource(LR.string.wear_play_source_sign_in)) }
        }
        if (!watchAvailable) {
            item {
                Chip(
                    onClick = onRefreshAccount,
                    enabled = !accountRefreshing,
                    label = { Text(stringResource(LR.string.wear_play_source_refresh_account)) },
                    icon = {
                        if (accountRefreshing) {
                            LoadingSpinner(Modifier.size(24.dp))
                        } else {
                            Icon(
                                painter = painterResource(IR.drawable.ic_retry),
                                contentDescription = null,
                                tint = MaterialTheme.colors.onPrimary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    },
                    colors = ChipDefaults.secondaryChipColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item { SourceFooter(stringResource(LR.string.wear_play_source_refresh_info)) }
            item { PlusFooterDivider() }
            item {
                Image(
                    painter = painterResource(IR.drawable.plus_logo),
                    contentDescription = stringResource(LR.string.pocket_casts_plus),
                    modifier = Modifier.height(22.dp),
                )
            }
            item { PlusFooterDivider() }
            item { SourceFooter(stringResource(LR.string.wear_play_source_plus_info)) }
        }
    }
}

@Composable
private fun PlaySourceChip(
    @StringRes title: Int,
    @DrawableRes icon: Int,
    selected: Boolean,
    plusOnly: Boolean = false,
    onClick: () -> Unit,
) {
    Chip(
        onClick = onClick,
        enabled = !plusOnly,
        label = {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(title))
                    if (plusOnly) {
                        val gold = colorResource(UR.color.plus_gold)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(painterResource(IR.drawable.ic_plus), contentDescription = null, tint = gold, modifier = Modifier.size(12.dp))
                            Text(stringResource(LR.string.wear_play_source_plus_only), color = gold, style = MaterialTheme.typography.caption2)
                        }
                    }
                }
                if (selected) {
                    Image(
                        painter = painterResource(IR.drawable.wear_play_source_selected),
                        contentDescription = stringResource(LR.string.wear_playback_source_selected),
                    )
                }
            }
        },
        icon = { Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(24.dp)) },
        colors = ChipDefaults.secondaryChipColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SourceFooter(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colors.onSecondary,
        style = MaterialTheme.typography.caption1,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp),
    )
}

@Composable
private fun PlusFooterDivider() {
    Divider(
        color = MaterialTheme.colors.onSecondary.copy(alpha = 0.24f),
        modifier = Modifier.padding(horizontal = 14.dp),
    )
}
