package com.azlinx.app.vnc

import android.graphics.Bitmap
import com.azlinx.app.core.LogManager
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.zip.Inflater

/**
 * Pure Kotlin RFB 3.8 (VNC) client with zero WebView overhead.
 * Supports Raw (0), CopyRect (1), Zlib (6), and DesktopSize (-223).
 */
class RfbClient(
    private val host: String,
    private val port: Int,
    private val useCompression: Boolean,
    private val onConnected: (width: Int, height: Int, name: String) -> Unit,
    private val onFrameUpdated: (Bitmap) -> Unit,
    private val onDisconnected: (reason: String) -> Unit
) {
    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null
    private val writeLock = Any()

    @Volatile
    private var running = false

    @Volatile
    var fbWidth: Int = 1280
        private set

    @Volatile
    var fbHeight: Int = 720
        private set

    private var framebuffer: IntArray = IntArray(0)
    private var bitmap: Bitmap? = null
    private val inflater = Inflater()
    private var readerThread: Thread? = null

    fun connect() {
        running = true
        readerThread = Thread {
            try {
                LogManager.log("VNC", "Connecting to $host:$port (zlib=$useCompression)")
                val s = Socket()
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(host, port), 8000)
                socket = s
                input = DataInputStream(BufferedInputStream(s.getInputStream(), 131072))
                output = DataOutputStream(BufferedOutputStream(s.getOutputStream(), 16384))

                performHandshake()
                configureSession()
                requestFramebufferUpdate(incremental = false)
                mainLoop()
            } catch (e: Exception) {
                if (running) {
                    LogManager.log("VNC", "Connection error: ${e.message}")
                    onDisconnected(e.message ?: "انقطع الاتصال")
                }
            } finally {
                disconnect()
            }
        }
        readerThread?.start()
    }

    fun disconnect() {
        running = false
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        try {
            inflater.end()
        } catch (_: Exception) {
        }
    }

    private fun performHandshake() {
        val inp = input!!
        val out = output!!

        val serverVerBytes = ByteArray(12)
        inp.readFully(serverVerBytes)
        val serverVer = String(serverVerBytes, Charsets.US_ASCII).trim()
        LogManager.log("VNC", "Server protocol: $serverVer")

        val is33 = serverVer.contains("003.003")
        val clientVer = if (is33) "RFB 003.003\n" else "RFB 003.008\n"
        out.write(clientVer.toByteArray(Charsets.US_ASCII))
        out.flush()

        if (is33) {
            val secType = inp.readInt()
            if (secType != 1) {
                throw IllegalStateException("Unsupported RFB 3.3 security type: $secType")
            }
        } else {
            val numTypes = inp.readUnsignedByte()
            if (numTypes == 0) {
                val errLen = inp.readInt()
                val errBytes = ByteArray(errLen)
                inp.readFully(errBytes)
                throw IllegalStateException(String(errBytes, Charsets.UTF_8))
            }
            val types = ByteArray(numTypes)
            inp.readFully(types)
            if (!types.contains(1.toByte())) {
                throw IllegalStateException("الخادم يتطلب نوع أمان غير None (${types.joinToString()})")
            }
            out.writeByte(1) // SecurityType None
            out.flush()
            val secResult = inp.readInt()
            if (secResult != 0) {
                throw IllegalStateException("VNC Security handshake failed: $secResult")
            }
        }

        // ClientInit: shared = 1
        out.writeByte(1)
        out.flush()

        // ServerInit
        fbWidth = inp.readUnsignedShort()
        fbHeight = inp.readUnsignedShort()
        val serverPixelFmt = ByteArray(16)
        inp.readFully(serverPixelFmt)
        val nameLen = inp.readInt()
        val nameBytes = ByteArray(nameLen.coerceIn(0, 4096))
        if (nameBytes.isNotEmpty()) inp.readFully(nameBytes)
        val desktopName = String(nameBytes, Charsets.UTF_8)

        allocateFramebuffer(fbWidth, fbHeight)
        LogManager.log("VNC", "Connected: '$desktopName' ${fbWidth}x${fbHeight}")
        onConnected(fbWidth, fbHeight, desktopName)
    }

    private fun allocateFramebuffer(w: Int, h: Int) {
        fbWidth = w.coerceAtLeast(1)
        fbHeight = h.coerceAtLeast(1)
        framebuffer = IntArray(fbWidth * fbHeight)
        bitmap = Bitmap.createBitmap(fbWidth, fbHeight, Bitmap.Config.ARGB_8888)
    }

    private fun configureSession() {
        val out = output!!
        synchronized(writeLock) {
            // SetPixelFormat: 32bpp little-endian BGRA -> matches ARGB_8888 shifts (R=16, G=8, B=0)
            out.writeByte(0)
            out.writeByte(0); out.writeByte(0); out.writeByte(0)
            out.writeByte(32)
            out.writeByte(24)
            out.writeByte(0)
            out.writeByte(1)
            out.writeShort(255)
            out.writeShort(255)
            out.writeShort(255)
            out.writeByte(16)
            out.writeByte(8)
            out.writeByte(0)
            out.writeByte(0); out.writeByte(0); out.writeByte(0)

            // SetEncodings
            val encodings = if (useCompression) {
                intArrayOf(1, 6, 0, -223)
            } else {
                intArrayOf(1, 0, 6, -223)
            }
            out.writeByte(2)
            out.writeByte(0)
            out.writeShort(encodings.size)
            for (enc in encodings) {
                out.writeInt(enc)
            }
            out.flush()
        }
    }

    private fun requestFramebufferUpdate(incremental: Boolean) {
        val out = output ?: return
        synchronized(writeLock) {
            out.writeByte(3)
            out.writeByte(if (incremental) 1 else 0)
            out.writeShort(0)
            out.writeShort(0)
            out.writeShort(fbWidth)
            out.writeShort(fbHeight)
            out.flush()
        }
    }

    private fun mainLoop() {
        val inp = input!!
        while (running) {
            val msgType = inp.readUnsignedByte()
            when (msgType) {
                0 -> handleFramebufferUpdate(inp)
                1 -> {
                    inp.readUnsignedByte()
                    inp.readUnsignedShort()
                    val count = inp.readUnsignedShort()
                    val skip = ByteArray(count * 6)
                    inp.readFully(skip)
                }
                2 -> {
                    // Bell
                }
                3 -> {
                    inp.readUnsignedByte(); inp.readUnsignedByte(); inp.readUnsignedByte()
                    val len = inp.readInt()
                    if (len > 0) {
                        val txt = ByteArray(len.coerceAtMost(65536))
                        inp.readFully(txt)
                    }
                }
                else -> {
                    throw IllegalStateException("Unknown RFB server message type: $msgType")
                }
            }
        }
    }

    private fun handleFramebufferUpdate(inp: DataInputStream) {
        inp.readUnsignedByte() // padding
        val numRects = inp.readUnsignedShort()
        var dirty = false

        for (i in 0 until numRects) {
            val x = inp.readUnsignedShort()
            val y = inp.readUnsignedShort()
            val w = inp.readUnsignedShort()
            val h = inp.readUnsignedShort()
            val encoding = inp.readInt()

            when (encoding) {
                0 -> { // Raw
                    val byteCount = w * h * 4
                    val raw = ByteArray(byteCount)
                    inp.readFully(raw)
                    blitRawPixels(raw, x, y, w, h)
                    dirty = true
                }
                1 -> { // CopyRect
                    val srcX = inp.readUnsignedShort()
                    val srcY = inp.readUnsignedShort()
                    copyRect(srcX, srcY, x, y, w, h)
                    dirty = true
                }
                6 -> { // Zlib
                    val compLen = inp.readInt()
                    val compressed = ByteArray(compLen)
                    inp.readFully(compressed)
                    val expected = w * h * 4
                    val raw = ByteArray(expected)
                    inflater.setInput(compressed)
                    var offset = 0
                    while (offset < expected) {
                        val n = inflater.inflate(raw, offset, expected - offset)
                        if (n <= 0) break
                        offset += n
                    }
                    blitRawPixels(raw, x, y, w, h)
                    dirty = true
                }
                -223 -> { // DesktopSize pseudo-encoding
                    allocateFramebuffer(w, h)
                    dirty = true
                }
                else -> {
                    throw IllegalStateException("Unsupported RFB encoding: $encoding")
                }
            }
        }

        if (dirty) {
            val bmp = bitmap
            if (bmp != null && bmp.width == fbWidth && bmp.height == fbHeight) {
                bmp.setPixels(framebuffer, 0, fbWidth, 0, 0, fbWidth, fbHeight)
                onFrameUpdated(bmp)
            }
        }

        requestFramebufferUpdate(incremental = true)
    }

    private fun blitRawPixels(raw: ByteArray, rx: Int, ry: Int, rw: Int, rh: Int) {
        var idx = 0
        for (row in 0 until rh) {
            val dy = ry + row
            if (dy >= fbHeight) break
            val rowStart = dy * fbWidth + rx
            for (col in 0 until rw) {
                if (rx + col < fbWidth && idx + 3 < raw.size) {
                    val b = raw[idx].toInt() and 0xFF
                    val g = raw[idx + 1].toInt() and 0xFF
                    val r = raw[idx + 2].toInt() and 0xFF
                    framebuffer[rowStart + col] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
                idx += 4
            }
        }
    }

    private fun copyRect(srcX: Int, srcY: Int, dstX: Int, dstY: Int, w: Int, h: Int) {
        val temp = IntArray(w * h)
        for (row in 0 until h) {
            val sy = srcY + row
            if (sy in 0 until fbHeight) {
                val len = minOf(w, fbWidth - srcX).coerceAtLeast(0)
                if (len > 0) {
                    System.arraycopy(framebuffer, sy * fbWidth + srcX, temp, row * w, len)
                }
            }
        }
        for (row in 0 until h) {
            val dy = dstY + row
            if (dy in 0 until fbHeight) {
                val len = minOf(w, fbWidth - dstX).coerceAtLeast(0)
                if (len > 0) {
                    System.arraycopy(temp, row * w, framebuffer, dy * fbWidth + dstX, len)
                }
            }
        }
    }

    fun sendPointerEvent(x: Int, y: Int, buttonMask: Int) {
        if (!running) return
        val out = output ?: return
        val cx = x.coerceIn(0, (fbWidth - 1).coerceAtLeast(0))
        val cy = y.coerceIn(0, (fbHeight - 1).coerceAtLeast(0))
        Thread {
            try {
                synchronized(writeLock) {
                    out.writeByte(5)
                    out.writeByte(buttonMask and 0xFF)
                    out.writeShort(cx)
                    out.writeShort(cy)
                    out.flush()
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    fun sendKeyEvent(keySym: Int, down: Boolean) {
        if (!running) return
        val out = output ?: return
        Thread {
            try {
                synchronized(writeLock) {
                    out.writeByte(4)
                    out.writeByte(if (down) 1 else 0)
                    out.writeShort(0)
                    out.writeInt(keySym)
                    out.flush()
                }
            } catch (_: Exception) {
            }
        }.start()
    }
}
