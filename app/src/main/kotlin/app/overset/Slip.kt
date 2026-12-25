package app.overset

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.text.LineBreaker
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Prints one line on a slip of paper and offers it to other apps as a picture with its text. */
suspend fun shareSlip(context: Context, line: TrayLine): Boolean {
    val text = line.text.shown()
    val credit = context.getString(R.string.found_inside, line.label)
    val uri = try {
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "slips").apply { mkdirs() }
            // The app that got the last slip may still be sending it.
            dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000 }?.forEach { it.delete() }
            val file = File(dir, "overset-${System.currentTimeMillis()}.png")
            val slip = print(context, text, credit)
            file.outputStream().use { slip.compress(Bitmap.CompressFormat.PNG, 100, it) }
            FileProvider.getUriForFile(context, "app.overset.slips", file)
        }
    } catch (_: IOException) {
        return false
    }
    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TEXT, "“$text”\n$credit").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, null))
    return true
}

private fun print(context: Context, text: String, credit: String): Bitmap {
    val width = 1200
    val margin = 88
    val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = context.resources.getFont(R.font.league_gothic); color = Day.ink.toArgb() }
    var set: StaticLayout
    var size = 210f
    do {
        ink.textSize = size
        set = StaticLayout.Builder.obtain(text, 0, text.length, ink, width - 2 * margin).setIncludePad(false).setLineSpacing(0f, 0.86f)
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED).build()
        size *= 0.92f
    } while (size > 60f && (set.height > 900 || text.split(' ').any { ink.measureText(it) > width - 2 * margin }))
    val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = context.resources.getFont(R.font.schibsted); color = Day.inkQuiet.toArgb(); textSize = 36f }
    val foot = StaticLayout.Builder.obtain(credit, 0, credit.length, small, width - 2 * margin).build()
    val slip = createBitmap(width, margin + set.height + 72 + foot.height + margin)
    Canvas(slip).apply {
        drawColor(Day.paper.toArgb())
        translate(margin.toFloat(), margin.toFloat())
        set.draw(this)
        translate(0f, set.height + 72f)
        foot.draw(this)
    }
    return slip
}
