/**
 * SBI QR
 * QrFragment.kt
 * Version: v1.00-11
 *
 * QR表示画面のフラグメント（仮配置）。
 * サーバーから受信したQR画像と操作ボタンを表示する枠組みを提供する。
 */
package com.sbiqr.papa.ui.qr

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment

class QrFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
            addView(
                TextView(context).apply {
                    text = "QR表示画面（準備中）"
                    textSize = 18f
                }
            )
        }
    }
}
