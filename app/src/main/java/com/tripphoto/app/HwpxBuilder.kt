package com.tripphoto.app

import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 회사 작업지시서 양식(.hwpx)에 글자와 사진을 채워 넣는 부분 (안드로이드와 무관한 순수 코드).
 * 양식 파일(assets/work_order_template.hwpx)에는 {{TITLE}} 같은 자리표시가 들어 있고,
 * tpl/ 폴더에 표 한 줄(row), 위치도·현장사진 표(block), 추가 사진 표(extra), 그림(pic) 조각이 있음.
 */
object HwpxBuilder {
    /** 그림 칸 크기 (한글 단위, 1mm ≈ 283) — 사진은 이 비율로 맞춰서 넣음 */
    const val MAP_W = 49440
    const val MAP_H = 30625
    const val PHOTO_W = 24210
    const val PHOTO_H = 24169

    data class Header(
        val title: String,      // 공사명
        val number: String,     // 지시번호 (숫자만)
        val date: String,       // 지시일자
        val period: String,     // 작업기간
        val contractor: String, // 계약상대자
        val issuer: String,     // 지시자
        val manager: String,    // 담당자
    )

    data class Item(
        val loc: String,        // 위치 (지번)
        val work: String,       // 작업내용
        val length: String,     // 연장(m), 없으면 ""
        val memo: String,       // 사진 아래 설명
        val map: ByteArray?,    // JPG
        /** 사진들 (앞 두 장은 위치도 아래 현장사진 칸, 나머지는 두 장씩 이어서) */
        val photos: List<ByteArray> = emptyList(),
    )

    /** 빈 줄 포함 최소 줄 수 (1쪽 아래가 2쪽으로 밀리지 않게 여유를 둠) */
    private const val MIN_ROWS = 5
    private const val ROW_H = 2747
    /** 양식 표 높이(7줄 기준)에서 줄 7개를 뺀 머리 부분 높이 */
    private const val HEAD_TBL_H = 25269 - 7 * ROW_H

    /** 줄이 많으면 줄 높이를 낮춰 1쪽 안에 들어가게 (12줄까지) */
    private fun rowHeight(rows: Int) = when {
        rows <= 8 -> ROW_H
        rows <= 10 -> 2300
        else -> 2100
    }

    fun build(template: InputStream, out: OutputStream, header: Header, items: List<Item>) {
        val files = linkedMapOf<String, ByteArray>()
        ZipInputStream(template).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                if (!e.isDirectory) files[e.name] = zin.readBytes()
            }
        }
        fun text(name: String) = String(files.remove(name) ?: error("양식에 $name 없음"), Charsets.UTF_8)
        // 줄 높이를 바꿀 수 있게 (양식의 줄 높이 2747 → 자리표시)
        val rowTpl = text("tpl/row.xml").replace("height=\"$ROW_H\"", "height=\"{{RH}}\"")
        val blockTpl = text("tpl/block.xml")
        val extraTpl = text("tpl/extra.xml").replace("추가 사진(", "현장사진 계속(")
        val picTpl = text("tpl/pic.xml")

        val images = mutableListOf<Pair<String, ByteArray>>()   // id → jpg
        var seq = 0
        fun pic(jpg: ByteArray?, w: Int, h: Int): String {
            if (jpg == null) return ""
            seq++
            val id = "image${100 + seq}"
            images += id to jpg
            return fill(
                picTpl, emptySet(),
                "PID" to "${1900000000 + seq * 10}", "ZO" to "${100 + seq}", "INST" to "${900000000 + seq * 10}",
                "W" to "$w", "H" to "$h", "CX" to "${w / 2}", "CY" to "${h / 2}", "BIN" to id,
            )
        }

        // 작업지시 내역 표: 최소 7줄, 연번은 1부터 차례대로
        val rowCount = maxOf(MIN_ROWS, items.size)
        val rh = rowHeight(rowCount)
        val rows = StringBuilder()
        for (i in 0 until rowCount) {
            val item = items.getOrNull(i)
            rows.append(
                fill(
                    rowTpl, setOf("R", "RH"),
                    "R" to "${i + 2}", "RH" to "$rh", "N" to "${i + 1}",
                    "LOC" to (item?.loc ?: ""), "WORK" to (item?.work ?: ""), "LEN" to (item?.length ?: ""),
                )
            )
        }

        // 위치도 및 현장사진: 한 건에 표 하나, 추가 사진은 두 장씩 표 하나
        val blocks = StringBuilder()
        var tid = 1950000000
        items.forEachIndexed { i, it ->
            blocks.append(
                fill(
                    blockTpl, setOf("PB", "TID", "PIC_MAP", "PIC_A", "PIC_B"),
                    "PB" to if (i == 0) "0" else "1", "TID" to "${tid++}",
                    "LOC" to it.loc, "MEMO" to it.memo,
                    "PIC_MAP" to pic(it.map, MAP_W, MAP_H),
                    "PIC_A" to pic(it.photos.getOrNull(0), PHOTO_W, PHOTO_H),
                    "PIC_B" to pic(it.photos.getOrNull(1), PHOTO_W, PHOTO_H),
                )
            )
            it.photos.drop(2).chunked(2).forEach { two ->
                blocks.append(
                    fill(
                        extraTpl, setOf("PB", "TID", "PIC_A", "PIC_B"),
                        "PB" to "0", "TID" to "${tid++}", "LOC" to it.loc,
                        "PIC_A" to pic(two[0], PHOTO_W, PHOTO_H),
                        "PIC_B" to pic(two.getOrNull(1), PHOTO_W, PHOTO_H),
                    )
                )
            }
        }

        val section = fill(
            removeBlankAfterTable(text("Contents/section0.xml")),
            setOf("ROWS", "ROWCNT", "TBLH", "BLOCKS"),
            "TITLE" to header.title, "NO" to header.number, "DATE" to header.date, "PERIOD" to header.period,
            "CONTRACTOR" to header.contractor, "ISSUER" to header.issuer, "MANAGER" to header.manager,
            "ROWS" to rows.toString(), "ROWCNT" to "${rowCount + 2}",
            "TBLH" to "${HEAD_TBL_H + rowCount * rh}",
            "BLOCKS" to blocks.toString(),
        )
        val manifest = fill(
            text("Contents/content.hpf"), setOf("IMAGES"),
            "IMAGES" to images.joinToString("") { (id, _) ->
                "<opf:item id=\"$id\" href=\"BinData/$id.jpg\" media-type=\"image/jpeg\" isEmbeded=\"1\"/>"
            },
        )
        files["Contents/section0.xml"] = section.toByteArray(Charsets.UTF_8)
        files["Contents/content.hpf"] = manifest.toByteArray(Charsets.UTF_8)
        images.forEach { (id, jpg) -> files["BinData/$id.jpg"] = jpg }

        // hwpx 규칙: mimetype 이 맨 앞, 압축 없이
        ZipOutputStream(out).use { zout ->
            val mime = files.remove("mimetype") ?: "application/hwp+zip".toByteArray()
            val crc = CRC32().apply { update(mime) }
            zout.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED; size = mime.size.toLong(); compressedSize = mime.size.toLong(); this.crc = crc.value
            })
            zout.write(mime); zout.closeEntry()
            files.forEach { (name, data) ->
                zout.putNextEntry(ZipEntry(name)); zout.write(data); zout.closeEntry()
            }
        }
    }

    /** 표 바로 아래 빈 줄 하나를 없애 1쪽 아래쪽에 여유를 둠 */
    private fun removeBlankAfterTable(s: String): String {
        val rows = s.indexOf("{{ROWS}}")
        if (rows < 0) return s
        val tblEnd = s.indexOf("</hp:tbl>", rows)
        if (tblEnd < 0) return s
        val paraEnd = s.indexOf("</hp:p>", tblEnd)
        if (paraEnd < 0) return s
        val start = paraEnd + "</hp:p>".length
        if (!s.startsWith("<hp:p ", start)) return s
        val end = s.indexOf("</hp:p>", start)
        if (end < 0) return s
        val para = s.substring(start, end + "</hp:p>".length)
        // 글자가 없는 빈 문단일 때만 지움
        if (para.contains("<hp:t>") || para.contains("<hp:tbl") || para.contains("<hp:pic")) return s
        return s.substring(0, start) + s.substring(end + "</hp:p>".length)
    }

    /** {{KEY}} 를 값으로 바꿈. raw 에 없는 값은 XML 특수문자를 바꿔 넣음 */
    private fun fill(tpl: String, raw: Set<String>, vararg pairs: Pair<String, String>): String {
        var s = tpl
        for ((k, v) in pairs) s = s.replace("{{$k}}", if (k in raw) v else esc(v))
        return s
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("\n", " ")

    /** 주소에서 지번만: "파주시 경의로 1180 (와동동 1415)" → "와동동 1415" */
    fun jibun(address: String): String {
        val a = address.trim()
        Regex("""\(([^()]*)\)\s*$""").find(a)?.let { return it.groupValues[1].trim() }
        val words = a.split(Regex("\\s+")).filter { it.isNotBlank() }
        val skip = words.takeWhile { w ->
            w == "대한민국" || w.endsWith("도") || w.endsWith("시") || w.endsWith("군") || w.endsWith("구")
        }.size
        return words.drop(skip).joinToString(" ").ifBlank { a }
    }

    /** 거리 라벨("약 12m", "12.5 m")들 중 가장 큰 숫자 → "12" / "12.5" */
    fun lengthFrom(labels: List<String>): String {
        val nums = labels.mapNotNull { Regex("""(\d+(?:\.\d+)?)""").find(it)?.value?.toDoubleOrNull() }
        val max = nums.maxOrNull() ?: return ""
        return if (max % 1.0 == 0.0) max.toLong().toString() else max.toString()
    }
}
