package com.azlinx.app.core

import android.system.Os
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
 * Pure Kotlin .tar.gz extractor preserving POSIX executable bits, symlinks,
 * and hardlinks for Alpine Linux minirootfs without requiring external tools.
 */
object TarGzExtractor {

    fun extractTarGz(tarGzFile: File, destDir: File): ExtractStats {
        destDir.mkdirs()
        GZIPInputStream(BufferedInputStream(FileInputStream(tarGzFile), 65536)).use { gzis ->
            return extractTar(gzis, destDir)
        }
    }

    private fun extractTar(input: InputStream, destDir: File): ExtractStats {
        val header = ByteArray(512)
        val buffer = ByteArray(32768)
        var longLinkName: String? = null
        var longName: String? = null

        var fileCount = 0
        var dirCount = 0
        var symlinkCount = 0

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

            var fullName = longName ?: if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
            val actualLink = longLinkName ?: linkName
            longName = null
            longLinkName = null

            // GNU long name / long link entries
            if (typeFlag == 'L' || typeFlag == 'K') {
                val data = readExactBytes(input, size)
                skipPadding(input, size)
                val str = String(data, Charsets.UTF_8).trimEnd('\u0000')
                if (typeFlag == 'L') longName = str else longLinkName = str
                continue
            }

            // Skip PAX extended headers ('x', 'g')
            if (typeFlag == 'x' || typeFlag == 'g') {
                skipExact(input, size)
                skipPadding(input, size)
                continue
            }

            fullName = fullName.removePrefix("./").removePrefix("/")
            if (fullName.isEmpty() || fullName.contains("..")) {
                skipExact(input, size)
                skipPadding(input, size)
                continue
            }

            val outFile = File(destDir, fullName)
            when (typeFlag) {
                '5' -> {
                    outFile.mkdirs()
                    // Keep owner rwx (0700) on dirs so subsequent extractions and cleanup never hit EACCES
                    applyMode(outFile, mode or 0x1C0L)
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
                    val target = File(destDir, actualLink.removePrefix("./").removePrefix("/"))
                    deleteIgnoringSymlinkTarget(outFile)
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
                '0', '\u0000' -> {
                    outFile.parentFile?.mkdirs()
                    deleteIgnoringSymlinkTarget(outFile)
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
                }
                else -> {
                    skipExact(input, size)
                }
            }
            skipPadding(input, size)
        }

        // Explicitly ensure busybox is executable inside rootfs
        val busybox = File(destDir, "bin/busybox")
        if (busybox.exists()) {
            applyMode(busybox, 0x1EDL) // 0755
        }

        return ExtractStats(files = fileCount, dirs = dirCount, symlinks = symlinkCount)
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
