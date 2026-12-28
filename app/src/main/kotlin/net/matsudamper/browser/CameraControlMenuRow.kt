package net.matsudamper.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import net.matsudamper.browser.camera.CameraControlState
import net.matsudamper.browser.resources.R as ResourcesR

@Stable
internal data class CameraControlUiState(
    val magnificationLabel: String,
    val magnificationVisible: Boolean,
    val zoomOutButtonEnabled: Boolean,
    val zoomInButtonEnabled: Boolean,
    val switchFacingButtonVisible: Boolean,
    val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onClickZoomOut()
        fun onClickZoomIn()
        fun onClickSwitchFacing()
    }
}

/** @return 選べるレンズも向きも無い場合は null */
internal fun createCameraControlUiState(
    state: CameraControlState,
    pageCallbacks: GeckoBrowserTabUiState.PageCallbacks,
): CameraControlUiState? {
    val hasMultipleLenses = state.magnifications.size >= 2
    if (!hasMultipleLenses && !state.canSwitchFacing) return null
    val widerMagnification = state.magnifications.lastOrNull { it < state.selectedMagnification }
    val narrowerMagnification = state.magnifications.firstOrNull { it > state.selectedMagnification }
    return CameraControlUiState(
        magnificationLabel = formatMagnification(state.selectedMagnification),
        magnificationVisible = hasMultipleLenses,
        zoomOutButtonEnabled = widerMagnification != null,
        zoomInButtonEnabled = narrowerMagnification != null,
        switchFacingButtonVisible = state.canSwitchFacing,
        callbacks = object : CameraControlUiState.Callbacks {
            override fun onClickZoomOut() {
                if (widerMagnification != null) pageCallbacks.onSelectCameraMagnification(widerMagnification)
            }

            override fun onClickZoomIn() {
                if (narrowerMagnification != null) pageCallbacks.onSelectCameraMagnification(narrowerMagnification)
            }

            override fun onClickSwitchFacing() {
                pageCallbacks.onSwitchCameraFacing()
            }
        },
    )
}

/** 焦点距離から求めた 2.9 倍のような値を、カメラアプリと同じ「3×」の表記に揃える */
internal fun formatMagnification(magnification: Float): String {
    val rounded = magnification.roundToInt()
    return if (rounded >= 1 && abs(magnification - rounded) <= rounded * 0.05f) {
        "$rounded×"
    } else {
        String.format(Locale.ROOT, "%.1f×", magnification)
    }
}

@Composable
internal fun CameraControlMenuRow(
    uiState: CameraControlUiState,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "カメラ",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 8.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (uiState.switchFacingButtonVisible) {
                IconButton(
                    onClick = uiState.callbacks::onClickSwitchFacing,
                    modifier = Modifier.testTag(BrowserToolbarMenuTestTags.CameraSwitchFacingButton.testTag),
                ) {
                    Icon(
                        painter = painterResource(ResourcesR.drawable.ic_flip_camera_android_24dp),
                        contentDescription = "前面と背面を切り替える",
                    )
                }
            }
            if (uiState.magnificationVisible) {
                IconButton(
                    onClick = uiState.callbacks::onClickZoomOut,
                    enabled = uiState.zoomOutButtonEnabled,
                    modifier = Modifier.testTag(BrowserToolbarMenuTestTags.CameraZoomOutButton.testTag),
                ) {
                    Icon(
                        painter = painterResource(ResourcesR.drawable.ic_remove_24dp),
                        contentDescription = "カメラを広角にする",
                    )
                }
                Text(
                    text = uiState.magnificationLabel,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.widthIn(min = 40.dp),
                )
                IconButton(
                    onClick = uiState.callbacks::onClickZoomIn,
                    enabled = uiState.zoomInButtonEnabled,
                    modifier = Modifier.testTag(BrowserToolbarMenuTestTags.CameraZoomInButton.testTag),
                ) {
                    Icon(
                        painter = painterResource(ResourcesR.drawable.ic_add_24dp),
                        contentDescription = "カメラを望遠にする",
                    )
                }
            }
        }
    }
}
