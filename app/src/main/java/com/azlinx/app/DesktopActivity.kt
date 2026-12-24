package com.azlinx.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.azlinx.app.vnc.DesktopCanvasView
import com.azlinx.app.vnc.RfbClient
import com.azlinx.app.vnc.X11KeyMap

class DesktopActivity : AppCompatActivity() {

    private lateinit var desktopCanvas: DesktopCanvasView
    private lateinit var overlayConnecting: LinearLayout
    private lateinit var tvDesktopConnStatus: TextView
    private lateinit var btnRetryConn: Button
    private lateinit var floatingToolbar: HorizontalScrollView
    private lateinit var tbTouchMode: Button
    private lateinit var tbCtrl: Button
    private lateinit var tbAlt: Button

    private var rfbClient: RfbClient? = null
    private var ctrlLatched = false
    private var altLatched = false

    private var host: String = "127.0.0.1"
    private var port: Int = 5901
    private var useZlib: Boolean = false
    private var tvMode: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_desktop)

        host = intent.getStringExtra(EXTRA_HOST) ?: "127.0.0.1"
        port = intent.getIntExtra(EXTRA_PORT, 5901)
        useZlib = intent.getBooleanExtra(EXTRA_USE_ZLIB, false)
        tvMode = intent.getBooleanExtra(EXTRA_TV_MODE, false)

        desktopCanvas = findViewById(R.id.desktopCanvas)
        overlayConnecting = findViewById(R.id.overlayConnecting)
        tvDesktopConnStatus = findViewById(R.id.tvDesktopConnStatus)
        btnRetryConn = findViewById(R.id.btnRetryConn)
        floatingToolbar = findViewById(R.id.floatingToolbar)
        tbTouchMode = findViewById(R.id.tbTouchMode)
        tbCtrl = findViewById(R.id.tbCtrl)
        tbAlt = findViewById(R.id.tbAlt)

        desktopCanvas.tvDpadCursorMode = tvMode
        if (tvMode) {
            floatingToolbar.visibility = View.GONE
        }

        findViewById<TextView>(R.id.btnToggleToolbar).setOnClickListener {
            floatingToolbar.visibility =
                if (floatingToolbar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        findViewById<Button>(R.id.tbKeyboard).setOnClickListener {
            desktopCanvas.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0)
        }

        tbTouchMode.setOnClickListener {
            desktopCanvas.trackpadMode = !desktopCanvas.trackpadMode
            tbTouchMode.text = if (desktopCanvas.trackpadMode) "Trackpad" else "Touch"
        }

        findViewById<Button>(R.id.tbRightClick).setOnClickListener {
            desktopCanvas.triggerRightClickAtCursor()
        }

        tbCtrl.setOnClickListener {
            ctrlLatched = !ctrlLatched
            rfbClient?.sendKeyEvent(X11KeyMap.KEY_CTRL_L, ctrlLatched)
            tbCtrl.setTextColor(
                ContextCompat.getColor(this, if (ctrlLatched) R.color.az_accent else R.color.az_text_primary)
            )
        }

        tbAlt.setOnClickListener {
            altLatched = !altLatched
            rfbClient?.sendKeyEvent(X11KeyMap.KEY_ALT_L, altLatched)
            tbAlt.setTextColor(
                ContextCompat.getColor(this, if (altLatched) R.color.az_accent else R.color.az_text_primary)
            )
        }

        findViewById<Button>(R.id.tbEsc).setOnClickListener {
            tapKey(X11KeyMap.KEY_ESCAPE)
        }

        findViewById<Button>(R.id.tbTab).setOnClickListener {
            tapKey(X11KeyMap.KEY_TAB)
        }

        findViewById<Button>(R.id.tbLogs).setOnClickListener {
            startActivity(Intent(this, ConsoleActivity::class.java))
        }

        findViewById<Button>(R.id.tbExit).setOnClickListener {
            finish()
        }

        btnRetryConn.setOnClickListener {
            connectVnc()
        }

        connectVnc()
    }

    private fun tapKey(keySym: Int) {
        rfbClient?.sendKeyEvent(keySym, true)
        desktopCanvas.postDelayed({
            rfbClient?.sendKeyEvent(keySym, false)
        }, 40)
    }

    private fun connectVnc() {
        rfbClient?.disconnect()
        overlayConnecting.visibility = View.VISIBLE
        btnRetryConn.visibility = View.GONE
        tvDesktopConnStatus.text = "جاري الاتصال بـ $host:$port ..."

        val client = RfbClient(
            host = host,
            port = port,
            useCompression = useZlib,
            onConnected = { w, h, name ->
                runOnUiThread {
                    tvDesktopConnStatus.text = "متصل: $name (${w}x${h})"
                    overlayConnecting.visibility = View.GONE
                    desktopCanvas.requestFocus()
                }
            },
            onFrameUpdated = { bmp ->
                desktopCanvas.updateFrame(bmp)
            },
            onDisconnected = { reason ->
                runOnUiThread {
                    overlayConnecting.visibility = View.VISIBLE
                    btnRetryConn.visibility = View.VISIBLE
                    tvDesktopConnStatus.text = "انقطع الاتصال: $reason"
                }
            }
        )
        rfbClient = client
        desktopCanvas.rfbClient = client
        client.connect()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (tvMode && desktopCanvas.handleTvDpadKey(keyCode, event)) {
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            return super.onKeyDown(keyCode, event)
        }
        val sym = X11KeyMap.androidKeyToX11(keyCode, event)
        if (sym != 0) {
            rfbClient?.sendKeyEvent(sym, true)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (tvMode && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_MENU)) {
            return true
        }
        val sym = X11KeyMap.androidKeyToX11(keyCode, event)
        if (sym != 0) {
            rfbClient?.sendKeyEvent(sym, false)
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onDestroy() {
        rfbClient?.disconnect()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
        const val EXTRA_USE_ZLIB = "use_zlib"
        const val EXTRA_TV_MODE = "tv_mode"
    }
}
