package com.pdflab.app.ui.components

import androidx.camera.core.Camera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pdflab.app.R
import kotlinx.coroutines.delay
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Guarantees the device flashlight/torch is turned off whenever the hosting composable
 * pauses, stops, or leaves composition, preventing a stuck-on flashlight across screen
 * transitions or app backgrounding.
 */
@Composable
fun CameraTorchLifecycleGuard(
    camera: Camera?,
    onForceTorchOff: () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestCamera by rememberUpdatedState(camera)
    val latestForceOff by rememberUpdatedState(onForceTorchOff)

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                runCatching { latestCamera?.cameraControl?.enableTorch(false) }
                latestForceOff()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { latestCamera?.cameraControl?.enableTorch(false) }
            latestForceOff()
        }
    }
}

/**
 * Reusable pro camera gesture + HUD overlay for CameraX previews:
 * - Single tap: AF + AE metering via [PreviewView.getMeteringPointFactory] with animated focus ring.
 * - Exposure compensation slider shown after tapping to focus, auto-fading after inactivity.
 * - Two-finger pinch-to-zoom clamped to [Camera.getCameraInfo] zoom bounds with zoom indicator badge.
 */
@Composable
fun ProCameraInteractiveOverlay(
    camera: Camera?,
    previewView: PreviewView?,
    modifier: Modifier = Modifier
) {
    val latestCamera by rememberUpdatedState(camera)
    val latestPreviewView by rememberUpdatedState(previewView)

    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusTriggerId by remember { mutableIntStateOf(0) }
    val focusScale = remember { Animatable(1.35f) }
    val focusAlpha = remember { Animatable(0f) }

    var showExposureBar by remember { mutableStateOf(false) }
    var exposureInteractionTick by remember { mutableIntStateOf(0) }
    var exposureIndex by remember { mutableIntStateOf(0) }

    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var showZoomBadge by remember { mutableStateOf(false) }
    var zoomInteractionTick by remember { mutableIntStateOf(0) }

    // Sync initial exposure & zoom whenever camera instance rebinds
    LaunchedEffect(camera) {
        val cam = camera ?: return@LaunchedEffect
        exposureIndex = cam.cameraInfo.exposureState.exposureCompensationIndex
        zoomRatio = cam.cameraInfo.zoomState.value?.zoomRatio ?: 1f
    }

    // Animate focus ring on tap
    LaunchedEffect(focusTriggerId) {
        if (focusTriggerId == 0 || focusPoint == null) return@LaunchedEffect
        focusScale.snapTo(1.38f)
        focusAlpha.snapTo(1f)
        focusScale.animateTo(1f, animationSpec = tween(durationMillis = 200))
        delay(900)
        focusAlpha.animateTo(0f, animationSpec = tween(durationMillis = 280))
        focusPoint = null
    }

    // Auto-fade exposure slider after 3.5 seconds of inactivity
    LaunchedEffect(exposureInteractionTick, showExposureBar) {
        if (!showExposureBar) return@LaunchedEffect
        delay(3500)
        showExposureBar = false
    }

    // Auto-fade zoom pill after 2.2 seconds when back at 1x
    LaunchedEffect(zoomInteractionTick, showZoomBadge) {
        if (!showZoomBadge) return@LaunchedEffect
        delay(2200)
        if (zoomRatio <= 1.05f) {
            showZoomBadge = false
        }
    }

    Box(modifier = modifier) {
        // Base gesture surface (beneath HUD controls so slider/pill clicks never re-trigger focus)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        var movedTooFarForTap = false
                        var hadMultiTouch = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressedChanges = event.changes.filter { it.pressed }
                            if (pressedChanges.size >= 2) {
                                hadMultiTouch = true
                                val zoomChange = event.calculateZoom()
                                if (zoomChange != 1f) {
                                    val cam = latestCamera
                                    val zState = cam?.cameraInfo?.zoomState?.value
                                    if (cam != null && zState != null) {
                                        val nextZoom = (zState.zoomRatio * zoomChange)
                                            .coerceIn(zState.minZoomRatio, zState.maxZoomRatio)
                                        cam.cameraControl.setZoomRatio(nextZoom)
                                        zoomRatio = nextZoom
                                        showZoomBadge = true
                                        zoomInteractionTick++
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                            } else if (pressedChanges.size == 1 && !hadMultiTouch) {
                                val dist = hypot(
                                    pressedChanges[0].position.x - startPos.x,
                                    pressedChanges[0].position.y - startPos.y
                                )
                                if (dist > 24f) {
                                    movedTooFarForTap = true
                                }
                            }
                            if (event.changes.none { it.pressed }) break
                        }

                        if (!hadMultiTouch && !movedTooFarForTap) {
                            val cam = latestCamera
                            val pv = latestPreviewView
                            if (cam != null && pv != null) {
                                val meteringPoint = pv.meteringPointFactory.createPoint(startPos.x, startPos.y)
                                val action = FocusMeteringAction.Builder(
                                    meteringPoint,
                                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                                )
                                    .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                    .build()
                                runCatching { cam.cameraControl.startFocusAndMetering(action) }

                                focusPoint = startPos
                                focusTriggerId++

                                val expState = cam.cameraInfo.exposureState
                                if (expState.isExposureCompensationSupported &&
                                    expState.exposureCompensationRange.lower < expState.exposureCompensationRange.upper
                                ) {
                                    exposureIndex = expState.exposureCompensationIndex
                                    showExposureBar = true
                                    exposureInteractionTick++
                                }
                            }
                        }
                    }
                }
        )

        // Animated Focus Ring
        val activeFocus = focusPoint
        if (activeFocus != null && focusAlpha.value > 0.01f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = 34.dp.toPx() * focusScale.value
                val color = Color(0xFFF3D06B).copy(alpha = focusAlpha.value)
                drawCircle(
                    color = color,
                    radius = radius,
                    center = activeFocus,
                    style = Stroke(width = 2.5.dp.toPx())
                )
                val tick = 7.dp.toPx()
                drawLine(color, Offset(activeFocus.x - radius, activeFocus.y), Offset(activeFocus.x - radius + tick, activeFocus.y), 2.dp.toPx())
                drawLine(color, Offset(activeFocus.x + radius - tick, activeFocus.y), Offset(activeFocus.x + radius, activeFocus.y), 2.dp.toPx())
                drawLine(color, Offset(activeFocus.x, activeFocus.y - radius), Offset(activeFocus.x, activeFocus.y - radius + tick), 2.dp.toPx())
                drawLine(color, Offset(activeFocus.x, activeFocus.y + radius - tick), Offset(activeFocus.x, activeFocus.y + radius), 2.dp.toPx())
            }
        }

        // Zoom Ratio Indicator Pill (tap to reset to 1.0x)
        AnimatedVisibility(
            visible = showZoomBadge || zoomRatio > 1.05f,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.58f),
                modifier = Modifier.clickable {
                    val cam = latestCamera ?: return@clickable
                    val minZoom = cam.cameraInfo.zoomState.value?.minZoomRatio ?: 1f
                    val resetZoom = 1f.coerceAtLeast(minZoom)
                    runCatching { cam.cameraControl.setZoomRatio(resetZoom) }
                    zoomRatio = resetZoom
                    zoomInteractionTick++
                }
            ) {
                Text(
                    text = String.format(Locale.US, "%.1f×", zoomRatio),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        // Compact Exposure Compensation Slider (fades after inactivity)
        val expState = camera?.cameraInfo?.exposureState
        val expRange = expState?.exposureCompensationRange
        val expSupported = expState?.isExposureCompensationSupported == true &&
            expRange != null && expRange.lower < expRange.upper

        AnimatedVisibility(
            visible = showExposureBar && expSupported,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            if (expRange != null) {
                val evStep = expState.exposureCompensationStep.toFloat()
                val evValue = exposureIndex * evStep
                val evLabel = if (evValue > 0.01f) {
                    String.format(Locale.US, "+%.1f EV", evValue)
                } else {
                    String.format(Locale.US, "%.1f EV", evValue)
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Black.copy(alpha = 0.64f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WbSunny,
                            contentDescription = stringResource(R.string.camera_exposure_cd),
                            tint = Color(0xFFF3D06B),
                            modifier = Modifier.size(18.dp)
                        )
                        Slider(
                            value = exposureIndex.toFloat().coerceIn(expRange.lower.toFloat(), expRange.upper.toFloat()),
                            onValueChange = { raw ->
                                val idx = raw.roundToInt().coerceIn(expRange.lower, expRange.upper)
                                exposureIndex = idx
                                exposureInteractionTick++
                                runCatching { latestCamera?.cameraControl?.setExposureCompensationIndex(idx) }
                            },
                            valueRange = expRange.lower.toFloat()..expRange.upper.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = Color(0xFFF3D06B),
                                activeTrackColor = Color(0xFFF3D06B),
                                inactiveTrackColor = Color.White.copy(alpha = 0.30f)
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = evLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}
