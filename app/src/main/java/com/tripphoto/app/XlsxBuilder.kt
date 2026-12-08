package com.tripphoto.app

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 작업대장용 엑셀(.xlsx) 만들기 (외부 라이브러리 없이 직접 씀).
 * 지시서 1건 = 파일 1개, 시트 이름 '기록', 칸 모양은 항상 같음
 * → 회사 PC 엑셀의 '데이터 > 폴더에서' 로 여러 파일을 한 대장으로 합칠 수 있음.
 */
object XlsxBuilder {
    data class Row(
        val date: String,          // yyyy-MM-dd
        val number: String,        // 제N호
        val title: String,         // 공사명
        val contractor: String,    // 시공사
        val seq: Int,              // 연번
        val jibun: String,         // 위치(지번)
        val address: String,       // 전체 주소
        val work: String,          // 작업 종류
        val memo: String,          // 내용 메모
        val length: String,        // 연장(m) 숫자 글자
        val photos: List<Photo>,   // 작은 사진 (최대 2장)
        val photoNames: String,    // 사진 파일 이름
    )

    /** 작은 JPG 사진과 그 픽셀 크기 */
    class Photo(val jpg: ByteArray, val w: Int, val h: Int)

    val HEADERS = listOf(
        "지시일자", "지시번호", "공사명", "시공사", "연번", "위치(지번)", "전체 주소", "작업 종류",
        "내용 메모", "연장(m)", "사진 1", "사진 2", "사진 파일", "조치 상태", "완료일", "업체 조치 내용",
    )
    private val WIDTHS = listOf(11, 9, 24, 12, 6, 15, 34, 14, 28, 8, 24, 24, 30, 10, 11, 24)
    private const val PHOTO_COL = 10                 // '사진 1' 칸 (0부터 셈)
    private const val SHOW_W = 160                   // 엑셀 칸 안에 보이는 사진 최대 크기(픽셀)
    private const val SHOW_H = 120
    private const val ROW_PT = 100.0                 // 사진 있는 줄 높이(포인트, 약 133픽셀)
    private const val EMU = 9525L                    // 1픽셀 = 9525 EMU
    private const val PAD = 4                        // 칸 안 여백(픽셀)

    fun build(out: OutputStream, rows: List<Row>) {
        val zip = ZipOutputStream(out)
        fun put(name: String, text: String) {
            zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray(Charsets.UTF_8)); zip.closeEntry()
        }
        val images = mutableListOf<ByteArray>()
        val anchors = StringBuilder()
        rows.forEachIndexed { i, r ->
            r.photos.take(2).forEachIndexed { k, p ->
                images += p.jpg
                anchors.append(anchor(PHOTO_COL + k, i + 1, images.size, p))
            }
        }
        val hasPics = images.isNotEmpty()

        put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Default Extension="jpeg" ContentType="image/jpeg"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
${if (hasPics) """<Override PartName="/xl/drawings/drawing1.xml" ContentType="application/vnd.openxmlformats-officedocument.drawing+xml"/>""" else ""}
</Types>""")
        put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>""")
        put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="기록" sheetId="1" r:id="rId1"/></sheets>
</workbook>""")
        put("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>""")
        put("xl/styles.xml", STYLES)
        put("xl/worksheets/sheet1.xml", sheet(rows, hasPics))
        if (hasPics) {
            put("xl/worksheets/_rels/sheet1.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing" Target="../drawings/drawing1.xml"/>
</Relationships>""")
            put("xl/drawings/drawing1.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<xdr:wsDr xmlns:xdr="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
$anchors</xdr:wsDr>""")
            put("xl/drawings/_rels/drawing1.xml.rels", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
""")
                images.indices.forEach { n ->
                    append("""<Relationship Id="rId${n + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/image${n + 1}.jpeg"/>
""")
                }
                append("</Relationships>")
            })
            images.forEachIndexed { n, b ->
                zip.putNextEntry(ZipEntry("xl/media/image${n + 1}.jpeg")); zip.write(b); zip.closeEntry()
            }
        }
        zip.finish()
    }

    /** 사진 한 장: 칸 안에 들어가게(셀과 함께 숨겨지고 움직임) */
    private fun anchor(col: Int, row: Int, n: Int, p: Photo): String {
        val s = minOf(SHOW_W.toDouble() / p.w, SHOW_H.toDouble() / p.h)
        val w = (p.w * s).toLong(); val h = (p.h * s).toLong()
        val x0 = PAD * EMU; val y0 = PAD * EMU
        return """<xdr:twoCellAnchor editAs="twoCell">
<xdr:from><xdr:col>$col</xdr:col><xdr:colOff>$x0</xdr:colOff><xdr:row>$row</xdr:row><xdr:rowOff>$y0</xdr:rowOff></xdr:from>
<xdr:to><xdr:col>$col</xdr:col><xdr:colOff>${x0 + w * EMU}</xdr:colOff><xdr:row>$row</xdr:row><xdr:rowOff>${y0 + h * EMU}</xdr:rowOff></xdr:to>
<xdr:pic><xdr:nvPicPr><xdr:cNvPr id="${n + 1}" name="사진 $n"/><xdr:cNvPicPr><a:picLocks noChangeAspect="1"/></xdr:cNvPicPr></xdr:nvPicPr>
<xdr:blipFill><a:blip r:embed="rId$n"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill>
<xdr:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="${w * EMU}" cy="${h * EMU}"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></xdr:spPr></xdr:pic>
<xdr:clientData/></xdr:twoCellAnchor>
"""
    }

    private fun sheet(rows: List<Row>, hasPics: Boolean): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>
<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>
<sheetFormatPr defaultRowHeight="16.5"/>
<cols>""")
        WIDTHS.forEachIndexed { i, w -> append("""<col min="${i + 1}" max="${i + 1}" width="$w" customWidth="1"/>""") }
        append("</cols>\n<sheetData>\n")
        append("""<row r="1" ht="24" customHeight="1">""")
        HEADERS.forEachIndexed { i, h -> append(str(i, 1, h, 1)) }
        append("</row>\n")
        rows.forEachIndexed { i, r ->
            val n = i + 2
            append(if (r.photos.isNotEmpty()) """<row r="$n" ht="$ROW_PT" customHeight="1">""" else """<row r="$n">""")
            val serial = dateSerial(r.date)
            append(if (serial != null) """<c r="${ref(0, n)}" s="3"><v>$serial</v></c>""" else str(0, n, r.date, 2))
            append(str(1, n, r.number, 2))
            append(str(2, n, r.title, 2))
            append(str(3, n, r.contractor, 2))
            append("""<c r="${ref(4, n)}" s="4"><v>${r.seq}</v></c>""")
            append(str(5, n, r.jibun, 2))
            append(str(6, n, r.address, 2))
            append(str(7, n, r.work, 2))
            append(str(8, n, r.memo, 2))
            val len = r.length.toDoubleOrNull()
            append(if (len != null) """<c r="${ref(9, n)}" s="4"><v>${r.length}</v></c>""" else str(9, n, r.length, 2))
            append(str(10, n, "", 2)); append(str(11, n, "", 2))
            append(str(12, n, r.photoNames, 2))
            append(str(13, n, "지시", 5))
            append("""<c r="${ref(14, n)}" s="6"/>""")
            append(str(15, n, "", 5))
            append("</row>\n")
        }
        append("</sheetData>\n")
        append("""<autoFilter ref="A1:P${rows.size + 1}"/>""")
        append("""<pageMargins left="0.4" right="0.4" top="0.5" bottom="0.5" header="0.3" footer="0.3"/>""")
        append("""<pageSetup paperSize="9" orientation="landscape" fitToWidth="1" fitToHeight="0"/>""")
        if (hasPics) append("""<drawing r:id="rId1"/>""")
        append("\n</worksheet>")
    }

    private fun ref(col: Int, row: Int) = "${('A' + col)}$row"

    private fun str(col: Int, row: Int, text: String, style: Int): String =
        if (text.isEmpty()) """<c r="${ref(col, row)}" s="$style"/>"""
        else """<c r="${ref(col, row)}" s="$style" t="inlineStr"><is><t xml:space="preserve">${esc(text)}</t></is></c>"""

    private fun esc(s: String) = buildString {
        s.forEach { ch ->
            when {
                ch == '&' -> append("&amp;")
                ch == '<' -> append("&lt;")
                ch == '>' -> append("&gt;")
                ch == '"' -> append("&quot;")
                ch == '\n' || ch == '\t' -> append(ch)
                ch < ' ' -> {}                     // 엑셀이 못 읽는 제어 문자는 뺌
                else -> append(ch)
            }
        }
    }

    /** yyyy-MM-dd → 엑셀 날짜 숫자 (1899-12-30 부터 지난 날 수) */
    fun dateSerial(d: String): Long? {
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})$""").find(d.trim()) ?: return null
        val (y, mo, da) = m.destructured
        return try {
            java.time.LocalDate.of(y.toInt(), mo.toInt(), da.toInt()).toEpochDay() + 25569
        } catch (e: Exception) { null }
    }

    // 0 기본, 1 제목줄(남색), 2 본문 글, 3 본문 날짜, 4 본문 숫자, 5 업체 입력칸(노랑), 6 업체 입력 날짜
    private val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<numFmts count="1"><numFmt numFmtId="164" formatCode="yyyy\-mm\-dd"/></numFmts>
<fonts count="2"><font><sz val="10"/><name val="맑은 고딕"/><family val="3"/><charset val="129"/></font><font><b/><sz val="10"/><color rgb="FFFFFFFF"/><name val="맑은 고딕"/><family val="3"/><charset val="129"/></font></fonts>
<fills count="4"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FF1F3A5F"/><bgColor indexed="64"/></patternFill></fill><fill><patternFill patternType="solid"><fgColor rgb="FFFFF7E0"/><bgColor indexed="64"/></patternFill></fill></fills>
<borders count="2"><border><left/><right/><top/><bottom/><diagonal/></border><border><left style="thin"><color rgb="FFB0B7C3"/></left><right style="thin"><color rgb="FFB0B7C3"/></right><top style="thin"><color rgb="FFB0B7C3"/></top><bottom style="thin"><color rgb="FFB0B7C3"/></bottom><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="7">
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
<xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment vertical="center" wrapText="1"/></xf>
<xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="0" fillId="3" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment vertical="center" wrapText="1"/></xf>
<xf numFmtId="164" fontId="0" fillId="3" borderId="1" xfId="0" applyNumberFormat="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
</cellXfs>
<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>"""
}
