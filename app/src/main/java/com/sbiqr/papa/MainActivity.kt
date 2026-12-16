package com.sbiqr.papa

import android.os.Bundle
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.sbiqr.papa.ui.logs.CommunicationLogFragment
import com.sbiqr.papa.ui.logs.DebugLogFragment
import com.sbiqr.papa.ui.settings.SettingsFragment
import com.sbiqr.papa.storage.LogStorage
import com.sbiqr.papa.util.LogUtil

/**
 * SBI QR
 * Version: v1.00-04
 *
 * 現Phaseでは設定・通信ログ・デバッグログを切り替える。
 * QR／QR履歴タブは後続Phaseで追加する。
 */
class MainActivity : AppCompatActivity() {

    private var currentScreen: String = SCREEN_SETTINGS

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        LogStorage.cleanupOldFiles(applicationContext)
        LogUtil.debugInfo(applicationContext, "アプリ起動")

        findViewById<Button>(R.id.button_tab_settings).setOnClickListener {
            showScreen(SCREEN_SETTINGS)
        }
        findViewById<Button>(R.id.button_tab_communication).setOnClickListener {
            showScreen(SCREEN_COMMUNICATION)
        }
        findViewById<Button>(R.id.button_tab_debug).setOnClickListener {
            showScreen(SCREEN_DEBUG)
        }

        if (savedInstanceState == null) {
            showScreen(SCREEN_SETTINGS)
        } else {
            currentScreen = savedInstanceState.getString(KEY_CURRENT_SCREEN, SCREEN_SETTINGS)
            showScreen(currentScreen)
        }
    }

    private fun showScreen(screen: String) {
        if (screen == currentScreen && supportFragmentManager.findFragmentById(R.id.fragment_container) != null) {
            updateTitle(screen)
            return
        }

        val fragment: Fragment = when (screen) {
            SCREEN_COMMUNICATION -> CommunicationLogFragment()
            SCREEN_DEBUG -> DebugLogFragment()
            else -> SettingsFragment()
        }
        currentScreen = screen
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment)
            .commit()
        updateTitle(screen)
        LogUtil.debugInfo(applicationContext, "画面切替: $screen")
    }

    private fun updateTitle(screen: String) {
        title = when (screen) {
            SCREEN_COMMUNICATION -> "SBI QR - 通信ログ"
            SCREEN_DEBUG -> "SBI QR - デバッグログ"
            else -> "SBI QR - 設定"
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(KEY_CURRENT_SCREEN, currentScreen)
        super.onSaveInstanceState(outState)
    }

    companion object {
        private const val SCREEN_SETTINGS = "settings"
        private const val SCREEN_COMMUNICATION = "communication"
        private const val SCREEN_DEBUG = "debug"
        private const val KEY_CURRENT_SCREEN = "current_screen"
    }
}
