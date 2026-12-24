package com.azlinx.app.core

import android.system.Os
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

data class ExtractStats(
    val files: Int,
    val dirs: Int,
    val symlinks: Int
)

/**
 * Pure Kotlin .tar.gz and .tar.xz extractor preserving POSIX executable bits,
 * symlinks, hardlinks, PAX extended headers (bsdtar/Arch/Kali), and merged-usr safety.
 */
object TarGzExtractor {

    fun extractArchive(
        archiveFile: File,
        destDir: File,
        onProgress: ((Int) -> Unit)? = null
    ): ExtractStats {
        destDir.mkdirs()
        val lower = archiveFile.name.lowercase()
        val rawIn = BufferedInputStream(FileInputStream(archiveFile), 65536)
        val tarStream: InputStream = when {
            lower.endsWith(".tar.xz") || lower.endsWith(".txz") -> XZInputStream(rawIn)
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> GZIPInputStream(rawIn, 65536)
            else -> rawIn
        }
        val stats = tarStream.use { stream ->
            extractTar(stream, destDir, onProgress)
        }
        flattenSingleWrapperDirIfNeeded(destDir)
        return stats
    }

    fun extractTarGz(tarGzFile: File, destDir: File): ExtractStats =
        extractArchive(tarGzFile, destDir)

    /**
     * Some rootfs archives (e.g. Kali NetHunter or proot-distro tarballs) wrap everything
     * inside a single top-level directory like `kali-arm64/` or `archlinux-aarch64/`.
     * Detect and promote that inner directory to `destDir` automatically.
     */
    private fun flattenSingleWrapperDirIfNeeded(destDir: File) {
        if (File(destDir, "etc").exists() || File(destDir, "usr").exists()) return
        val children = destDir.listFiles()?.filter { it.name != "." && it.name != ".." } ?: return
        if (children.size == 1 && children[0].isDirectory) {
            val inner = children[0]
            if (File(inner, "etc").exists() || File(inner, "usr").exists()) {
                val innerItems = inner.listFiles() ?: return
                for (item in innerItems) {
                    val target = File(destDir, item.name)
                    if (!item.renameTo(target)) {
                        try {
                            Os.rename(item.absolutePath, target.absolutePath)
                        } catch (_: Exception) {
                        }
                    }
                }
                inner.delete()
            }
        }
    }

    private fun extractTar(
        input: InputStream,
        destDir: File,
        onProgress: ((Int) -> Unit)?
    ): ExtractStats {
        val header = ByteArray(512)
        val buffer = ByteArray(32768)
        var longLinkName: String? = null
        var longName: String? = null
        var paxPath: String? = null
        var paxLinkPath: String? = null

        var fileCount = 0
        var dirCount = 0
        var symlinkCount = 0
        var totalEntries = 0

        val destCanonical = destDir.canonicalPath

        while (true) {
            val read = readFully(input, header)
            if (read < 512) break
            if (header.all { it == 0.toByte() }) break

            val rawName = parseString(header, 0, 100)
            val mode = parseOctal(header, 100, 8)
            val size = parseOctal(header, 124, 12)
            val typeFlag = header[156].toInt().toChar()
            val linkName = parseString(header, 157, 100)
            val prefix = parseString(header, 345, 155)

            // GNU long name / long link entries
            if (typeFlag == 'L' || typeFlag == 'K') {
                val data = readExactBytes(input, size)
                skipPadding(input, size)
                val str = String(data, Charsets.UTF_8).trimEnd('\u0000')
                if (typeFlag == 'L') longName = str else longLinkName = str
                continue
            }

            // PAX extended headers ('x' applies to next file, 'g' is global)
            if (typeFlag == 'x' || typeFlag == 'g') {
                val data = readExactBytes(input, size)
                skipPadding(input, size)
                if (typeFlag == 'x') {
                    val parsed = parsePaxRecords(data)
                    parsed["path"]?.let { paxPath = it }
                    parsed["linkpath"]?.let { paxLinkPath = it }
                }
                continue
            }

            var fullName = paxPath ?: longName ?: if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
            val actualLink = paxLinkPath ?: longLinkName ?: linkName
            paxPath = null
            paxLinkPath = null
            longName = null
            longLinkName = null

            fullName = fullName.removePrefix("./").removePrefix("/")
            if (fullName.isEmpty() || fullName == "." || fullName.split("/").any { it == ".." }) {
                skipExact(input, size)
                skipPadding(input, size)
                continue
            }

            val outFile = resolveSafeOutputFile(destDir, destCanonical, fullName)
            if (outFile == null) {
                skipExact(input, size)
                skipPadding(input, size)
                continue
            }

            when (typeFlag) {
                '5' -> {
                    if (!isSymlink(outFile)) {
                        outFile.mkdirs()
                        applyMode(outFile, mode or 0x1C0L)
                    }
                    dirCount++
                }
                '2' -> {
                    outFile.parentFile?.mkdirs()
                    deleteIgnoringSymlinkTarget(outFile)
                    try {
                        Os.symlink(actualLink, outFile.absolutePath)
                        symlinkCount++
                    } catch (_: Exception) {
                    }
                }
                '1' -> {
                    outFile.parentFile?.mkdirs()
                    val cleanTarget = actualLink.removePrefix("./").removePrefix("/")
                    val target = resolveSafeOutputFile(destDir, destCanonical, cleanTarget)
                    deleteIgnoringSymlinkTarget(outFile)
                    if (target != null) {
                        try {
                            Os.link(target.absolutePath, outFile.absolutePath)
                            fileCount++
                        } catch (_: Exception) {
                            if (target.exists() && target.isFile) {
                                target.copyTo(outFile, overwrite = true)
                                applyMode(outFile, mode)
                                fileCount++
                            }
                        }
                    }
                }
                '0', '\u0000' -> {
                    outFile.parentFile?.mkdirs()
                    deleteIgnoringSymlinkTarget(outFile)
                    try {
                        FileOutputStream(outFile).use { fos ->
                            var remaining = size
                            while (remaining > 0) {
                                val toRead = minOf(remaining, buffer.size.toLong()).toInt()
                                val n = input.read(buffer, 0, toRead)
                                if (n <= 0) break
                                fos.write(buffer, 0, n)
                                remaining -= n
                            }
                        }
                        applyMode(outFile, mode)
                        fileCount++
                    } catch (_: Exception) {
                        skipExact(input, 0)
                    }
                }
                else -> {
                    // Skip device nodes (char/block/fifo) cleanly
                    skipExact(input, size)
                }
            }
            skipPadding(input, size)

            totalEntries++
            if (onProgress != null && totalEntries % 500 == 0) {
                onProgress(totalEntries)
            }
        }

        val busybox = File(destDir, "bin/busybox")
        if (busybox.exists()) {
            applyMode(busybox, 0x1EDL)
        }

        return ExtractStats(files = fileCount, dirs = dirCount, symlinks = symlinkCount)
    }

    /**
     * Resolves parent directories inside `destDir` without ever escaping into the Android host
     * filesystem when an archive contains merged-usr symlinks like `bin -> /usr/bin`.
     */
    private fun resolveSafeOutputFile(destDir: File, destCanonical: String, relPath: String): File? {
        val parts = relPath.split("/").filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty()) return null
        var current = destDir
        for (i in 0 until parts.size - 1) {
            var next = File(current, parts[i])
            if (isSymlink(next)) {
                val linkTarget = try { Os.readlink(next.absolutePath) } catch (_: Exception) { null }
                if (linkTarget != null) {
                    val resolved = if (linkTarget.startsWith("/")) {
                        File(destDir, linkTarget.removePrefix("/"))
                    } else {
                        File(current, linkTarget)
                    }
                    val canon = try { resolved.canonicalPath } catch (_: Exception) { null }
                    if (canon == null || (!canon.startsWith(destCanonical))) {
                        return null
                    }
                    resolved.mkdirs()
                    next = resolved
                }
            } else if (!next.exists()) {
                next.mkdirs()
            }
            current = next
        }
        return File(current, parts.last())
    }

    private fun isSymlink(file: File): Boolean {
        return try {
            val st = Os.lstat(file.absolutePath)
            (st.st_mode and 0xF000) == 0xA000
        } catch (_: Exception) {
            false
        }
    }

    private fun parsePaxRecords(data: ByteArray): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var offset = 0
        while (offset < data.size) {
            var spaceIdx = offset
            while (spaceIdx < data.size && data[spaceIdx] != ' '.code.toByte()) spaceIdx++
            if (spaceIdx >= data.size) break
            val lenStr = String(data, offset, spaceIdx - offset, Charsets.UTF_8).trim()
            val recLen = lenStr.toIntOrNull() ?: break
            if (recLen <= 0 || offset + recLen > data.size) break
            val recContent = String(data, spaceIdx + 1, recLen - (spaceIdx - offset) - 1, Charsets.UTF_8)
                .trimEnd('\n')
            val eqIdx = recContent.indexOf('=')
            if (eqIdx > 0) {
                val key = recContent.substring(0, eqIdx)
                val value = recContent.substring(eqIdx + 1)
                result[key] = value
            }
            offset += recLen
        }
        return result
    }

    private fun deleteIgnoringSymlinkTarget(file: File) {
        try {
            Os.remove(file.absolutePath)
        } catch (_: Exception) {
            if (file.exists()) file.delete()
        }
    }

    private fun applyMode(file: File, mode: Long) {
        try {
            val cleanMode = (mode and 0x1FF).toInt()
            if (cleanMode > 0) {
                Os.chmod(file.absolutePath, cleanMode)
            }
        } catch (_: Exception) {
            if ((mode and 0x49L) != 0L) {
                file.setExecutable(true, false)
            }
        }
    }

    private fun readFully(input: InputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = input.read(buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun readExactBytes(input: InputStream, size: Long): ByteArray {
        val out = ByteArray(size.toInt())
        readFully(input, out)
        return out
    }

    private fun skipExact(input: InputStream, size: Long) {
        var rem = size
        val tmp = ByteArray(4096)
        while (rem > 0) {
            val n = input.read(tmp, 0, minOf(rem, tmp.size.toLong()).toInt())
            if (n <= 0) break
            rem -= n
        }
    }

    private fun skipPadding(input: InputStream, size: Long) {
        val mod = (size % 512L).toInt()
        if (mod != 0) {
            skipExact(input, (512 - mod).toLong())
        }
    }

    private fun parseString(buf: ByteArray, offset: Int, length: Int): String {
        var end = offset
        val limit = offset + length
        while (end < limit && buf[end] != 0.toByte()) end++
        return String(buf, offset, end - offset, Charsets.UTF_8).trim()
    }

    private fun parseOctal(buf: ByteArray, offset: Int, length: Int): Long {
        val s = parseString(buf, offset, length)
        if (s.isEmpty()) return 0L
        return s.toLongOrNull(8) ?: 0L
    }
}
