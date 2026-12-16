package com.sbiqr.papa.ui.logs

import com.sbiqr.papa.R
import com.sbiqr.papa.storage.LogStorage

/**
 * SBI QR
 * Version: v1.00-04
 *
 * サーバーとの通信記録を表示する。
 */
class CommunicationLogFragment : BaseLogFragment() {
    override val logCategory: String = LogStorage.CATEGORY_COMMUNICATION
    override val layoutResource: Int = R.layout.fragment_communication_log
    override val screenTitle: String = "通信ログ"

    override fun onCreateView(
        inflater: android.view.LayoutInflater,
        container: android.view.ViewGroup?,
        savedInstanceState: android.os.Bundle?
    ): android.view.View = inflater.inflate(layoutResource, container, false)
}
