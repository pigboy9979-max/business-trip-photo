package com.tripphoto.app

import android.graphics.Bitmap
import android.graphics.Canvas as ACanvas
import android.graphics.Paint as APaint
import android.graphics.Path as APath
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val ARROW_RED = 0xFFE53935.toInt()

/** 화살표 모양 계산 (픽셀 좌표). 굵기·머리 크기는 사진 폭에 비례. */
private class ArrowShape(x1: Float, y1: Float, x2: Float, y2: Float, imageWidth: Float) {
    val stroke = max(4f, imageWidth * 0.012f)
    private val head = stroke * 4.2f
    private val len = max(1f, hypot(x2 - x1, y2 - y1))
    private val ux = (x2 - x1) / len
    private val uy = (y2 - y1) / len
    private val spread = head * 0.6f
    val tip = x2 to y2
    val lineStart = x1 to y1
    val lineEnd = (x2 - ux * head * 0.8f) to (y2 - uy * head * 0.8f)
    val left = (x2 - ux * head - uy * spread) to (y2 - uy * head + ux * spread)
    val right = (x2 - ux * head + uy * spread) to (y2 - uy * head - ux * spread)
}

/** 원본 사진에 화살표를 그려 새 파일로 저장 (원본은 그대로 둠) */
suspend fun renderMarked(srcPath: String, arrows: List<Arrow>, out: File): File? = withContext(Dispatchers.IO) {
    val src = loadBitmap(srcPath, 2400) ?: return@withContext null
    val bmp = if (src.isMutable) src else src.copy(Bitmap.Config.ARGB_8888, true).also { src.recycle() }
    val c = ACanvas(bmp)
    val w = bmp.width.toFloat(); val h = bmp.height.toFloat()
    val line = APaint(APaint.ANTI_ALIAS_FLAG).apply {
        color = ARROW_RED; style = APaint.Style.STROKE; strokeCap = APaint.Cap.ROUND
    }
    val fill = APaint(APaint.ANTI_ALIAS_FLAG).apply { color = ARROW_RED; style = APaint.Style.FILL }
    arrows.forEach { a ->
        val s = ArrowShape(a.x1 * w, a.y1 * h, a.x2 * w, a.y2 * h, w)
        line.strokeWidth = s.stroke
        c.drawLine(s.lineStart.first, s.lineStart.second, s.lineEnd.first, s.lineEnd.second, line)
        val p = APath().apply {
            moveTo(s.tip.first, s.tip.second); lineTo(s.left.first, s.left.second)
            lineTo(s.right.first, s.right.second); close()
        }
        c.drawPath(p, fill)
    }
    out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
    bmp.recycle()
    out
}

private fun DrawScope.drawArrow(a: Arrow, r: Rect) {
    val s = ArrowShape(r.left + a.x1 * r.width, r.top + a.y1 * r.height, r.left + a.x2 * r.width, r.top + a.y2 * r.height, r.width)
    val red = Color(ARROW_RED)
    drawLine(red, Offset(s.lineStart.first, s.lineStart.second), Offset(s.lineEnd.first, s.lineEnd.second), s.stroke, StrokeCap.Round)
    val p = Path().apply {
        moveTo(s.tip.first, s.tip.second); lineTo(s.left.first, s.left.second)
        lineTo(s.right.first, s.right.second); close()
    }
    drawPath(p, red)
}

/**
 * 사진 표시 편집: 손가락으로 끌어서 빨간 화살표를 그림. 되돌리기 가능.
 * 원본 사진은 건드리지 않고, 완료 시 화살표 목록을 돌려줌.
 */
@Composable
fun ArrowEditor(
    path: String,
    initial: List<Arrow>,
    onCancel: () -> Unit,
    onDone: (List<Arrow>) -> Unit,
) {
    val bitmap by produceState<Bitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { loadBitmap(path, 1600) }
    }
    val arrows = remember { mutableStateListOf<Arrow>().apply { addAll(initial) } }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragNow by remember { mutableStateOf<Offset?>(null) }

    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        Text(
            "사진 위를 끌어서 화살표를 그리세요 (끝나는 쪽이 화살촉)",
            color = Color.White, modifier = Modifier.padding(12.dp)
        )
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val b = bitmap
            if (b == null) {
                CircularProgressIndicator()
            } else {
                val img = remember(b) { b.asImageBitmap() }
                // 화면 안에 사진이 들어가는 영역
                fun fitRect(size: Size): Rect {
                    val scale = min(size.width / b.width, size.height / b.height)
                    val w = b.width * scale; val h = b.height * scale
                    return Rect(Offset((size.width - w) / 2, (size.height - h) / 2), Size(w, h))
                }
                fun norm(o: Offset, r: Rect) = Offset(
                    ((o.x - r.left) / r.width).coerceIn(0f, 1f),
                    ((o.y - r.top) / r.height).coerceIn(0f, 1f),
                )
                Canvas(
                    Modifier.fillMaxSize().pointerInput(b) {
                        detectDragGestures(
                            onDragStart = { dragStart = it; dragNow = it },
                            onDrag = { change, _ -> dragNow = change.position },
                            onDragEnd = {
                                val s = dragStart; val e = dragNow
                                if (s != null && e != null && hypot(e.x - s.x, e.y - s.y) > 24f) {
                                    val r = fitRect(Size(size.width.toFloat(), size.height.toFloat()))
                                    val a = norm(s, r); val z = norm(e, r)
                                    arrows += Arrow(a.x, a.y, z.x, z.y)
                                }
                                dragStart = null; dragNow = null
                            },
                            onDragCancel = { dragStart = null; dragNow = null },
                        )
                    }
                ) {
                    val r = fitRect(size)
                    drawImage(
                        img,
                        dstOffset = IntOffset(r.left.toInt(), r.top.toInt()),
                        dstSize = IntSize(r.width.toInt(), r.height.toInt()),
                    )
                    arrows.forEach { drawArrow(it, r) }
                    val s = dragStart; val e = dragNow
                    if (s != null && e != null) {
                        val a = norm(s, r); val z = norm(e, r)
                        drawArrow(Arrow(a.x, a.y, z.x, z.y), r)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onCancel, Modifier.weight(1f)) { Text("취소", color = Color.White) }
            OutlinedButton(
                { if (arrows.isNotEmpty()) arrows.removeAt(arrows.lastIndex) },
                Modifier.weight(1f), enabled = arrows.isNotEmpty()
            ) { Text("되돌리기", color = Color.White) }
            Button({ onDone(arrows.toList()) }, Modifier.weight(1f)) { Text("완료") }
        }
    }
}
