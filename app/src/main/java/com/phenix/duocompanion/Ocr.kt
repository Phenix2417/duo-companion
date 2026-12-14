package com.phenix.duocompanion

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** On-device text finding (free, offline) so we know where each piece of text sits. */
object Ocr {
    data class Block(val text: String, val box: Rect, val lineCount: Int)

    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun read(b: Bitmap, cropMode: Int): List<Block> = suspendCancellableCoroutine { cont ->
        recognizer.process(InputImage.fromBitmap(b, 0))
            .addOnSuccessListener { r ->
                val top = when (cropMode) { 1 -> b.height / 2; 2 -> b.height * 2 / 3; else -> 0 }
                val out = r.textBlocks.mapNotNull { tb ->
                    val box = tb.boundingBox ?: return@mapNotNull null
                    if (box.centerY() < top) return@mapNotNull null
                    val t = tb.text.replace('\n', ' ').trim()
                    // Skip numbers-only bits (HP, scores); they stay as they are.
                    if (t.length < 2 || t.none { it.isLetter() }) null
                    else Block(t, box, tb.lines.size.coerceAtLeast(1))
                }
                if (cont.isActive) cont.resume(out)
            }
            .addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
    }
}
