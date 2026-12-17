package com.sbiqr.papa

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.sbiqr.papa.storage.LogStorage
import com.sbiqr.papa.ui.logs.CommunicationLogFragment
import com.sbiqr.papa.ui.logs.DebugLogFragment
import com.sbiqr.papa.ui.settings.SettingsFragment
import com.sbiqr.papa.util.LogUtil

/**
 * SBI QR
 * Version: v1.00-09
 *
 * 設定・通信ログ・デバッグログを切り替える。
 * メニューの上下配置と位置を設定できる。
 * Androidシステム領域との重なりを防止する。
 */
class MainActivity : AppCompatActivity() {

    private var currentScreen: String = SCREEN_SETTINGS

    private lateinit var mainRoot: LinearLayout
    private lateinit var tabMenu: LinearLayout

    private var originalPaddingLeft = 0
    private var originalPaddingTop = 0
    private var originalPaddingRight = 0
    private var originalPaddingBottom = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        installStartupCrashHandler()
        safeLog("onCreate 開始")

        try {
            super.onCreate(savedInstanceState)
            safeLog("super.onCreate 完了")
        } catch (t: Throwable) {
            safeLog("super.onCreate 例外: ${t.javaClass.simpleName}: ${t.message}")
            super.onCreate(savedInstanceState)
        }

        try {
            window.clearFlags(
                WindowManager.LayoutParams.FLAG_FULLSCREEN
            )
            window.addFlags(
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
            )

            val primaryColor = try {
                getColor(R.color.colorPrimary)
            } catch (_: Throwable) {
                Color.BLACK
            }

            window.statusBarColor = primaryColor
            window.navigationBarColor = Color.BLACK

            if (Build.VERSION.SDK_INT >= 30) {
                window.insetsController?.setSystemBarsAppearance(
                    0,
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                )
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility =
                    window.decorView.systemUiVisibility and
                        View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            }

            if (Build.VERSION.SDK_INT >= 29) {
                window.isNavigationBarContrastEnforced = false
            }

            if (Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false)
            }
            safeLog("Window設定 完了")
        } catch (t: Throwable) {
            safeLog("Window設定 例外: ${t.javaClass.simpleName}: ${t.message}")
        }

        try {
            setContentView(R.layout.activity_main)
            safeLog("setContentView 完了")
        } catch (t: Throwable) {
            safeLog("setContentView 例外: ${t.javaClass.simpleName}: ${t.message}")
            return
        }

        val rootView = findViewById<LinearLayout?>(R.id.main_root)
        val menuView = findViewById<LinearLayout?>(R.id.tab_menu)
        if (rootView == null || menuView == null) {
            safeLog("View取得失敗: main_root=$rootView, tab_menu=$menuView")
            return
        }

        mainRoot = rootView
        tabMenu = menuView

        originalPaddingLeft = mainRoot.paddingLeft
        originalPaddingTop = mainRoot.paddingTop
        originalPaddingRight = mainRoot.paddingRight
        originalPaddingBottom = mainRoot.paddingBottom

        try {
            setupWindowInsets()
            safeLog("setupWindowInsets 完了")
        } catch (t: Throwable) {
            safeLog("setupWindowInsets 例外: ${t.javaClass.simpleName}: ${t.message}")
        }

        try {
            LogStorage.cleanupOldFiles(applicationContext)
            safeLog("cleanupOldFiles 完了")
        } catch (t: Throwable) {
            safeLog("cleanupOldFiles 例外: ${t.javaClass.simpleName}: ${t.message}")
        }

        safeLog("アプリ起動")

        findViewById<Button?>(R.id.button_tab_settings)?.setOnClickListener {
            showScreen(SCREEN_SETTINGS)
        }

        findViewById<Button?>(R.id.button_tab_communication)?.setOnClickListener {
            showScreen(SCREEN_COMMUNICATION)
        }

        findViewById<Button?>(R.id.button_tab_debug)?.setOnClickListener {
            showScreen(SCREEN_DEBUG)
        }

        try {
            applyMenuPosition()
            safeLog("applyMenuPosition 完了")
        } catch (t: Throwable) {
            safeLog("applyMenuPosition 例外: ${t.javaClass.simpleName}: ${t.message}")
        }

        val initialScreen = if (savedInstanceState == null) {
            SCREEN_SETTINGS
        } else {
            savedInstanceState.getString(
                KEY_CURRENT_SCREEN,
                SCREEN_SETTINGS
            ) ?: SCREEN_SETTINGS
        }

        showScreen(initialScreen)
        safeLog("onCreate 終了")
    }

    private fun installStartupCrashHandler() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val traceTop = throwable.stackTrace.firstOrNull()?.toString() ?: "no-stack"
            safeLog(
                "未処理例外 [thread=${thread.name}]: ${throwable.javaClass.simpleName}: ${throwable.message} @ $traceTop"
            )
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    private fun safeLog(message: String) {
        try {
            LogUtil.debugInfo(applicationContext, message)
        } catch (_: Throwable) {
            try {
                android.util.Log.d("SBI_QR_DEBUG", message)
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Androidシステム領域との重なりを防止する。
     */
    private fun setupWindowInsets() {

        mainRoot.setOnApplyWindowInsetsListener { view, insets ->

            val left: Int
            val top: Int
            val right: Int
            val bottom: Int

            if (Build.VERSION.SDK_INT >= 30) {

                val systemInsets = insets.getInsets(
                    WindowInsets.Type.systemBars()
                )

                left = systemInsets.left
                top = systemInsets.top
                right = systemInsets.right
                bottom = systemInsets.bottom

            } else {

                @Suppress("DEPRECATION")
                run {
                    left = insets.systemWindowInsetLeft
                    top = insets.systemWindowInsetTop
                    right = insets.systemWindowInsetRight
                    bottom = insets.systemWindowInsetBottom
                }
            }

            val density = resources.displayMetrics.density

            // システム領域から追加で確保する余白
            val extraTop = (8 * density).toInt()
            val extraBottom = (8 * density).toInt()

            view.setPadding(
                originalPaddingLeft + left,
                originalPaddingTop + top + extraTop,
                originalPaddingRight + right,
                originalPaddingBottom + bottom + extraBottom
            )

            insets
        }

        mainRoot.requestApplyInsets()
    }

    /**
     * 保存されたメニュー配置を反映する。
     */
    fun applyMenuPosition() {

        if (!::mainRoot.isInitialized || !::tabMenu.isInitialized) return

        val prefs = getSharedPreferences(
            DISPLAY_PREFS,
            MODE_PRIVATE
        )

        val position = prefs.getString(
            KEY_MENU_POSITION,
            POSITION_TOP
        ) ?: POSITION_TOP

        val offsetDp = prefs.getInt(
            KEY_MENU_OFFSET,
            0
        ).coerceIn(0, 100)

        val density = resources.displayMetrics.density
        val offsetPx = (offsetDp * density).toInt()

        mainRoot.removeView(tabMenu)

        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        if (position == POSITION_TOP) {

            params.topMargin = offsetPx
            params.bottomMargin = 0

            mainRoot.addView(tabMenu, 0, params)

        } else {

            params.topMargin = 0
            params.bottomMargin = offsetPx

            mainRoot.addView(tabMenu, params)
        }

        safeLog("メニュー配置変更: $position / ${offsetDp}dp")
    }

    private fun showScreen(screen: String) {
        safeLog("showScreen 開始: $screen")

        if (
            screen == currentScreen &&
            supportFragmentManager.findFragmentById(
                R.id.fragment_container
            ) != null
        ) {
            updateTitle(screen)
            return
        }

        val fragment: Fragment = try {
            when (screen) {
                SCREEN_COMMUNICATION -> CommunicationLogFragment()
                SCREEN_DEBUG -> DebugLogFragment()
                else -> SettingsFragment()
            }
        } catch (t: Throwable) {
            safeLog("Fragment生成失敗 ($screen): ${t.javaClass.simpleName}: ${t.message}")
            DebugLogFragment()
        }

        currentScreen = screen

        try {
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragment_container, fragment)
                .commitAllowingStateLoss()
            safeLog("Fragment commit 完了: ${fragment.javaClass.simpleName}")
        } catch (t: Throwable) {
            safeLog("Fragment commit 失敗: ${t.javaClass.simpleName}: ${t.message}")
        }

        updateTitle(screen)
    }

    private fun updateTitle(screen: String) {

        title = when (screen) {
            SCREEN_COMMUNICATION -> "SBI QR - 通信ログ"
            SCREEN_DEBUG -> "SBI QR - デバッグログ"
            else -> "SBI QR - 設定"
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {

        outState.putString(
            KEY_CURRENT_SCREEN,
            currentScreen
        )

        super.onSaveInstanceState(outState)
    }

    companion object {

        private const val SCREEN_SETTINGS = "settings"
        private const val SCREEN_COMMUNICATION = "communication"
        private const val SCREEN_DEBUG = "debug"
        private const val KEY_CURRENT_SCREEN = "current_screen"

        const val DISPLAY_PREFS = "display_settings"
        const val KEY_MENU_POSITION = "menu_position"
        const val KEY_MENU_OFFSET = "menu_offset"

        const val POSITION_TOP = "top"
        const val POSITION_BOTTOM = "bottom"
    }
}
