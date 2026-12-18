package net.brawlzone.bubble

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

/** Test builds: the notification's "Send report". Opens the share sheet with the reader's log, then goes. */
class ReaderReportActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ReaderLog.share(this)
    }
}
