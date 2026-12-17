package com.sbiqr.papa.ui.logs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import com.sbiqr.papa.R
import com.sbiqr.papa.model.LogEntry
import com.sbiqr.papa.storage.LogStorage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * SBI QR
 * Version: v1.00-04
 *
 * 通信ログ・デバッグログ画面の共通表示処理。
 */
abstract class BaseLogFragment : Fragment() {

    protected abstract val logCategory: String
    protected abstract val layoutResource: Int
    protected abstract val screenTitle: String

    private lateinit var logText: TextView
    private lateinit var statusText: TextView
    private lateinit var scrollView: ScrollView
    private var currentEntries: List<LogEntry> = emptyList()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        logText = view.findViewById(R.id.text_log_entries)
        statusText = view.findViewById(R.id.text_log_status)
        scrollView = view.findViewById(R.id.scroll_log_entries)

        view.findViewById<Button>(R.id.button_log_refresh).setOnClickListener { refreshLogs() }
        view.findViewById<Button>(R.id.button_log_copy).setOnClickListener { copyLogs() }
        view.findViewById<Button>(R.id.button_log_clear).setOnClickListener { confirmClear() }
        refreshLogs()
    }

    override fun onResume() {
        super.onResume()
        if (this::logText.isInitialized) refreshLogs()
    }

    private fun refreshLogs() {
        statusText.text = getString(R.string.log_loading)
        LogStorage.readToday(requireContext(), logCategory) { entries ->
            if (!isAdded || view == null) return@readToday
            currentEntries = entries
            logText.text = if (entries.isEmpty()) {
                getString(R.string.log_empty)
            } else {
                entries.joinToString("\n\n") { formatEntry(it) }
            }
            statusText.text = getString(R.string.log_count, entries.size)
            scrollView.post { scrollView.scrollTo(0, 0) }
        }
    }

    private fun formatEntry(entry: LogEntry): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.JAPAN)
        formatter.timeZone = TimeZone.getTimeZone("Asia/Tokyo")
        return "${formatter.format(Date(entry.timestamp))}  [${entry.level}]\n${entry.message}"
    }

    private fun copyLogs() {
        if (currentEntries.isEmpty()) {
            statusText.text = getString(R.string.log_nothing_to_copy)
            return
        }
        val text = currentEntries.joinToString("\n\n") { formatEntry(it) }
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(screenTitle, text))
        statusText.text = getString(R.string.log_copied)
    }

    private fun confirmClear() {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.log_clear_title)
            .setMessage(R.string.log_clear_confirm)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.log_clear) { _, _ ->
                LogStorage.clearToday(requireContext(), logCategory) {
                    if (isAdded && view != null) refreshLogs()
                }
            }
            .show()
    }

}
