package com.atmos.engine.renderer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.random.Random

internal fun crystalAtlas(): Bitmap {
    val cell = 128
    val bitmap = Bitmap.createBitmap(cell * 4, cell * 2, Bitmap.Config.ARGB_8888)
    bitmap.eraseColor(Color.BLACK)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    for (form in 0..7) {
        canvas.save()
        canvas.translate((form % 4 + .5f) * cell, (form / 4 + .5f) * cell)
        paint.color = Color.WHITE
        if (form >= 4) {
            val random = Random(form * 917)
            val span = when (form) { 4 -> 27f; 5 -> 43f; 6 -> 14f; else -> 39f }
            for (i in 0..210) {
                val x = (random.nextFloat() + random.nextFloat() - 1f) * span
                val y = (random.nextFloat() + random.nextFloat() - 1f) * span
                val size = when (form) { 4 -> 3f; 5 -> 7f; 6 -> 1.7f; else -> 5.2f }
                paint.color = Color.rgb(74 + random.nextInt(170), 74 + random.nextInt(170), 180)
                canvas.drawCircle(x, y, size * (.45f + random.nextFloat()), paint)
            }
        } else {
            for (arm in 0..5) {
                canvas.save()
                canvas.rotate(arm * 60f + if (form == 2) 15f else 0f)
                val length = if (form == 2 && arm % 3 != 0) 32f else 55f
                paint.strokeWidth = if (form == 3) 4f else 2.7f
                canvas.drawLine(0f, 0f, 0f, -length, paint)
                val branches = if (form == 0) 2 else 3
                for (branch in 0 until branches) {
                    val pivot = length * (.32f + .18f * branch)
                    val width = when (form) { 1 -> 12f; 2 -> 5f; 3 -> 17f; else -> 10f }
                    val tip = pivot + width * .86f
                    paint.strokeWidth = 2.15f
                    canvas.drawLine(0f, -pivot, width, -tip, paint)
                    canvas.drawLine(0f, -pivot, -width, -tip, paint)
                    if (form == 1) {
                        canvas.drawLine(width * .49f, -(pivot + 5f), width + 2f, -(tip + 6f), paint)
                        canvas.drawLine(-width * .49f, -(pivot + 5f), -width - 2f, -(tip + 6f), paint)
                    }
                    if (form == 3) {
                        canvas.drawLine(width, -tip, 0f, -(tip + 7f), paint)
                        canvas.drawLine(-width, -tip, 0f, -(tip + 7f), paint)
                    }
                }
                canvas.restore()
            }
            canvas.drawCircle(0f, 0f, if (form == 3) 7f else 4f, paint)
        }
        canvas.restore()
    }
    return bitmap
}
