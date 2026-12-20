package com.robining.games.map

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/** Rebuildable route PNGs. Use one instance per directory. Callbacks run on the writer thread. */
public class RouteThumbnailCache(private val directory: String, private val version: Int = 1) {
    init {
        require(directory.isNotBlank() && directory !in setOf(".", "..") && '/' !in directory)
    }

    private val writer = Executors.newSingleThreadExecutor()

    public fun file(context: Context, id: Long): File = path(context.filesDir, id)

    internal fun path(root: File, id: Long): File = File(File(root, directory), "route-v$version-$id.png")

    public fun save(context: Context, id: Long, bitmap: Bitmap, onSaved: (File?) -> Unit = {}) {
        val target = file(context, id)
        writer.execute {
            onSaved(writePng(target) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) })
        }
    }

    internal fun writePng(target: File, encode: (FileOutputStream) -> Boolean): File? {
        val parent = target.parentFile ?: return null
        val tmp = File(parent, ".${target.name}.tmp")
        return runCatching {
            check(parent.isDirectory || parent.mkdirs())
            FileOutputStream(tmp).use { stream ->
                check(encode(stream))
                stream.fd.sync()
            }
            // Both files live in the same app directory. Keep the old image on any failure.
            check(tmp.renameTo(target))
            target
        }.getOrElse {
            tmp.delete()
            null
        }
    }

    public fun remove(context: Context, id: Long): Unit = removeAll(context, listOf(id))

    public fun removeAll(context: Context, ids: Collection<Long>) {
        val root = context.filesDir
        val snapshot = ids.toList()
        writer.execute { snapshot.forEach { path(root, it).delete() } }
    }
}
