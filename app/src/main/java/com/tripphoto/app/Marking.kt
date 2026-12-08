package com.tripphoto.app

import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.Canvas as ACanvas
import android.graphics.Paint as APaint
import android.graphics.Path as APath
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

private const val ARROW_FILL = 0xFFFFD600.toInt()   // 노랑
private const val ARROW_LINE = 0xFF111111.toInt()   // 검정 테두리
private const val MEASURE_BLUE = 0xFF1E6FD9.toInt() // 거리 표시 파랑

/** 화살표 길이: 사진 가로의 1/4 × 0.7 */
private const val ARROW_LEN = 0.175f

/** 화살표 외곽선 꼭짓점 (픽셀 좌표). 굵기는 사진 폭에 비례. */
private fun arrowPath(tx: Float, ty: Float, hx: Float, hy: Float, imageWidth: Float): Pair<APath, Float> {
    val shaft = imageWidth * 0.0245f
    val headW = shaft * 2.6f
    val headL = shaft * 2.6f
    val len = hypot(hx - tx, hy - ty).coerceAtLeast(1f)
    val ux = (hx - tx) / len; val uy = (hy - ty) / len
    val nx = -uy; val ny = ux
    fun p(along: Float, side: Float) = (tx + ux * along + nx * side) to (ty + uy * along + ny * side)
    val neck = (len - headL).coerceAtLeast(0f)
    val pts = listOf(
        p(0f, shaft / 2), p(neck, shaft / 2), p(neck, headW / 2), p(len, 0f),
        p(neck, -headW / 2), p(neck, -shaft / 2), p(0f, -shaft / 2),
    )
    val path = APath().apply {
        moveTo(pts[0].first, pts[0].second)
        pts.drop(1).forEach { lineTo(it.first, it.second) }
        close()
    }
    return path to shaft * 0.28f
}

/** 거리 표시: 양끝 세모 화살표 직선 + 가운데 위 라벨 (선·세모·라벨 배경 같은 파랑, 글씨 흰색) */
private fun drawMeasure(c: ACanvas, x1: Float, y1: Float, x2: Float, y2: Float, label: String, imageWidth: Float) {
    val stroke = imageWidth * 0.006f
    val head = imageWidth * 0.024f
    val len = hypot(x2 - x1, y2 - y1).coerceAtLeast(1f)
    val ux = (x2 - x1) / len; val uy = (y2 - y1) / len
    val nx = -uy; val ny = ux
    val blue = APaint(APaint.ANTI_ALIAS_FLAG).apply { color = MEASURE_BLUE }
    // 선 (세모 안쪽까지)
    blue.style = APaint.Style.STROKE; blue.strokeWidth = stroke
    c.drawLine(x1 + ux * head * 0.8f, y1 + uy * head * 0.8f, x2 - ux * head * 0.8f, y2 - uy * head * 0.8f, blue)
    // 양끝 세모
    blue.style = APaint.Style.FILL
    fun tri(tx: Float, ty: Float, dx: Float, dy: Float) {
        val bx = tx - dx * head; val by = ty - dy * head
        val w = head * 0.45f
        c.drawPath(APath().apply {
            moveTo(tx, ty); lineTo(bx + nx * w, by + ny * w); lineTo(bx - nx * w, by - ny * w); close()
        }, blue)
    }
    tri(x2, y2, ux, uy)
    tri(x1, y1, -ux, -uy)
    // 라벨
    if (label.isNotBlank()) {
        val text = APaint(APaint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt(); textSize = imageWidth * 0.032f
            typeface = Typeface.DEFAULT_BOLD; textAlign = APaint.Align.CENTER
        }
        val tw = text.measureText(label)
        val padX = text.textSize * 0.45f; val padY = text.textSize * 0.25f
        val boxH = text.textSize + padY * 2
        val mx = (x1 + x2) / 2; val my = (y1 + y2) / 2
        val cy = my - stroke - boxH / 2 - text.textSize * 0.25f   // 선 가운데 위
        val box = RectF(mx - tw / 2 - padX, cy - boxH / 2, mx + tw / 2 + padX, cy + boxH / 2)
        c.drawRoundRect(box, boxH * 0.3f, boxH * 0.3f, blue)
        c.drawText(label, mx, cy - (text.ascent() + text.descent()) / 2, text)
    }
}

/** 사진 영역(left, top, width, height)에 화살표·거리 표시를 그림 (화면·저장 공용) */
private fun drawMarks(c: ACanvas, left: Float, top: Float, w: Float, h: Float, arrows: List<Arrow>, measures: List<Measure>) {
    val fill = APaint(APaint.ANTI_ALIAS_FLAG).apply { color = ARROW_FILL; style = APaint.Style.FILL }
    val line = APaint(APaint.ANTI_ALIAS_FLAG).apply {
        color = ARROW_LINE; style = APaint.Style.STROKE; strokeJoin = APaint.Join.ROUND
    }
    measures.forEach { m ->
        drawMeasure(c, left + m.x1 * w, top + m.y1 * h, left + m.x2 * w, top + m.y2 * h, m.label, w)
    }
    arrows.forEach { a ->
        val (p, stroke) = arrowPath(left + a.x1 * w, top + a.y1 * h, left + a.x2 * w, top + a.y2 * h, w)
        c.drawPath(p, fill)
        line.strokeWidth = stroke
        c.drawPath(p, line)
    }
}

/** 누른 곳(머리)과 꼬리 방향(단위벡터)으로 정규화된 화살표를 만듦 */
private fun arrowAt(tip: Offset, dir: Offset, r: Rect): Arrow {
    val l = ARROW_LEN * r.width
    val tailX = tip.x + dir.x * l; val tailY = tip.y + dir.y * l
    return Arrow(
        (tailX - r.left) / r.width, (tailY - r.top) / r.height,
        (tip.x - r.left) / r.width, (tip.y - r.top) / r.height,
    )
}

/** 원본 사진에 표시를 그려 새 파일로 저장 (원본은 그대로 둠) */
suspend fun renderMarked(srcPath: String, arrows: List<Arrow>, measures: List<Measure>, out: File): File? =
    withContext(Dispatchers.IO) {
        val src = loadBitmap(srcPath, 2400) ?: return@withContext null
        val bmp = if (src.isMutable) src else src.copy(Bitmap.Config.ARGB_8888, true).also { src.recycle() }
        drawMarks(ACanvas(bmp), 0f, 0f, bmp.width.toFloat(), bmp.height.toFloat(), arrows, measures)
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()
        out
    }

private enum class Tool { ARROW, MEASURE }

/**
 * 사진 표시 편집.
 * - 화살표: 누른 곳을 화살표 끝이 가리킴. 누른 채 끌면 방향만 돌아감(길이 고정).
 * - 거리: 손가락으로 선을 그으면 양끝 세모 화살표 선이 생기고, 거리(예: 약 5m)를 직접 입력.
 * 원본 사진은 건드리지 않고, 완료 시 표시 목록을 돌려줌.
 */
@Composable
fun ArrowEditor(
    path: String,
    initial: List<Arrow>,
    initialMeasures: List<Measure>,
    onCancel: () -> Unit,
    onDone: (List<Arrow>, List<Measure>) -> Unit,
) {
    val bitmap by produceState<Bitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { loadBitmap(path, 1600) }
    }
    val arrows = remember { mutableStateListOf<Arrow>().apply { addAll(initial) } }
    val measures = remember { mutableStateListOf<Measure>().apply { addAll(initialMeasures) } }
    val history = remember { mutableStateListOf<Tool>() }   // 되돌리기 순서
    var tool by remember { mutableStateOf(Tool.ARROW) }
    var pendingArrow by remember { mutableStateOf<Arrow?>(null) }
    var pendingLine by remember { mutableStateOf<Measure?>(null) }
    var askLabel by remember { mutableStateOf<Measure?>(null) }

    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        // 도구 고르기
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolTab("화살표", tool == Tool.ARROW, Color(ARROW_FILL), Color.Black, Modifier.weight(1f)) { tool = Tool.ARROW }
            ToolTab("거리", tool == Tool.MEASURE, Color(MEASURE_BLUE), Color.White, Modifier.weight(1f)) { tool = Tool.MEASURE }
        }
        Text(
            if (tool == Tool.ARROW) "가리킬 곳을 누르세요. 누른 채 끌면 방향이 돌아가요."
            else "거리를 표시할 곳을 손가락으로 그어 주세요. 그다음 거리를 입력해요.",
            color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp)
        )
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
            val b = bitmap
            if (b == null) {
                CircularProgressIndicator()
            } else {
                val img = remember(b) { b.asImageBitmap() }
                fun fitRect(size: Size): Rect {
                    val scale = min(size.width / b.width, size.height / b.height)
                    val w = b.width * scale; val h = b.height * scale
                    return Rect(Offset((size.width - w) / 2, (size.height - h) / 2), Size(w, h))
                }
                fun clampIn(o: Offset, r: Rect) = Offset(o.x.coerceIn(r.left, r.right), o.y.coerceIn(r.top, r.bottom))
                fun norm(o: Offset, r: Rect) = Offset((o.x - r.left) / r.width, (o.y - r.top) / r.height)
                Canvas(
                    Modifier.fillMaxSize().pointerInput(b, tool) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val r = fitRect(Size(size.width.toFloat(), size.height.toFloat()))
                            val start = clampIn(down.position, r)
                            if (tool == Tool.ARROW) {
                                var dir = Offset(0.7071f, 0.7071f)   // 기본: 꼬리가 오른쪽 아래
                                pendingArrow = arrowAt(start, dir, r)
                                while (true) {
                                    val change = awaitPointerEvent().changes.firstOrNull() ?: break
                                    if (!change.pressed) break
                                    val d = change.position - start
                                    val dist = sqrt(d.x * d.x + d.y * d.y)
                                    if (dist > 12f) dir = Offset(d.x / dist, d.y / dist)
                                    pendingArrow = arrowAt(start, dir, r)
                                    change.consume()
                                }
                                pendingArrow?.let { arrows += it; history += Tool.ARROW }
                                pendingArrow = null
                            } else {
                                val a = norm(start, r)
                                var end = start
                                while (true) {
                                    val change = awaitPointerEvent().changes.firstOrNull() ?: break
                                    if (!change.pressed) break
                                    end = clampIn(change.position, r)
                                    val z = norm(end, r)
                                    pendingLine = Measure(a.x, a.y, z.x, z.y, "")
                                    change.consume()
                                }
                                val line = pendingLine
                                pendingLine = null
                                if (line != null && hypot(end.x - start.x, end.y - start.y) > 30f) askLabel = line
                            }
                        }
                    }
                ) {
                    val r = fitRect(size)
                    drawImage(
                        img,
                        dstOffset = IntOffset(r.left.toInt(), r.top.toInt()),
                        dstSize = IntSize(r.width.toInt(), r.height.toInt()),
                    )
                    val extraA = listOfNotNull(pendingArrow)
                    val extraM = listOfNotNull(pendingLine, askLabel?.copy(label = ""))
                    drawIntoCanvas {
                        drawMarks(it.nativeCanvas, r.left, r.top, r.width, r.height, arrows + extraA, measures + extraM)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onCancel, Modifier.weight(1f).height(48.dp)) { Text("취소", color = Color.White) }
            OutlinedButton(
                {
                    when (history.removeLastOrNull()) {
                        Tool.ARROW -> if (arrows.isNotEmpty()) arrows.removeAt(arrows.lastIndex)
                        Tool.MEASURE -> if (measures.isNotEmpty()) measures.removeAt(measures.lastIndex)
                        null -> {   // 예전에 그린 것부터 지움
                            if (measures.isNotEmpty()) measures.removeAt(measures.lastIndex)
                            else if (arrows.isNotEmpty()) arrows.removeAt(arrows.lastIndex)
                        }
                    }
                },
                Modifier.weight(1f).height(48.dp), enabled = arrows.isNotEmpty() || measures.isNotEmpty()
            ) { Text("되돌리기", color = Color.White) }
            Button({ onDone(arrows.toList(), measures.toList()) }, Modifier.weight(1f).height(48.dp)) { Text("완료") }
        }
    }

    askLabel?.let { line ->
        // 숫자만 입력 (단위 m 는 칸 밖에 표시), 숫자 자판이 바로 뜨게
        var num by remember(line) { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        LaunchedEffect(line) { focus.requestFocus() }
        fun put() {
            val n = num.trim().trimEnd('.')
            measures += line.copy(label = if (n.isEmpty()) "" else "약 ${n}m")
            history += Tool.MEASURE
            askLabel = null
        }
        AlertDialog(
            onDismissRequest = { askLabel = null },
            title = { Text("거리 입력") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("약", fontSize = 18.sp)
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        num,
                        { v -> num = v.filter { it.isDigit() || it == '.' }.take(6) },
                        Modifier.weight(1f).focusRequester(focus),
                        singleLine = true,
                        placeholder = { Text("예: 5") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { put() }),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("m", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            },
            confirmButton = { TextButton({ put() }) { Text("넣기") } },
            dismissButton = { TextButton({ askLabel = null }) { Text("취소") } },
        )
    }
}

@Composable
private fun ToolTab(label: String, selected: Boolean, color: Color, onColor: Color, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier.height(40.dp).clip(shape)
            .background(if (selected) color else Color(0xFF2A2A2A))
            .border(1.dp, if (selected) color else Color(0xFF555555), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, color = if (selected) onColor else Color(0xFFCCCCCC),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, fontSize = 15.sp,
        )
    }
}
