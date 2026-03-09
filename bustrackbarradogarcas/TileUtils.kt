package com.example.bustrackbarradogarcas

import android.content.Context
import java.io.File

object TileUtils {

    fun copyTiles(context: Context) {
        val outDir = File(context.filesDir, "tiles")

        if (outDir.exists()) return

        outDir.mkdirs()

        val assetManager = context.assets

        fun copyDir(path: String, dest: File) {
            dest.mkdirs()
            val list = assetManager.list(path) ?: return
            for (name in list) {
                val subPath = "$path/$name"
                val outFile = File(dest, name)

                if (assetManager.list(subPath)?.isNotEmpty() == true) {
                    copyDir(subPath, outFile)
                } else {
                    assetManager.open(subPath).use { input ->
                        outFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }
        }

        copyDir("offline_tiles", outDir)
    }
}
