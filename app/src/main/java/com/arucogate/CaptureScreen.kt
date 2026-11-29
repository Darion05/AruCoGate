package com.arucogate

import android.widget.Toast
import androidx.camera.view.LifecycleCameraController
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun CaptureScreen(
    controller: LifecycleCameraController,
    liveFrame: FrameMarkers?,
    shutterEnabled: Boolean,
    onShutter: () -> Unit,
    modifier: Modifier = Modifier,
    /** The last capture failed: what failed and what to do (P8A-UR-05). Null when there is nothing to show. */
    notice: DetectionProblem? = null,
    onDismissNotice: () -> Unit = {}
) {
    Box(modifier.fillMaxSize()) {
        CameraPreview(controller = controller, modifier = Modifier.fillMaxSize())
        ArucoOverlay(frame = liveFrame, modifier = Modifier.fillMaxSize())

        // The capture conditions (P8A-UR-04) can be closed so they do not hide the board; the "i" button in the
        // top-left corner brings them back.
        var showTips by rememberSaveable { mutableStateOf(true) }
        if (showTips) {
            CaptureConditionsCard(
                onDismiss = { showTips = false },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(12.dp)
                    .fillMaxWidth()
            )
        } else {
            // A normal tap shows the tips again. Holding the icon for 5 seconds toggles developer mode (DeveloperMode.kt).
            val context = LocalContext.current
            val hold = remember { DeveloperHold(DeveloperMode.instance) }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(12.dp)
                    .size(40.dp)
                    .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        onClick(label = "Show photo tips") { showTips = true; true }
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown()
                            hold.pressed()
                            var up: Any? = null
                            val finished = withTimeoutOrNull(DeveloperMode.HOLD_MS) {
                                up = waitForUpOrCancellation()
                                true
                            }
                            if (finished == null) {
                                // Still held after 5 seconds: toggle once, then wait for the release without acting on it.
                                hold.holdElapsed()?.let { Toast.makeText(context, DeveloperMode.toastText(it), Toast.LENGTH_SHORT).show() }
                                waitForUpOrCancellation()
                                hold.cancelled()
                            } else if (up == null) {
                                hold.cancelled()
                            } else if (hold.released()) {
                                showTips = true
                            }
                        }
                    }
            ) {
                Icon(Icons.Outlined.Info, contentDescription = "Show photo tips", tint = Color.White)
            }
        }

        if (notice != null) {
            Column(
                Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(notice.message, color = MaterialTheme.colorScheme.onErrorContainer, fontWeight = FontWeight.Bold)
                Text(notice.nextAction, color = MaterialTheme.colorScheme.onErrorContainer)
                TextButton(onClick = onDismissNotice, modifier = Modifier.align(Alignment.End)) { Text("OK") }
            }
        }

        // The shutter stays on the phone's own bottom edge, where the thumb expects it in portrait, whichever way the
        // phone is turned: the screen's right edge when the phone is turned counter-clockwise (rotation 1), the left edge
        // when turned clockwise (3), the top when upside down (2).
        val rotation = rememberDisplayRotation()
        ShutterButton(
            enabled = shutterEnabled,
            onClick = onShutter,
            modifier = when (rotation) {
                1 -> Modifier.align(AbsoluteAlignment.CenterRight).navigationBarsPadding().padding(end = 32.dp)
                3 -> Modifier.align(AbsoluteAlignment.CenterLeft).navigationBarsPadding().padding(start = 32.dp)
                2 -> Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 32.dp)
                else -> Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 32.dp)
            }
        )
    }
}

@Composable
private fun CaptureConditionsCard(onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "For a good photo",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Close, contentDescription = "Close photo tips", tint = Color.White)
            }
        }
        CAPTURE_TIPS.forEach {
            Text("• $it", color = Color.White, style = MaterialTheme.typography.bodySmall)
        }
        Text("Wire layout", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        LAYOUT_TIPS.forEach {
            Text("• $it", color = Color.White, style = MaterialTheme.typography.bodySmall)
        }
    }
}
