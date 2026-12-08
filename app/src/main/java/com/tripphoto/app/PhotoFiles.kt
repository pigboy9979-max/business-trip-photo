package com.tripphoto.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File

/** 사진 파일 용량 관리 (업무용: 1MB 이하) 와 휴대폰 갤러리에 원본 남기기 */
object PhotoFiles {
    const val MAX_BYTES = 1_000_000
    private const val MAX_SIDE = 2048

    /** 그림을 1MB 이하 JPG 바이트로 (화질을 조금씩 낮추고, 그래도 크면 크기를 줄임) */
    fun jpegUnder(src: Bitmap, maxBytes: Int = MAX_BYTES): ByteArray {
        var bmp = src
        val long = maxOf(bmp.width, bmp.height)
        if (long > MAX_SIDE) {
            val s = MAX_SIDE.toFloat() / long
            bmp = Bitmap.createScaledBitmap(src, (src.width * s).toInt(), (src.height * s).toInt(), true)
        }
        try {
            while (true) {
                for (q in intArrayOf(88, 80, 72, 64)) {
                    val bos = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, q, bos)
                    if (bos.size() <= maxBytes) return bos.toByteArray()
                }
                val smaller = Bitmap.createScaledBitmap(bmp, (bmp.width * 0.8f).toInt(), (bmp.height * 0.8f).toInt(), true)
                if (bmp !== src) bmp.recycle()
                bmp = smaller
            }
        } finally {
            if (bmp !== src) bmp.recycle()
        }
    }

    private val KEEP_TAGS = arrayOf(
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
    )

    /**
     * 사진 파일을 바로 세운 방향으로, 1MB 이하로 다시 저장.
     * 촬영 시각·GPS 같은 정보는 그대로 옮겨 둠.
     */
    fun shrink(file: File) {
        try {
            val oldExif = ExifInterface(file.path)
            val upright = oldExif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) ==
                ExifInterface.ORIENTATION_NORMAL
            if (file.length() <= MAX_BYTES && upright) return
            val kept = KEEP_TAGS.associateWith { oldExif.getAttribute(it) }
            val bmp = loadBitmap(file.path, 1600) ?: return
            val bytes = jpegUnder(bmp)
            bmp.recycle()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeBytes(bytes)
            val exif = ExifInterface(tmp.path)
            kept.forEach { (k, v) -> if (v != null) exif.setAttribute(k, v) }
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            exif.saveAttributes()
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        } catch (e: Exception) {
            // 줄이기에 실패해도 원래 사진은 그대로 사용
        }
    }

    /** 휴대폰 갤러리 '출장사진/원본' 앨범에 사진 한 장 복사 */
    fun saveOriginal(context: Context, file: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !file.exists()) return
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "출장사진_" + file.name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/출장사진/원본")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return
            context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
        } catch (e: Exception) {
        }
    }
}
