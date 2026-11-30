package com.tripphoto.app

import android.graphics.Bitmap
import android.graphics.Canvas as ACanvas
import android.graphics.Paint as APaint
import android.graphics.Path as APath
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.StrokeJoin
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
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

private const val ARROW_FILL = 0xFFFFD600.toInt()   // 노랑
private const val ARROW_LINE = 0xFF111111.toInt()   // 검정 테두리

/** 화살표 길이: 사진 가로의 1/4 */
private const val ARROW_LEN = 0.25f

/** 화살표 외곽선 꼭짓점 (픽셀 좌표). 굵기는 사진 폭에 비례. */
private fun arrowPolygon(tx: Float, ty: Float, hx: Float, hy: Float, imageWidth: Float): Pair<List<Pair<Float, Float>>, Float> {
    val shaft = imageWidth * 0.035f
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
    return pts to shaft * 0.28f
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

/** 원본 사진에 화살표를 그려 새 파일로 저장 (원본은 그대로 둠) */
suspend fun renderMarked(srcPath: String, arrows: List<Arrow>, out: File): File? = withContext(Dispatchers.IO) {
    val src = loadBitmap(srcPath, 2400) ?: return@withContext null
    val bmp = if (src.isMutable) src else src.copy(Bitmap.Config.ARGB_8888, true).also { src.recycle() }
    val c = ACanvas(bmp)
    val w = bmp.width.toFloat(); val h = bmp.height.toFloat()
    val fill = APaint(APaint.ANTI_ALIAS_FLAG).apply { color = ARROW_FILL; style = APaint.Style.FILL }
    val line = APaint(APaint.ANTI_ALIAS_FLAG).apply {
        color = ARROW_LINE; style = APaint.Style.STROKE; strokeJoin = APaint.Join.ROUND
    }
    arrows.forEach { a ->
        val (pts, stroke) = arrowPolygon(a.x1 * w, a.y1 * h, a.x2 * w, a.y2 * h, w)
        val p = APath().apply {
            moveTo(pts[0].first, pts[0].second)
            pts.drop(1).forEach { lineTo(it.first, it.second) }
            close()
        }
        c.drawPath(p, fill)
        line.strokeWidth = stroke
        c.drawPath(p, line)
    }
    out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
    bmp.recycle()
    out
}

private fun DrawScope.drawArrow(a: Arrow, r: Rect) {
    val (pts, stroke) = arrowPolygon(
        r.left + a.x1 * r.width, r.top + a.y1 * r.height, r.left + a.x2 * r.width, r.top + a.y2 * r.height, r.width
    )
    val p = Path().apply {
        moveTo(pts[0].first, pts[0].second)
        pts.drop(1).forEach { lineTo(it.first, it.second) }
        close()
    }
    drawPath(p, Color(ARROW_FILL))
    drawPath(p, Color(ARROW_LINE), style = Stroke(width = stroke, join = StrokeJoin.Round))
}

/**
 * 사진 표시 편집: 누른 곳을 화살표 끝이 가리킴. 누른 채 끌면 방향만 돌아감(길이 고정).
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
    var pending by remember { mutableStateOf<Arrow?>(null) }

    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        Text(
            "가리킬 곳을 누르세요. 누른 채 끌면 화살표 방향이 돌아가요.",
            color = Color.White, modifier = Modifier.padding(12.dp)
        )
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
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
                Canvas(
                    Modifier.fillMaxSize().pointerInput(b) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val r = fitRect(Size(size.width.toFloat(), size.height.toFloat()))
                            val tip = Offset(
                                down.position.x.coerceIn(r.left, r.right),
                                down.position.y.coerceIn(r.top, r.bottom),
                            )
                            // 기본 방향: 꼬리가 오른쪽 아래
                            var dir = Offset(0.7071f, 0.7071f)
                            pending = arrowAt(tip, dir, r)
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull() ?: break
                                if (!change.pressed) break
                                val d = change.position - tip
                                val dist = sqrt(d.x * d.x + d.y * d.y)
                                if (dist > 12f) dir = Offset(d.x / dist, d.y / dist)
                                pending = arrowAt(tip, dir, r)
                                change.consume()
                            }
                            pending?.let { arrows += it }
                            pending = null
                        }
                    }
                ) {
                    val r = fitRect(size)
                    drawImage(
                        img,
                        dstOffset = IntOffset(r.left.toInt(), r.top.toInt()),
                        dstSize = IntSize(r.width.toInt(), r.height.toInt()),
                    )
                    arrows.forEach { drawArrow(it, r) }
                    pending?.let { drawArrow(it, r) }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onCancel, Modifier.weight(1f).height(48.dp)) { Text("취소", color = Color.White) }
            OutlinedButton(
                { if (arrows.isNotEmpty()) arrows.removeAt(arrows.lastIndex) },
                Modifier.weight(1f).height(48.dp), enabled = arrows.isNotEmpty()
            ) { Text("되돌리기", color = Color.White) }
            Button({ onDone(arrows.toList()) }, Modifier.weight(1f).height(48.dp)) { Text("완료") }
        }
    }
}
