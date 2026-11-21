package com.example.tutorapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView

class MainActivity : AppCompatActivity() {

    private lateinit var headerTitle: TextView
    private lateinit var bottomNav: BottomNavigationView
    private lateinit var rootContainer: LinearLayout
    private lateinit var contentHolder: View

    private val lockLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (AppLockManager.unlocked || !AppLockManager.isEnabled(this)) {
            showContent()
        } else {
            launchLock()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeHelper.applyFromPrefs(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        headerTitle = findViewById(R.id.headerTitle)
        bottomNav = findViewById(R.id.bottom_navigation)
        rootContainer = findViewById(R.id.mainRoot)
        contentHolder = findViewById(R.id.fragment_container)

        applyThemeColors()
        requestNotificationPermission()
        BackgroundTasks.applyAll(this)
        BookingSync.kickoff(this)
        SyncQueueManager.appContext = applicationContext
        RealtimeManager.start(this)
        RealtimeManager.onRemoteChanged = {
            runOnUiThread {
                val current = supportFragmentManager.fragments
                    .lastOrNull { it.isAdded && it.view != null }
                if (current != null &&
                    current !is SettingsFragment &&
                    current !is androidx.fragment.app.DialogFragment
                ) {
                    supportFragmentManager.beginTransaction()
                        .detach(current).attach(current)
                        .commitAllowingStateLoss()
                }
            }
        }

        findViewById<ImageView>(R.id.btnHeaderSettings).setOnClickListener { openSettings() }

        supportFragmentManager.addOnBackStackChangedListener {
            if (supportFragmentManager.backStackEntryCount == 0) headerTitle.text = currentTabTitle()
        }

        if (savedInstanceState == null) {
            switchFragment(DashboardFragment(), "I.Tutor")
            bottomNav.selectedItemId = R.id.nav_dashboard
        }

        bottomNav.setOnItemSelectedListener { item ->
            if (supportFragmentManager.backStackEntryCount > 0) {
                supportFragmentManager.popBackStackImmediate()
            }
            when (item.itemId) {
                R.id.nav_dashboard -> { switchFragment(DashboardFragment(), "I.Tutor"); true }
                R.id.nav_schedule -> { switchFragment(ScheduleFragment(), "Расписание"); true }
                R.id.nav_students -> { switchFragment(StudentsFragment(), "Ученики"); true }
                R.id.nav_stats -> { switchFragment(StatsFragment(), "Финансы"); true }
                else -> false
            }
        }

        if (AppLockManager.shouldLock(this)) launchLock() else showContent()
    }

    override fun onResume() {
        super.onResume()
        if (AppLockManager.shouldLock(this)) launchLock() else showContent()
        TodayWidgetProvider.refreshAll(this)
    }

    override fun onPause() {
        super.onPause()
        AppLockManager.onBackground(this)
    }

    private fun launchLock() {
        if (AppLockManager.lockScreenShowing) return
        hideContent()
        lockLauncher.launch(Intent(this, LockActivity::class.java))
    }

    private fun hideContent() {
        contentHolder.visibility = View.INVISIBLE
        bottomNav.visibility = View.INVISIBLE
    }

    private fun showContent() {
        contentHolder.visibility = View.VISIBLE
        bottomNav.visibility = View.VISIBLE
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyThemeColors()
        val current = supportFragmentManager.findFragmentById(R.id.fragment_container)
        if (current != null) {
            val fresh: Fragment = when (current) {
                is SettingsFragment -> SettingsFragment()
                is DashboardFragment -> DashboardFragment()
                is StudentsFragment -> StudentsFragment()
                is StatsFragment -> StatsFragment()
                else -> ScheduleFragment()
            }
            val t = supportFragmentManager.beginTransaction().replace(R.id.fragment_container, fresh)
            if (current is SettingsFragment) t.addToBackStack("settings")
            t.commit()
        }
    }

    private fun applyThemeColors() {
        val accent = ContextCompat.getColor(this, R.color.accent)
        val inactive = ContextCompat.getColor(this, R.color.tab_unselected_text)
        val navColors = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(accent, inactive)
        )
        bottomNav.itemIconTintList = navColors
        bottomNav.itemTextColor = navColors
        bottomNav.setBackgroundColor(ContextCompat.getColor(this, R.color.tab_background))
        rootContainer.setBackgroundColor(ContextCompat.getColor(this, R.color.app_background))
    }

    private fun currentTabTitle(): String = when (bottomNav.selectedItemId) {
        R.id.nav_dashboard -> "I.Tutor"
        R.id.nav_students -> "Ученики"
        R.id.nav_stats -> "Финансы"
        else -> "Расписание"
    }

    private fun switchFragment(fragment: Fragment, title: String) {
        supportFragmentManager.beginTransaction().replace(R.id.fragment_container, fragment).commit()
        headerTitle.text = title
    }

    private fun openSettings() {
        if (supportFragmentManager.backStackEntryCount > 0) return
        supportFragmentManager.beginTransaction()
            .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out)
            .replace(R.id.fragment_container, SettingsFragment())
            .addToBackStack("settings")
            .commit()
        headerTitle.text = "Настройки"
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (supportFragmentManager.backStackEntryCount > 0) supportFragmentManager.popBackStack()
        else super.onBackPressed()
    }
}