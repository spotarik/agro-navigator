package ua.agronavigator

import android.content.Context
import android.graphics.BitmapFactory
import android.widget.ImageView
import java.io.File

/**
 * Pictures of the machines kept in the app's storage instead of the published drawings. A build may
 * bring them in assets/own; from storage they go on working after an update that has none.
 */
object OwnPictures {
    fun import(context: Context) {
        val names = context.assets.list(ASSETS).orEmpty()
        if (names.isEmpty()) return
        val folder = folder(context).apply { mkdirs() }
        for (name in names) {
            val target = File(folder, name)
            if (target.exists()) continue
            // Renamed when complete, so a half-written picture is never used.
            val part = File(folder, "$name.part")
            context.assets.open("$ASSETS/$name").use { from -> part.outputStream().use(from::copyTo) }
            part.renameTo(target)
        }
    }

    /** Shows the person's own picture for a drawable, or the drawable itself. */
    fun show(view: ImageView, drawable: Int) {
        val name = view.resources.getResourceEntryName(drawable)
        val own = File(folder(view.context), "$name.webp").takeIf(File::exists)?.let { BitmapFactory.decodeFile(it.path) }
        if (own != null) view.setImageBitmap(own) else view.setImageResource(drawable)
    }

    private fun folder(context: Context) = File(context.filesDir, "pictures")

    private const val ASSETS = "own"
}
