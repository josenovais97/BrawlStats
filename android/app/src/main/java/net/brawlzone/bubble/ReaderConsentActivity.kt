package net.brawlzone.bubble

import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/**
 * Android's "share your screen?" for the draft reader (2.4, DraftReader).
 *
 * Only an activity can ask, so the bubble starts this one: see-through and
 * in a task of its own, so it opens over the game rather than bringing the
 * app's home screen forward, and the game is back the moment it closes.
 *
 * The first three times, a few words before Android's question say what the
 * reader does and, on Android 14 and later, to share only Brawl Stars:
 * then the bubble and the panel are never in the frames, and the reader
 * keeps reading with the panel open. Sharing the whole screen works too.
 */
class ReaderConsentActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        when {
            recording -> explainRecording()
            DraftReader.explain(this) -> explainThenAsk()
            else -> ask()
        }
    }

    private val recording get() = intent.getBooleanExtra(DraftReader.EXTRA_RECORD, false)

    /** Before a video (2.7), until the sound question has been answered once: why Android is about to ask twice. */
    private fun explainRecording() {
        if (ScreenRecorder.canHear(this) || DraftReader.prefs(this).getBoolean(KEY_SOUND, false)) {
            ask()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.record_title)
            .setMessage(R.string.record_explain)
            .setPositiveButton(R.string.reader_explain_go) { _, _ ->
                DraftReader.prefs(this).edit().putBoolean(KEY_SOUND, true).apply()
                requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), SOUND)
            }
            .setNegativeButton(R.string.reader_not_now) { _, _ -> deny() }
            .setOnCancelListener { deny() }
            .show()
    }

    /** Yes or no, the video goes on: without it there is just no sound. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == SOUND) ask()
    }

    private fun explainThenAsk() {
        DraftReader.explained(this)
        val body = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) R.string.reader_explain_app else R.string.reader_explain
        AlertDialog.Builder(this)
            .setTitle(R.string.reader_explain_title)
            .setMessage(body)
            .setPositiveButton(R.string.reader_explain_go) { _, _ -> ask() }
            .setNegativeButton(R.string.reader_not_now) { _, _ -> deny() }
            .setOnCancelListener { deny() }
            .show()
    }

    private fun ask() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        if (manager == null) {
            deny()
            return
        }
        runCatching {
            @Suppress("DEPRECATION")
            startActivityForResult(
                // A video needs the whole screen, or the picks would not be in it.
                if (recording && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                } else {
                    manager.createScreenCaptureIntent()
                },
                REQUEST,
            )
        }.onFailure { deny() }
    }

    @Deprecated("One question, one answer")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST) return
        if (resultCode == RESULT_OK && data != null) {
            runCatching {
                startForegroundService(
                    Intent(this, BubbleService::class.java)
                        .setAction(DraftReader.ACTION_GRANTED)
                        .putExtra(DraftReader.EXTRA_CODE, resultCode)
                        .putExtra(DraftReader.EXTRA_DATA, data)
                        .putExtra(DraftReader.EXTRA_RECORD, recording)
                        .putExtra(DraftReader.EXTRA_WHOLE, recording || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE),
                )
            }
            // Turned on from the app (2.6): on to the game. One app shared: Android opened it already.
            if (DraftReader.playAfter) Shortcuts.openGame(this)
            DraftReader.playAfter = false
            close()
        } else {
            deny()
        }
    }

    private fun deny() {
        DraftReader.playAfter = false
        runCatching { startService(Intent(this, BubbleService::class.java).setAction(DraftReader.ACTION_DENIED)) }
        close()
    }

    private fun close() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private companion object {
        const val REQUEST = 7302
        const val SOUND = 7303
        const val KEY_SOUND = "record-sound-asked"
    }
}
