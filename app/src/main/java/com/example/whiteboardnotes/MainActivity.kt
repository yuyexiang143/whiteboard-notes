package com.example.whiteboardnotes

import android.graphics.DashPathEffect
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private lateinit var controller: WhiteboardController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = WhiteboardController(this)
        setContent {
            MaterialTheme {
                WhiteboardScreen(controller)
            }
        }
    }

    override fun onStop() {
        controller.saveNow()
        super.onStop()
    }
}

@Composable
private fun WhiteboardScreen(controller: WhiteboardController) {
    val density = LocalDensity.current
    val context = LocalContext.current

    // 画布上的预览样式（屏幕坐标）
    val dashPaint = remember {
        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            style = AndroidPaint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(24f, 16f), 0f)
        }
    }
    val lassoStrokePaint = remember {
        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            style = AndroidPaint.Style.STROKE
            strokeWidth = 4f
            color = android.graphics.Color.rgb(33, 150, 243)
            pathEffect = DashPathEffect(floatArrayOf(24f, 16f), 0f)
        }
    }
    val lassoFillPaint = remember {
        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            style = AndroidPaint.Style.FILL
            color = android.graphics.Color.argb(36, 33, 150, 243)
        }
    }
    val lassoPath = remember { AndroidPath() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.White)
            .onSizeChanged { controller.onViewportChanged(it) }
            .pointerInput(Unit) {
                coroutineScope { handleCanvasGestures(controller, this) }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val vt = controller.viewTransform
            val native = drawContext.canvas.nativeCanvas
            native.save()
            native.translate(vt.offset.x, vt.offset.y)
            native.scale(vt.scale, vt.scale)
            BoardRenderer.drawElements(native, controller.elements, controller.pasteBitmaps)
            controller.currentStroke?.let { BoardRenderer.drawStroke(native, it) }
            controller.pendingPaste?.let { p ->
                controller.pasteBitmaps[p.imageId]?.let { bmp ->
                    BoardRenderer.drawPaste(native, bmp, p.x, p.y, p.width, p.height)
                }
            }
            native.restore()

            // 待固定的粘贴内容：虚线边框
            controller.pendingPaste?.let { p ->
                val l = p.x * vt.scale + vt.offset.x
                val t = p.y * vt.scale + vt.offset.y
                val r = (p.x + p.width) * vt.scale + vt.offset.x
                val b = (p.y + p.height) * vt.scale + vt.offset.y
                val m = 2.dp.toPx()
                dashPaint.strokeWidth = 2.dp.toPx()
                dashPaint.pathEffect = DashPathEffect(
                    floatArrayOf(10.dp.toPx(), 6.dp.toPx()), 0f
                )
                dashPaint.color = android.graphics.Color.rgb(33, 150, 243)
                native.drawRect(l - m, t - m, r + m, b + m, dashPaint)
            }

            // 自由框选预览
            val lp = controller.lassoPoints
            if (lp.size > 1) {
                lassoPath.reset()
                lassoPath.moveTo(lp[0].x, lp[0].y)
                for (i in 1 until lp.size) lassoPath.lineTo(lp[i].x, lp[i].y)
                lassoStrokePaint.strokeWidth = 2.dp.toPx()
                lassoStrokePaint.pathEffect = DashPathEffect(
                    floatArrayOf(10.dp.toPx(), 6.dp.toPx()), 0f
                )
                native.drawPath(lassoPath, lassoFillPaint)
                native.drawPath(lassoPath, lassoStrokePaint)
            }
        }

        // 模式提示
        val hint = when (controller.mode) {
            Mode.LASSO -> "用手指圈出要复制的区域（任意形状）"
            Mode.PENDING_PASTE -> "拖动内容到任意位置，单击屏幕固定"
            else -> null
        }
        if (hint != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 16.dp),
                shape = RoundedCornerShape(20.dp),
                color = Color(0xCC323232),
                contentColor = Color.White,
                shadowElevation = 0.dp,
            ) {
                Text(
                    hint,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    fontSize = 14.sp,
                )
            }
        }

        BottomBar(controller)

        if (controller.paletteOpen) {
            ColorPanel(
                controller = controller,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 88.dp),
            )
        }

        // 长按 2 秒后出现的“复制 / 粘贴”按钮
        val fp = controller.floatingPos
        if (fp != null) {
            val xDp = with(density) { fp.x.toDp() }
            val yDp = with(density) { fp.y.toDp() }
            Row(
                modifier = Modifier
                    .offset(x = xDp, y = yDp)
                    .shadow(4.dp, RoundedCornerShape(24.dp))
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xF7FFFFFF))
                    .border(1.dp, Color(0xFFDDDDDD), RoundedCornerShape(24.dp))
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FloatButton("复制") { controller.onCopyButtonClick() }
                Spacer(Modifier.width(4.dp))
                FloatButton("粘贴") {
                    if (controller.hasClipboard()) {
                        controller.onPasteButtonClick()
                    } else {
                        Toast.makeText(context, "还没有复制内容", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        if (controller.textDialogOpen) {
            TextInputDialog(controller)
        }
    }
}

// ---------------- 手势 ----------------

private suspend fun PointerInputScope.handleCanvasGestures(
    controller: WhiteboardController,
    scope: CoroutineScope,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true)
        when {
            controller.paletteOpen -> {
                controller.closePalette()
                swallowGesture(down)
            }
            controller.floatingPos != null -> {
                controller.dismissFloating()
                swallowGesture(down)
            }
            controller.mode == Mode.LASSO -> handleLasso(down, controller)
            controller.mode == Mode.PENDING_PASTE -> handlePendingPaste(down, controller)
            else -> handleDraw(down, controller, scope)
        }
    }
}

private suspend fun AwaitPointerEventScope.swallowGesture(down: PointerInputChange) {
    down.consume()
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == down.id } ?: break
        change.consume()
        if (!change.pressed) break
    }
}

private suspend fun AwaitPointerEventScope.handleDraw(
    down: PointerInputChange,
    controller: WhiteboardController,
    scope: CoroutineScope,
) {
    down.consume()
    controller.startStroke(controller.screenToWorld(down.position))
    var longPressed = false
    var moved = false
    var active = true
    val slop = viewConfiguration.touchSlop
    val timer = scope.launch {
        delay(2000)
        if (active) {
            longPressed = true
            controller.cancelStroke()
            controller.onCanvasLongPress(down.position)
        }
    }
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == down.id } ?: break
        if (!change.pressed) {
            change.consume()
            break
        }
        if (change.position != change.previousPosition) {
            if (!longPressed) {
                if (!moved) {
                    if ((change.position - down.position).getDistance() > slop) {
                        moved = true
                        timer.cancel()
                        controller.addStrokePoint(controller.screenToWorld(change.position))
                    }
                } else {
                    controller.addStrokePoint(controller.screenToWorld(change.position))
                }
            }
            change.consume()
        }
    }
    active = false
    timer.cancel()
    if (!longPressed) controller.finishStroke()
}

private suspend fun AwaitPointerEventScope.handleLasso(
    down: PointerInputChange,
    controller: WhiteboardController,
) {
    down.consume()
    val pts = mutableListOf(down.position)
    controller.updateLasso(pts)
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == down.id } ?: break
        if (!change.pressed) {
            change.consume()
            break
        }
        if (change.position != change.previousPosition) {
            pts.add(change.position)
            controller.updateLasso(pts)
        }
        change.consume()
    }
    controller.finishLasso(pts)
}

private suspend fun AwaitPointerEventScope.handlePendingPaste(
    down: PointerInputChange,
    controller: WhiteboardController,
) {
    down.consume()
    val slop = viewConfiguration.touchSlop
    var last = down.position
    var total = 0f
    var dragging = false
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == down.id } ?: break
        if (!change.pressed) {
            change.consume()
            break
        }
        if (change.position != change.previousPosition) {
            val delta = change.position - last
            last = change.position
            total += delta.getDistance()
            if (total > slop) dragging = true
            if (dragging) controller.dragPendingPaste(delta)
        }
        change.consume()
    }
    if (!dragging) controller.confirmPendingPaste()
}

// ---------------- 底部按钮 ----------------

@Composable
private fun BoxScope.BottomBar(controller: WhiteboardController) {
    val context = LocalContext.current
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        ToolButton(
            text = "文字",
            modifier = Modifier.align(Alignment.CenterStart),
            onClick = { controller.onTextButtonClick() },
        )
        ColorButton(
            controller = controller,
            modifier = Modifier.align(Alignment.Center),
        )
        DeleteButton(
            controller = controller,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}

@Composable
private fun ToolButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    background: Color = Color(0xFFEFEFEF),
    contentColor: Color = Color(0xFF222222),
) {
    Box(
        modifier = modifier
            .shadow(2.dp, RoundedCornerShape(24.dp))
            .background(background, RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .height(48.dp)
            .defaultMinSize(minWidth = 72.dp)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = contentColor, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ColorButton(controller: WhiteboardController, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .shadow(2.dp, RoundedCornerShape(24.dp))
            .background(Color(0xFFEFEFEF), RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .clickable { controller.onColorButtonClick() }
            .height(48.dp)
            .defaultMinSize(minWidth = 72.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Color(PALETTE_COLORS[controller.colorIndex]))
                    .border(1.dp, Color(0xFF999999), CircleShape)
            )
            Spacer(Modifier.width(8.dp))
            Text("颜色", color = Color(0xFF222222), fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun DeleteButton(controller: WhiteboardController, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Box(
        modifier = modifier
            .shadow(2.dp, RoundedCornerShape(24.dp))
            .background(Color(0xFFFFE0E0), RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .pointerInput(Unit) {
                coroutineScope {
                    val timerScope = this
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        var fired = false
                        val timer = timerScope.launch {
                            delay(5000)
                            fired = true
                            controller.onDeleteLongPress()
                            Toast.makeText(context, "已清屏", Toast.LENGTH_SHORT).show()
                        }
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!change.pressed) break
                        }
                        timer.cancel()
                        if (!fired) controller.onDeleteSingleClick()
                    }
                }
            }
            .height(48.dp)
            .defaultMinSize(minWidth = 72.dp)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("删除", color = Color(0xFFB71C1C), fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun FloatButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .width(64.dp)
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFFEFEFEF))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color(0xFF222222), fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

// ---------------- 颜色 / 粗细面板 ----------------

@Composable
private fun ColorPanel(controller: WhiteboardController, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = Color.White,
        shadowElevation = 8.dp,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("颜色", fontSize = 13.sp, color = Color(0xFF666666))
            Spacer(Modifier.height(8.dp))
            PALETTE_COLORS.chunked(5).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { c ->
                        val idx = PALETTE_COLORS.indexOf(c)
                        val selected = controller.colorIndex == idx
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) Color(0xFF2196F3) else Color(0xFFCCCCCC),
                                    shape = CircleShape,
                                )
                                .clickable { controller.selectColor(idx) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(4.dp))
            Text("粗细（像素）", fontSize = 13.sp, color = Color(0xFF666666))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BRUSH_SIZES.forEachIndexed { i, s ->
                    val selected = controller.sizeIndex == i
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) Color(0xFF2196F3) else Color(0xFFF0F0F0))
                            .clickable { controller.selectSize(i) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            "${s.toInt()}px",
                            color = if (selected) Color.White else Color(0xFF333333),
                            fontSize = 13.sp,
                        )
                    }
                }
            }
        }
    }
}

// ---------------- 文字输入 ----------------

@Composable
private fun TextInputDialog(controller: WhiteboardController) {
    var text by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = { controller.closeTextDialog() },
        title = { Text("输入文字") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = { if (text.isNotBlank()) controller.commitText(text) }
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = { controller.commitText(text) }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = { controller.closeTextDialog() }) { Text("取消") }
        },
    )
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }
}
