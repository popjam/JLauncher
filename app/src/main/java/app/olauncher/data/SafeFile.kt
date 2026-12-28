package app.olauncher.data

import java.io.File
import java.io.FileOutputStream

internal object SafeFile {

    fun replace(file: File, previous: File, text: String, keepOld: Boolean) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray())
            out.fd.sync()
        }
        if (keepOld && file.exists()) file.renameTo(previous)
        check(tmp.renameTo(file)) { "Couldn't replace ${file.name}" }
    }
}
