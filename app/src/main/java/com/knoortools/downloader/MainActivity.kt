package com.knoortools.downloader

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.knoortools.downloader.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private var pending: Pair<String, String>? = null

    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending?.let { (u, m) -> startDownload(u, m) }
    }
    private val storagePerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) pending?.let { (u, m) -> askNotifThenStart(u, m) }
        else toast(getString(R.string.err_storage))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val i = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(i.left, i.top, i.right, i.bottom)
            insets
        }

        handleShare(intent)

        b.paste.setOnClickListener {
            val cm = getSystemService(ClipboardManager::class.java)
            val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
            if (text.isNullOrBlank()) toast(getString(R.string.err_clipboard))
            else b.url.setText(findUrl(text) ?: text.trim())
        }
        b.clear.setOnClickListener { b.url.setText("") }
        b.download.setOnClickListener { onDownloadClicked() }
        b.cancel.setOnClickListener {
            startService(Intent(this, DownloadService::class.java).setAction(DownloadService.ACTION_CANCEL))
        }
        b.updateEngine.setOnClickListener { updateEngine() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                DlBus.state.collect { render(it) }
            }
        }
        lifecycleScope.launch {
            runCatching { Engine.await(this@MainActivity) }
            showEngineVersion()
            Engine.autoUpdate(this@MainActivity)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(i: Intent?) {
        if (i?.action != Intent.ACTION_SEND) return
        val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
        b.url.setText(findUrl(text) ?: text.trim())
    }

    private fun findUrl(text: String): String? =
        Regex("""https?://\S+""").find(text)?.value?.trimEnd('.', ',', ')', '"', '\'')

    private fun selectedMode(): String = when (b.quality.checkedChipId) {
        R.id.chip1080 -> "1080"
        R.id.chip720 -> "720"
        R.id.chip480 -> "480"
        R.id.chipMp3 -> Modes.MP3
        else -> Modes.BEST
    }

    private fun onDownloadClicked() {
        val url = findUrl(b.url.text?.toString().orEmpty())
        if (url == null) {
            toast(getString(R.string.err_link))
            return
        }
        if (DlBus.state.value is DlState.Running) {
            toast(getString(R.string.err_busy))
            return
        }
        val mode = selectedMode()
        pending = url to mode
        if (Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            storagePerm.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        askNotifThenStart(url, mode)
    }

    private fun askNotifThenStart(url: String, mode: String) {
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !prefs.getBoolean("asked_notif", false)
        ) {
            prefs.edit().putBoolean("asked_notif", true).apply()
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        startDownload(url, mode)
    }

    private fun startDownload(url: String, mode: String) {
        pending = null
        DlBus.state.value = DlState.Running(-1f, -1, "", getString(R.string.stage_engine))
        val i = Intent(this, DownloadService::class.java)
            .setAction(DownloadService.ACTION_START)
            .putExtra(DownloadService.EXTRA_URL, url)
            .putExtra(DownloadService.EXTRA_MODE, mode)
        ContextCompat.startForegroundService(this, i)
    }

    private fun render(s: DlState) {
        val running = s is DlState.Running
        b.download.isEnabled = !running
        b.updateEngine.isEnabled = !running
        b.progressBox.visibility = if (s is DlState.Idle || s is DlState.Done) View.GONE else View.VISIBLE
        b.doneCard.visibility = if (s is DlState.Done) View.VISIBLE else View.GONE
        b.cancel.visibility = if (running) View.VISIBLE else View.GONE
        b.progress.visibility = if (running) View.VISIBLE else View.GONE
        b.status.setTextColor(ContextCompat.getColor(this, R.color.text))

        when (s) {
            is DlState.Running -> {
                if (s.percent < 0f) {
                    b.progress.isIndeterminate = true
                    b.status.text = s.stage
                } else {
                    b.progress.isIndeterminate = false
                    b.progress.setProgressCompat(s.percent.toInt(), true)
                    val eta = if (s.etaSec > 0) " · " + getString(R.string.eta, fmtEta(s.etaSec)) else ""
                    b.status.text = "${s.stage} ${s.percent.toInt()}%$eta"
                }
                b.detail.text = s.line
            }
            is DlState.Failed -> {
                b.status.text = getString(R.string.notif_failed)
                b.status.setTextColor(Color.parseColor("#ff6b6b"))
                b.detail.text = s.message
            }
            is DlState.Cancelled -> {
                b.status.text = getString(R.string.cancelled)
                b.detail.text = ""
            }
            is DlState.Done -> {
                val f = s.files.first()
                b.doneName.text = s.files.joinToString("\n") { it.name }
                b.open.visibility = if (f.uri != null) View.VISIBLE else View.GONE
                b.share.visibility = if (f.uri != null) View.VISIBLE else View.GONE
                b.open.setOnClickListener { f.uri?.let { open(it, f.mime) } }
                b.share.setOnClickListener { f.uri?.let { share(it, f.mime) } }
            }
            DlState.Idle -> Unit
        }
    }

    private fun fmtEta(sec: Long): String = if (sec >= 3600)
        "%d:%02d:%02d".format(sec / 3600, (sec % 3600) / 60, sec % 60)
    else "%d:%02d".format(sec / 60, sec % 60)

    private fun open(uri: Uri, mime: String) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(i)
        } catch (e: ActivityNotFoundException) {
            toast(getString(R.string.err_no_player))
        }
    }

    private fun share(uri: Uri, mime: String) {
        val i = Intent(Intent.ACTION_SEND).setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, getString(R.string.share)))
    }

    private fun updateEngine() {
        b.updateEngine.isEnabled = false
        b.engineVersion.text = getString(R.string.updating)
        lifecycleScope.launch {
            val msg = try {
                when (Engine.update(this@MainActivity)) {
                    "ALREADY_UP_TO_DATE" -> getString(R.string.up_to_date)
                    "DONE" -> getString(R.string.updated)
                    else -> getString(R.string.updated)
                }
            } catch (e: Throwable) {
                getString(R.string.update_failed)
            }
            toast(msg)
            showEngineVersion()
            b.updateEngine.isEnabled = DlBus.state.value !is DlState.Running
        }
    }

    private suspend fun showEngineVersion() {
        val v = withContext(Dispatchers.IO) { Engine.version(this@MainActivity) }
        b.engineVersion.text = getString(R.string.engine_version, v ?: "…")
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
