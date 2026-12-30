package de.maass.nasmixes.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.util.Log
import de.maass.nasmixes.R
import java.io.File
import kotlin.math.absoluteValue

/**
 * Cover for tracks without embedded artwork: the same gradient + music note the app draws itself,
 * rendered once per palette into a PNG. System surfaces (media notification, lock screen,
 * Quick Settings player, Bluetooth) need a real image; without one they show an empty tile.
 */
object PlaceholderArt {
    /** Shared with the Compose placeholder so app and system look the same. */
    val palettes: List<Pair<Long, Long>> = listOf(
        0xFF6A3093 to 0xFFA044FF,
        0xFF1D976C to 0xFF93F9B9,
        0xFFEB3349 to 0xFFF45C43,
        0xFF2193B0 to 0xFF6DD5ED,
        0xFFDA4453 to 0xFF89216B,
        0xFFF7971E to 0xFFFFD200,
    )

    private const val VERSION = 1
    private const val SIZE = 720
    private var dir: File? = null

    fun paletteIndex(seed: String) = seed.hashCode().absoluteValue % palettes.size

    /** Renders the PNGs if missing. Cheap after the first run; call off the main thread. */
    @Synchronized
    fun init(context: Context) {
        val d = File(context.filesDir, "art").apply { mkdirs() }
        palettes.indices.forEach { i ->
            val f = File(d, name(i))
            if (!f.exists()) runCatching { render(context, i, f) }.onFailure { Log.w("PlaceholderArt", "render $i", it) }
        }
        dir = d
    }

    fun uriFor(seed: String): Uri? =
        dir?.let { File(it, name(paletteIndex(seed))) }?.takeIf { it.exists() }?.let(Uri::fromFile)

    /** The app draws its own vector placeholder, so it hides these files. */
    fun isPlaceholder(uri: Uri?): Boolean = uri?.path?.let { File(it).parentFile?.name == "art" } == true

    private fun name(i: Int) = "placeholder_v${VERSION}_$i.png"

    private fun render(context: Context, i: Int, target: File) {
        val (from, to) = palettes[i]
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), from.toInt(), to.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), paint)
        // note at ~36% of the side, centred: also survives the circular / rounded crops of system UI
        val note = context.getDrawable(R.drawable.ic_stat_music)!!.mutate()
        val n = (SIZE * 0.36f).toInt()
        val o = (SIZE - n) / 2
        note.setBounds(o, o, o + n, o + n)
        note.setTint(0xD9FFFFFF.toInt())
        note.draw(canvas)
        val tmp = File(target.parentFile, target.name + ".part")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(target)
        bmp.recycle()
    }
}
