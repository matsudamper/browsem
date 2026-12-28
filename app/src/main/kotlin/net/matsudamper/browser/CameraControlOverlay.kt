package net.matsudamper.browser

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import net.matsudamper.browser.camera.CameraControlState
import net.matsudamper.browser.resources.R as ResourcesR
import net.matsudamper.browser.ui.common.BrowserTheme

@Stable
internal data class CameraControlUiState(
    val lensButtons: List<LensButton>,
    val switchFacingButtonVisible: Boolean,
    val callbacks: Callbacks,
) {
    @Stable
    data class LensButton(
        val label: String,
        val selected: Boolean,
        val listener: Listener,
    ) {
        interface Listener {
            fun onClick()
        }
    }

    interface Callbacks {
        fun onClickSwitchFacing()
    }
}

/** @return 選べるレンズも向きも無い場合は null */
internal fun createCameraControlUiState(
    state: CameraControlState,
    pageCallbacks: GeckoBrowserTabUiState.PageCallbacks,
): CameraControlUiState? {
    if (state.magnifications.size < 2 && !state.canSwitchFacing) return null
    return CameraControlUiState(
        lensButtons = state.magnifications.map { magnification ->
            CameraControlUiState.LensButton(
                label = formatMagnification(magnification),
                selected = magnification == state.selectedMagnification,
                listener = object : CameraControlUiState.LensButton.Listener {
                    override fun onClick() {
                        pageCallbacks.onSelectCameraMagnification(magnification)
                    }
                },
            )
        },
        switchFacingButtonVisible = state.canSwitchFacing,
        callbacks = object : CameraControlUiState.Callbacks {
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

internal enum class CameraControlTestTags {
    OpenButton,
    CloseButton,
    SwitchFacingButton,
    ;

    val testTag: String get() = "${CameraControlTestTags::class.java.name}#$name"
}

/** ページの操作を邪魔しないよう、押すまではボタンを 1 つだけ表示する */
@Composable
internal fun CameraControlOverlay(
    uiState: CameraControlUiState,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    CameraControl(
        uiState = uiState,
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier,
    )
}

@Composable
private fun CameraControl(
    uiState: CameraControlUiState,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
    ) {
        if (expanded) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (uiState.switchFacingButtonVisible) {
                    CameraControlIconButton(
                        iconRes = ResourcesR.drawable.ic_flip_camera_android_24dp,
                        contentDescription = "前面と背面を切り替える",
                        onClick = uiState.callbacks::onClickSwitchFacing,
                        modifier = Modifier.testTag(CameraControlTestTags.SwitchFacingButton.testTag),
                    )
                }
                Row(Modifier.selectableGroup()) {
                    uiState.lensButtons.forEach { button ->
                        LensButton(button)
                    }
                }
                CameraControlIconButton(
                    iconRes = ResourcesR.drawable.close_24dp,
                    contentDescription = "閉じる",
                    onClick = { onExpandedChange(false) },
                    modifier = Modifier.testTag(CameraControlTestTags.CloseButton.testTag),
                )
            }
        } else {
            CameraControlIconButton(
                iconRes = ResourcesR.drawable.ic_photo_camera_24dp,
                contentDescription = "カメラを切り替える",
                onClick = { onExpandedChange(true) },
                modifier = Modifier.testTag(CameraControlTestTags.OpenButton.testTag),
            )
        }
    }
}

@Composable
private fun CameraControlIconButton(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onClick,
        // Gecko の入力フォーカスを奪わない
        modifier = modifier.focusProperties { canFocus = false },
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
        )
    }
}

@Composable
private fun LensButton(button: CameraControlUiState.LensButton) {
    TextButton(
        onClick = button.listener::onClick,
        modifier = Modifier
            .size(48.dp)
            .semantics { selected = button.selected }
            .focusProperties { canFocus = false },
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.textButtonColors(
            containerColor = if (button.selected) MaterialTheme.colorScheme.primary else Color.Transparent,
            contentColor = if (button.selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        ),
    ) {
        Text(button.label)
    }
}

@Preview(showBackground = true, heightDp = 160)
@Composable
private fun CameraControlPreview() {
    val uiState = CameraControlUiState(
        lensButtons = listOf("0.6×", "1×", "3×").map { label ->
            CameraControlUiState.LensButton(
                label = label,
                selected = label == "1×",
                listener = object : CameraControlUiState.LensButton.Listener {
                    override fun onClick() = Unit
                },
            )
        },
        switchFacingButtonVisible = true,
        callbacks = object : CameraControlUiState.Callbacks {
            override fun onClickSwitchFacing() = Unit
        },
    )
    BrowserTheme(darkTheme = false) {
        Box(Modifier.padding(8.dp)) {
            CameraControl(
                uiState = uiState,
                expanded = false,
                onExpandedChange = {},
                modifier = Modifier.align(Alignment.TopEnd),
            )
            CameraControl(
                uiState = uiState,
                expanded = true,
                onExpandedChange = {},
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 72.dp),
            )
        }
    }
}
