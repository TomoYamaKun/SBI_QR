package com.sbiqr.papa.ui.logs

import com.sbiqr.papa.R
import com.sbiqr.papa.storage.LogStorage

/**
 * SBI QR
 * Version: v1.00-04
 *
 * アプリ内部の動作・例外記録を表示する。
 */
class DebugLogFragment : BaseLogFragment() {
    override val logCategory: String = LogStorage.CATEGORY_DEBUG
    override val layoutResource: Int = R.layout.fragment_debug_log
    override val screenTitle: String = "デバッグログ"

    override fun onCreateView(
        inflater: android.view.LayoutInflater,
        container: android.view.ViewGroup?,
        savedInstanceState: android.os.Bundle?
    ): android.view.View = inflater.inflate(layoutResource, container, false)
}
