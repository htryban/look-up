package com.trydent.lookup.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.trydent.lookup.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Scrim + bottom sheet drawn by Compose in a transparent activity. Starts about half the screen
 * high (or content height), drags up to nearly full height, drags down to dismiss.
 */
@Composable
fun PopupSheet(model: LookupModel, actions: ResultActions, onFinished: () -> Unit) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenH = constraints.maxHeight.toFloat()
        val context = androidx.compose.ui.platform.LocalContext.current
        val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        val resTop = if (resId > 0) context.resources.getDimensionPixelSize(resId) else 0
        val topInset = max(WindowInsets.statusBars.getTop(density), resTop)
        val expandedH = screenH - topInset - with(density) { 8.dp.toPx() }
        val collapsedH = min(screenH * 0.5f, expandedH)

        var maxH by remember(collapsedH) { mutableFloatStateOf(collapsedH) }
        var offY by remember { mutableFloatStateOf(screenH) }
        var actualH by remember { mutableFloatStateOf(0f) }
        var backProgress by remember { mutableFloatStateOf(0f) }
        var dismissing by remember { mutableStateOf(false) }
        var anim by remember { mutableStateOf<Job?>(null) }

        fun dismiss() {
            if (dismissing) return
            dismissing = true
            anim?.cancel()
            anim = scope.launch {
                animate(offY, max(actualH, 1f), animationSpec = tween(200, easing = FastOutSlowInEasing)) { v, _ -> offY = v }
                onFinished()
            }
        }

        fun dragBy(dy: Float): Float {
            var rem = dy
            if (dy < 0) {
                if (offY > 0f) { val u = min(offY, -dy); offY -= u; rem += u }
                if (rem < 0f && maxH < expandedH && actualH >= maxH - 2f) {
                    val g = min(expandedH - maxH, -rem); maxH += g; rem += g
                }
            } else {
                if (actualH > 0f && maxH > actualH) maxH = max(actualH, collapsedH)
                if (maxH > collapsedH) { val s = min(maxH - collapsedH, dy); maxH -= s; rem -= s }
                if (rem > 0f) { offY += rem; rem = 0f }
            }
            return dy - rem
        }

        fun settle(v: Float) {
            if (dismissing) return
            anim?.cancel()
            anim = scope.launch {
                if (offY > 0f) {
                    if (offY > actualH * 0.3f || v > 1500f) { dismiss(); return@launch }
                    animate(offY, 0f, animationSpec = tween(200, easing = FastOutSlowInEasing)) { x, _ -> offY = x }
                } else if (maxH > collapsedH + 1f && maxH < expandedH - 1f || (v > 800f && maxH > collapsedH + 1f)) {
                    val target = when {
                        v < -800f -> expandedH
                        v > 800f -> collapsedH
                        maxH > (collapsedH + expandedH) / 2 -> expandedH
                        else -> collapsedH
                    }
                    animate(maxH, target, animationSpec = tween(220, easing = FastOutSlowInEasing)) { x, _ -> maxH = x }
                }
            }
        }

        LaunchedEffect(Unit) {
            animate(screenH, 0f, animationSpec = tween(300, easing = FastOutSlowInEasing)) { v, _ ->
                if (!dismissing) offY = v
            }
        }

        val connection = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (dismissing || source != NestedScrollSource.UserInput) return Offset.Zero
                    anim?.cancel()
                    val dy = available.y
                    val sheetMoving = offY > 0f || (maxH < expandedH && actualH >= maxH - 2f)
                    return if (dy < 0f && sheetMoving) Offset(0f, dragBy(dy)) else Offset.Zero
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (dismissing || source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                    return Offset(0f, dragBy(available.y))
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    val between = maxH > collapsedH + 1f && maxH < expandedH - 1f
                    if (offY > 0f || between) { settle(available.y); return available }
                    return Velocity.Zero
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    settle(available.y)
                    return available
                }
            }
        }

        PredictiveBackHandler(enabled = model.pages.size <= 1 && !dismissing) { progress ->
            try {
                progress.collect { backProgress = it.progress }
                dismiss()
            } catch (e: CancellationException) {
                backProgress = 0f
                throw e
            }
        }
        BackHandler(enabled = model.pages.size > 1) { model.pop() }

        // Scrim.
        val scrimFraction = (1f - offY / max(actualH, 1f)).coerceIn(0f, 1f)
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.4f * scrimFraction * (1f - 0.5f * backProgress)))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = stringResource(R.string.close),
                ) { dismiss() }
        )

        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .heightIn(max = with(density) { maxH.toDp() })
                .offset { IntOffset(0, offY.roundToInt()) }
                .graphicsLayer {
                    val s = 1f - 0.08f * backProgress
                    scaleX = s; scaleY = s
                    transformOrigin = TransformOrigin(0.5f, 1f)
                }
                .onSizeChanged { actualH = it.height.toFloat() }
                .pointerInput(Unit) { detectTapGestures { } },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 1.dp,
            shadowElevation = 8.dp,
        ) {
            Column {
                Header(
                    canGoBack = model.pages.size > 1,
                    onBack = { model.pop() },
                    onClose = { dismiss() },
                    dragModifier = Modifier.draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { dragBy(it) },
                        onDragStarted = { anim?.cancel() },
                        onDragStopped = { settle(it) },
                    ),
                )
                val page = model.current
                key(page) {
                    val scroll = rememberScrollState()
                    Column(
                        Modifier
                            .nestedScroll(connection)
                            .verticalScroll(scroll)
                            .padding(start = 24.dp, end = 24.dp, bottom = 24.dp + navBottom)
                    ) {
                        if (page != null) ResultBody(page, actions)
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(canGoBack: Boolean, onBack: () -> Unit, onClose: () -> Unit, dragModifier: Modifier) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .then(dragModifier)
    ) {
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
                .size(width = 32.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
        )
        if (canGoBack) {
            IconButton(onClick = onBack, Modifier.align(Alignment.CenterStart).padding(start = 4.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
            }
        }
        IconButton(onClick = onClose, Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)) {
            Icon(Icons.Filled.Close, stringResource(R.string.close))
        }
    }
}
