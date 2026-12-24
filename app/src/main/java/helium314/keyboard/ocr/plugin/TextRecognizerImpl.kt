// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.ocr.plugin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.os.Build
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import helium314.keyboard.latin.ocr.ITextRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

class TextRecognizerImpl : ITextRecognizer {

    companion object {
        private const val TAG = "TextRecognizerImpl"
        private const val PREF_OCR_SCRIPT = "pref_ocr_script"
    }

    private var pluginContext: Context? = null
    private var devanagariRecognizer: TextRecognizer? = null
    private var chineseRecognizer: TextRecognizer? = null
    private var japaneseRecognizer: TextRecognizer? = null
    private var koreanRecognizer: TextRecognizer? = null
    private var latinRecognizer: TextRecognizer? = null

    private var isInitialized = false

    override fun getInterfaceVersion(): Int = 1

    override fun getScriptName(): String = "universal"

    override fun getDisplayName(): String = "Universal (All Scripts)"

    override fun isAvailable(): Boolean = isInitialized && (
        devanagariRecognizer != null ||
        chineseRecognizer != null ||
        japaneseRecognizer != null ||
        koreanRecognizer != null ||
        latinRecognizer != null
    )

    override fun init(context: Context) {
        if (isInitialized) return
        this.pluginContext = context
        try {
            ensureNativeLibrariesLoaded()
            ensureMlKitInitialized(context)
            initRecognizers()
            isInitialized = (
                devanagariRecognizer != null ||
                chineseRecognizer != null ||
                japaneseRecognizer != null ||
                koreanRecognizer != null ||
                latinRecognizer != null
            )
            Log.i(TAG, "OCR Plugin initialized successfully (${getDisplayName()})")
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to initialize TextRecognizerImpl", e)
            isInitialized = false
        }
    }

    private fun ensureNativeLibrariesLoaded() {
        try {
            System.loadLibrary("mlkit_google_ocr_pipeline")
            Log.i(TAG, "Loaded mlkit_google_ocr_pipeline")
        } catch (e: Throwable) {
            Log.w(TAG, "Could not explicitly load mlkit_google_ocr_pipeline (might already be loaded)", e)
        }
    }

    private fun ensureMlKitInitialized(ctx: Context) {
        try {
            val mlKitContextClass = Class.forName("com.google.mlkit.common.sdkinternal.MlKitContext")
            try {
                val field = mlKitContextClass.getDeclaredField("zzb")
                field.isAccessible = true
                field.set(null, null)
            } catch (_: Throwable) {}

            try {
                val initMethodSimple = mlKitContextClass.getDeclaredMethod("initialize", Context::class.java)
                initMethodSimple.invoke(null, ctx)
                Log.i(TAG, "MlKitContext.initialize(Context) completed")
                return
            } catch (_: Throwable) {}

            val registrars = mutableListOf<Any>()
            try {
                registrars.add(Class.forName("com.google.mlkit.common.internal.CommonComponentRegistrar").getConstructor().newInstance())
            } catch (_: Throwable) {}
            try {
                registrars.add(Class.forName("com.google.mlkit.vision.common.internal.VisionCommonRegistrar").getConstructor().newInstance())
            } catch (_: Throwable) {}
            try {
                registrars.add(Class.forName("com.google.mlkit.vision.text.internal.TextRegistrar").getConstructor().newInstance())
            } catch (_: Throwable) {}

            val initMethod = mlKitContextClass.getDeclaredMethod(
                "initialize",
                Context::class.java,
                List::class.java
            )
            initMethod.invoke(null, ctx, registrars)
            Log.i(TAG, "MlKitContext.initialize(Context, List) completed")
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to initialize MlKitContext", e)
        }
    }

    private fun initRecognizers() {
        try {
            devanagariRecognizer = TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
            Log.i(TAG, "Initialized Devanagari text recognizer")
        } catch (e: Throwable) {
            Log.w(TAG, "Could not initialize Devanagari recognizer", e)
        }
        try {
            chineseRecognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            Log.i(TAG, "Initialized Chinese text recognizer")
        } catch (e: Throwable) {
            Log.w(TAG, "Could not initialize Chinese recognizer", e)
        }
        try {
            japaneseRecognizer = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
            Log.i(TAG, "Initialized Japanese text recognizer")
        } catch (e: Throwable) {
            Log.w(TAG, "Could not initialize Japanese recognizer", e)
        }
        try {
            koreanRecognizer = TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
            Log.i(TAG, "Initialized Korean text recognizer")
        } catch (e: Throwable) {
            Log.w(TAG, "Could not initialize Korean recognizer", e)
        }
        try {
            latinRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            Log.i(TAG, "Initialized Latin text recognizer")
        } catch (e: Throwable) {
            Log.w(TAG, "Could not initialize Latin recognizer", e)
        }
    }

    override fun recognize(bitmap: Bitmap, keepLineBreaks: Boolean): List<String>? {
        val scriptPref = getSelectedScript()
        val image = InputImage.fromBitmap(bitmap, 0)
        Log.i(TAG, "recognize() invoked: image=${bitmap.width}x${bitmap.height}, scriptPref=$scriptPref")

        // If user selected a specific script, run only that recognizer
        val selectedRecognizer = when (scriptPref) {
            "devanagari" -> devanagariRecognizer ?: latinRecognizer
            "chinese" -> chineseRecognizer ?: latinRecognizer
            "japanese" -> japaneseRecognizer ?: latinRecognizer
            "korean" -> koreanRecognizer ?: latinRecognizer
            "latin" -> latinRecognizer
            else -> null
        }

        if (selectedRecognizer != null) {
            return runSingleRecognizer(selectedRecognizer, image)
        }

        // "all" / Universal mode: run all available composite recognizers
        val activeRecognizers = listOfNotNull(
            devanagariRecognizer,
            chineseRecognizer,
            japaneseRecognizer,
            koreanRecognizer
        ).ifEmpty { listOfNotNull(latinRecognizer) }

        if (activeRecognizers.isEmpty()) {
            // an empty result means "no text in the image", so a failure has to be thrown
            throw IllegalStateException("no text recognizer could be started")
        }

        val results = mutableListOf<Text>()
        var failure: Throwable? = null
        for (rec in activeRecognizers) {
            try {
                val task = rec.process(image)
                val text = Tasks.await(task, 15, TimeUnit.SECONDS)
                if (text != null && text.text.isNotBlank()) {
                    Log.i(TAG, "Recognizer pass produced ${text.textBlocks.size} blocks: ${text.text.take(60)}")
                    results.add(text)
                }
            } catch (e: Throwable) {
                Log.w(TAG, "Recognizer pass failed for $rec", e)
                failure = e
            }
        }

        if (results.isEmpty()) {
            failure?.let { throw it }
            Log.w(TAG, "No text recognized across all active recognizers")
            return emptyList()
        }
        val merged = mergePasses(results)
        Log.i(TAG, "Final merged and deduplicated text lines: ${merged.size}")
        return merged
    }

    private fun getSelectedScript(): String {
        return try {
            val ctx = pluginContext ?: return "all"
            val targetCtx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !ctx.isDeviceProtectedStorage) {
                ctx.createDeviceProtectedStorageContext() ?: ctx
            } else {
                ctx
            }
            val prefs = targetCtx.getSharedPreferences("${targetCtx.packageName}_preferences", Context.MODE_PRIVATE)
            prefs.getString(PREF_OCR_SCRIPT, "all") ?: "all"
        } catch (_: Throwable) {
            "all"
        }
    }

    private fun runSingleRecognizer(rec: TextRecognizer, image: InputImage): List<String>? {
        return try {
            val task = rec.process(image)
            val result = Tasks.await(task, 25, TimeUnit.SECONDS) ?: return null
            Log.i(TAG, "Single recognizer produced ${result.textBlocks.size} blocks: ${result.text.take(60)}")
            val lines = mutableListOf<String>()
            for (block in result.textBlocks) {
                for (line in block.lines) {
                    if (line.text.isNotBlank()) {
                        lines.add(line.text.trim())
                    }
                }
            }
            lines
        } catch (e: Throwable) {
            Log.e(TAG, "Single recognizer failed", e)
            throw e
        }
    }

    /** [box] is upright: the tilt of the photo is taken out, so neighbouring lines do not overlap. */
    private class Line(val text: String, val box: RectF?, val score: Int) {
        val length = text.count { !it.isWhitespace() }
    }

    /** Starts with the best pass, in its own reading order, and adds what the other passes read better or alone. */
    private fun mergePasses(results: List<Text>): List<String> {
        val angle = tiltOf(results)
        val passes = results.map { readLines(it, angle) }.sortedByDescending { pass -> pass.sumOf { it.score } }
        val merged = passes.first().toMutableList()
        passes.drop(1).forEach { addPass(merged, it) }
        return merged.map { it.text }
    }

    /** Angle of the text in radians, 0 if it is not a small tilt (vertical or upside-down text). */
    private fun tiltOf(results: List<Text>): Double {
        var dx = 0.0
        var dy = 0.0
        for (line in results.flatMap { it.textBlocks }.flatMap { it.lines }) {
            val corners = line.cornerPoints?.takeIf { it.size == 4 } ?: continue
            dx += corners[1].x - corners[0].x
            dy += corners[1].y - corners[0].y
        }
        val angle = atan2(dy, dx)
        return if (abs(angle) > Math.PI / 4) 0.0 else angle
    }

    private fun readLines(result: Text, angle: Double): List<Line> =
        result.textBlocks.flatMap { it.lines }.filter { it.text.isNotBlank() }.map { line ->
            val text = line.text.trim()
            Line(text, uprightBox(line, angle), computeScriptScore(text))
        }

    private fun uprightBox(line: Text.Line, angle: Double): RectF? {
        val corners = line.cornerPoints?.takeIf { it.size == 4 } ?: return line.boundingBox?.let { RectF(it) }
        val xs = corners.map { (it.x * cos(angle) + it.y * sin(angle)).toFloat() }
        val ys = corners.map { (it.y * cos(angle) - it.x * sin(angle)).toFloat() }
        return RectF(xs.min(), ys.min(), xs.max(), ys.max())
    }

    /** Lines are only compared with lines of other passes: one pass reads each line of the image once. */
    private fun addPass(merged: MutableList<Line>, pass: List<Line>) {
        val before = merged.toList()
        val left = pass.toMutableList()
        while (left.isNotEmpty()) {
            // all lines of both sides that cover the same area, for example a full line and its two halves
            val theirs = mutableSetOf(left.removeAt(0))
            var ours: List<Line>
            do {
                ours = before.filter { line -> theirs.any { isSameLine(line, it) } }
                val more = left.filter { line -> ours.any { isSameLine(it, line) } }
                theirs += more
                left -= more.toSet()
            } while (more.isNotEmpty())

            val winners = pass.filter { it in theirs }
            if (ours.isEmpty()) {
                winners.forEach { merged.add(placeFor(it, merged), it) }
            } else if (isBetter(winners, ours)) {
                val start = merged.indexOf(ours.first())
                merged.removeAll(ours.toSet())
                merged.addAll(start, winners)
            }
        }
    }

    private fun isBetter(new: List<Line>, current: List<Line>): Boolean {
        val newLength = new.sumOf { it.length }
        val currentLength = current.sumOf { it.length }
        // one short misreading must not swallow several real lines, whatever its script scores
        if (current.size > 1 && newLength * 2 < currentLength) return false
        if (new.size > 1 && currentLength * 2 < newLength) return true
        val newScore = new.sumOf { it.score }
        val currentScore = current.sumOf { it.score }
        return newScore > currentScore || (newScore == currentScore && newLength > currentLength)
    }

    /** After the last line above it in the same column, else before the first one below it, else at the end. */
    private fun placeFor(line: Line, merged: List<Line>): Int {
        val box = line.box ?: return merged.size
        fun sameColumn(other: RectF) = other.left < box.right && box.left < other.right
        val above = merged.indexOfLast { it.box != null && sameColumn(it.box) && it.box.centerY() <= box.centerY() }
        if (above != -1) return above + 1
        val below = merged.indexOfFirst { it.box != null && sameColumn(it.box) }
        return if (below != -1) below else merged.size
    }

    private fun isSameLine(lineA: Line, lineB: Line): Boolean {
        val boxA = lineA.box
        val boxB = lineB.box
        // the same text at another place is a line of its own
        if (boxA == null || boxB == null) return lineA.text.equals(lineB.text, ignoreCase = true)

        val shared = RectF()
        if (!shared.setIntersect(boxA, boxB)) return false
        val minArea = minOf(boxA.width() * boxA.height(), boxB.width() * boxB.height())
        return minArea > 0 && shared.width() * shared.height() / minArea > 0.4f
    }

    private fun computeScriptScore(text: String): Int {
        var score = 0
        for (ch in text) {
            val code = ch.code
            when {
                // Devanagari (Hindi, Marathi, Sanskrit, Nepali)
                code in 0x0900..0x097F -> score += 5
                // Chinese / CJK Unified Ideographs
                code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF -> score += 5
                // Japanese Hiragana / Katakana
                code in 0x3040..0x309F || code in 0x30A0..0x30FF -> score += 5
                // Korean Hangul
                code in 0xAC00..0xD7AF || code in 0x1100..0x11FF || code in 0x3130..0x318F -> score += 5
                // Standard Latin / Digits
                ch.isLetterOrDigit() -> score += 1
            }
        }
        return score
    }

    override fun release() {
        try {
            devanagariRecognizer?.close()
            chineseRecognizer?.close()
            japaneseRecognizer?.close()
            koreanRecognizer?.close()
            latinRecognizer?.close()
        } catch (_: Throwable) {}
        devanagariRecognizer = null
        chineseRecognizer = null
        japaneseRecognizer = null
        koreanRecognizer = null
        latinRecognizer = null
        isInitialized = false
        pluginContext = null
    }
}
