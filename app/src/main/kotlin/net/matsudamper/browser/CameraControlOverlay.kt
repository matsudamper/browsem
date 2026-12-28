package net.matsudamper.browser

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import net.matsudamper.browser.camera.CameraControlState
import net.matsudamper.browser.resources.R as ResourcesR
import net.matsudamper.browser.ui.common.BrowserTheme

/**
 * @param zoomPosition 倍率の対数。どの倍率でも同じ操作量で同じ割合だけ拡大するように、対数で扱う
 */
@Stable
internal data class CameraControlUiState(
    val zoomLabel: String,
    val zoomPosition: Float,
    val zoomPositionRange: ClosedFloatingPointRange<Float>,
    val zoomSliderEnabled: Boolean,
    val switchFacingButtonVisible: Boolean,
    val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onZoomPositionChange(position: Float)
        fun onClickSwitchFacing()
    }
}

internal fun createCameraControlUiState(
    state: CameraControlState,
    pageCallbacks: GeckoBrowserTabUiState.PageCallbacks,
): CameraControlUiState {
    return CameraControlUiState(
        zoomLabel = String.format(Locale.ROOT, "%.1f×", state.zoom),
        zoomPosition = ln(state.zoom),
        zoomPositionRange = ln(state.minZoom)..ln(state.maxZoom),
        zoomSliderEnabled = state.minZoom < state.maxZoom,
        switchFacingButtonVisible = state.canSwitchFacing,
        callbacks = object : CameraControlUiState.Callbacks {
            override fun onZoomPositionChange(position: Float) {
                pageCallbacks.onChangeCameraZoom(exp(position))
            }

            override fun onClickSwitchFacing() {
                pageCallbacks.onSwitchCameraFacing()
            }
        },
    )
}

internal enum class CameraControlTestTags {
    ZoomButton,
    ZoomSlider,
    SwitchFacingButton,
    ;

    val testTag: String get() = "${CameraControlTestTags::class.java.name}#$name"
}

/** ページの操作を邪魔しないよう、普段は倍率だけを表示し、押したときに操作部を開く */
@Composable
internal fun CameraControlOverlay(
    uiState: CameraControlUiState,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    CameraControl(
        uiState = uiState,
        expanded = expanded,
        onClickZoom = { expanded = !expanded },
        modifier = modifier,
    )
}

@Composable
private fun CameraControl(
    uiState: CameraControlUiState,
    expanded: Boolean,
    onClickZoom: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (expanded) {
                if (uiState.switchFacingButtonVisible) {
                    IconButton(
                        onClick = uiState.callbacks::onClickSwitchFacing,
                        modifier = Modifier
                            .testTag(CameraControlTestTags.SwitchFacingButton.testTag)
                            .focusProperties { canFocus = false },
                    ) {
                        Icon(
                            painter = painterResource(ResourcesR.drawable.ic_flip_camera_android_24dp),
                            contentDescription = "前面と背面を切り替える",
                        )
                    }
                }
                Slider(
                    value = uiState.zoomPosition,
                    onValueChange = uiState.callbacks::onZoomPositionChange,
                    valueRange = uiState.zoomPositionRange,
                    enabled = uiState.zoomSliderEnabled,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .widthIn(max = 280.dp)
                        .padding(horizontal = 8.dp)
                        .testTag(CameraControlTestTags.ZoomSlider.testTag)
                        .semantics { contentDescription = "ズーム" },
                )
            }
            TextButton(
                onClick = onClickZoom,
                modifier = Modifier
                    .testTag(CameraControlTestTags.ZoomButton.testTag)
                    .focusProperties { canFocus = false },
            ) {
                Text(uiState.zoomLabel)
            }
        }
    }
}

@Preview(showBackground = true, heightDp = 160)
@Composable
private fun CameraControlPreview() {
    val uiState = CameraControlUiState(
        zoomLabel = "1.0×",
        zoomPosition = 0f,
        zoomPositionRange = ln(0.6f)..ln(10f),
        zoomSliderEnabled = true,
        switchFacingButtonVisible = true,
        callbacks = object : CameraControlUiState.Callbacks {
            override fun onZoomPositionChange(position: Float) = Unit
            override fun onClickSwitchFacing() = Unit
        },
    )
    BrowserTheme(darkTheme = false) {
        Box(Modifier.padding(8.dp)) {
            CameraControl(
                uiState = uiState,
                expanded = false,
                onClickZoom = {},
                modifier = Modifier.align(Alignment.TopEnd),
            )
            CameraControl(
                uiState = uiState,
                expanded = true,
                onClickZoom = {},
                modifier = Modifier.padding(top = 72.dp),
            )
        }
    }
}
