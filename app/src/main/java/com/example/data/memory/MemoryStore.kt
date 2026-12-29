package com.example.data.memory

import com.example.domain.model.MemoryFile
import com.example.domain.model.MemorySnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile

class MemoryStore(private val dir: File) {

    private val lock = Mutex()

    private fun file(f: MemoryFile): File {
        if (!dir.exists()) dir.mkdirs()
        return File(dir, f.fileName)
    }

    suspend fun read(f: MemoryFile): String = withContext(Dispatchers.IO) {
        lock.withLock {
            runCatching { file(f).takeIf { it.exists() }?.readText().orEmpty() }.getOrDefault("")
        }
    }

    suspend fun write(f: MemoryFile, content: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            val target = file(f)
            val tmp = File(dir, "${f.fileName}.tmp")
            tmp.writeText(content)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    suspend fun append(f: MemoryFile, line: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            val target = file(f)
            val needsLeadingNewline = if (target.exists() && target.length() > 0L) {
                RandomAccessFile(target, "r").use { raf ->
                    raf.seek(target.length() - 1)
                    raf.readByte().toInt().toChar() != '\n'
                }
            } else {
                false
            }
            target.appendText(buildString {
                if (needsLeadingNewline) appendLine()
                appendLine("- $line")
            })
        }
    }

    suspend fun snapshot(): MemorySnapshot = withContext(Dispatchers.IO) {
        MemorySnapshot(read(MemoryFile.USER), read(MemoryFile.AGENT))
    }
}
