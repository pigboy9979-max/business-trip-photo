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
        val far: ByteArray?,    // 원경 JPG (왼쪽)
        val near: ByteArray?,   // 근경 JPG (오른쪽)
        val extras: List<ByteArray> = emptyList(),
    )

    private const val MIN_ROWS = 7
    private const val ROW_H = 2747
    private const val BASE_TBL_H = 25269

    fun build(template: InputStream, out: OutputStream, header: Header, items: List<Item>) {
        val files = linkedMapOf<String, ByteArray>()
        ZipInputStream(template).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                if (!e.isDirectory) files[e.name] = zin.readBytes()
            }
        }
        fun text(name: String) = String(files.remove(name) ?: error("양식에 $name 없음"), Charsets.UTF_8)
        val rowTpl = text("tpl/row.xml")
        val blockTpl = text("tpl/block.xml")
        val extraTpl = text("tpl/extra.xml")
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
        val rows = StringBuilder()
        for (i in 0 until rowCount) {
            val item = items.getOrNull(i)
            rows.append(
                fill(
                    rowTpl, setOf("R"),
                    "R" to "${i + 2}", "N" to "${i + 1}",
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
                    "PIC_A" to pic(it.far, PHOTO_W, PHOTO_H),
                    "PIC_B" to pic(it.near, PHOTO_W, PHOTO_H),
                )
            )
            it.extras.chunked(2).forEach { two ->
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
            text("Contents/section0.xml"),
            setOf("ROWS", "ROWCNT", "TBLH", "BLOCKS"),
            "TITLE" to header.title, "NO" to header.number, "DATE" to header.date, "PERIOD" to header.period,
            "CONTRACTOR" to header.contractor, "ISSUER" to header.issuer, "MANAGER" to header.manager,
            "ROWS" to rows.toString(), "ROWCNT" to "${rowCount + 2}",
            "TBLH" to "${BASE_TBL_H + (rowCount - MIN_ROWS) * ROW_H}",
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
