package com.example.testing

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.app.usage.UsageStatsManager
import android.view.Gravity
import java.util.Calendar
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.button.MaterialButton

class MainActivity : AppCompatActivity() {
    companion object {
        private const val NOTIFICATION_PERMISSION_REQUEST_CODE = 1001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        try {
            setupSwipeRefresh()
            setupUI()
            startBlockerServiceIfNeeded()
            startPeriodicStatsUpdate()
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, "Error starting app: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private var periodicUpdateHandler: android.os.Handler? = null
    private var periodicUpdateRunnable: Runnable? = null

    override fun onResume() {
        super.onResume()
        // Update UI and stats when returning from other activities
        setupUI()
        updateStatsDisplay()
        startPeriodicStatsUpdate()
    }

    override fun onPause() {
        super.onPause()
        // Stop periodic updates when app is not visible
        stopPeriodicStatsUpdate()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        
        when (requestCode) {
            NOTIFICATION_PERMISSION_REQUEST_CODE -> {
                if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    Toast.makeText(this, "Notification permission granted!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Notification permission denied. Some features may not work properly.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun setupUI() {
        try {
        val prefs = getSharedPreferences("blocked_apps", MODE_PRIVATE)
        val hasSelectedApps = (prefs.getStringSet("blocked_packages", emptySet())?.isNotEmpty() == true)
        val hasTimeLimits = !prefs.getString("time_limits", null).isNullOrEmpty()

        val accessButton = findViewById<MaterialButton>(R.id.accessButton)
        val selectAppsButton = findViewById<MaterialButton>(R.id.selectAppsButton)
        val setTimeLimitsButton = findViewById<MaterialButton>(R.id.setTimeLimitsButton)

            // Show/hide access button based on permission
        if (hasUsageStatsPermission(this)) {
            accessButton.visibility = View.GONE
        } else {
            accessButton.visibility = View.VISIBLE
            accessButton.setOnClickListener {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                Toast.makeText(this, "Please grant usage access in settings", Toast.LENGTH_SHORT).show()
            }
        }

            // Update button states based on app state
            if (hasSelectedApps) {
                selectAppsButton.text = getString(R.string.select_apps_to_block)
                setTimeLimitsButton.isEnabled = true
            } else {
                selectAppsButton.text = getString(R.string.select_apps_to_block)
                setTimeLimitsButton.isEnabled = false
            }

            if (hasTimeLimits) {
                setTimeLimitsButton.text = getString(R.string.update_time_limits)
            } else {
                setTimeLimitsButton.text = getString(R.string.set_time_limits)
            }

        selectAppsButton.setOnClickListener {
            if (hasUsageStatsPermission(this@MainActivity)) {
                startActivity(Intent(this@MainActivity, AppSelectionActivity::class.java))
            } else {
                Toast.makeText(this, "Please grant usage access first", Toast.LENGTH_SHORT).show()
            }
        }

        setTimeLimitsButton.setOnClickListener {
            if (hasSelectedApps) {
                startActivity(Intent(this@MainActivity, TimeLimitBlockingActivity::class.java))
            } else {
                Toast.makeText(this, "Please select apps first", Toast.LENGTH_SHORT).show()
            }
        }



            // Update stats display
            updateStatsDisplay()
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, "Error setting up UI: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }



    private fun startBlockerServiceIfNeeded() {
        try {
            val prefs = getSharedPreferences("blocked_apps", MODE_PRIVATE)
            val hasSelectedApps = (prefs.getStringSet("blocked_packages", emptySet())?.isNotEmpty() == true)
            val hasTimeLimits = !prefs.getString("time_limits", null).isNullOrEmpty()

            // Debug logging
            android.util.Log.d("MainActivity", "hasUsageStatsPermission: ${hasUsageStatsPermission(this)}")
            android.util.Log.d("MainActivity", "hasSelectedApps: $hasSelectedApps")
            android.util.Log.d("MainActivity", "hasTimeLimits: $hasTimeLimits")

            if (hasUsageStatsPermission(this) && hasSelectedApps && hasTimeLimits) {
                // Add a small delay to ensure proper user interaction
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    try {
                        ContextCompat.startForegroundService(this@MainActivity, Intent(this@MainActivity, BlockerService::class.java))
                        Toast.makeText(this@MainActivity, "Monitoring service started", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        android.util.Log.e("MainActivity", "Failed to start service: ${e.message}")
                        Toast.makeText(this@MainActivity, "Failed to start monitoring service: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }, 500) // 500ms delay
            } else {
                // Stop service if conditions are not met
                try {
                    stopService(Intent(this, BlockerService::class.java))
                } catch (_: Exception) {
                    // Ignore errors when stopping service
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, "Error managing service: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                context.applicationInfo.uid,
                context.packageName
            )
        } else {
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Binder.getCallingUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun setupSwipeRefresh() {
        val swipeRefreshLayout = findViewById<SwipeRefreshLayout>(R.id.swipeRefreshLayout)
        swipeRefreshLayout.setOnRefreshListener {
            // Force refresh usage data
            UsageUtils.resetIfNeeded(this)
            
            // Update UI and stats
            setupUI()
            updateStatsDisplay()
            
            // Stop the refresh animation
            swipeRefreshLayout.isRefreshing = false
            
            Toast.makeText(this, "Stats refreshed!", Toast.LENGTH_SHORT).show()
        }
        
        // Set refresh colors
        swipeRefreshLayout.setColorSchemeResources(
            R.color.colorPrimary,
            R.color.colorSecondary,
            R.color.colorPrimaryVariant
        )
    }

    private fun updateStatsDisplay() {
        try {
            // Ensure usage data is reset if needed (new day)
            UsageUtils.resetIfNeeded(this)
            
            val prefs = getSharedPreferences("blocked_apps", MODE_PRIVATE)
            val blockedApps = prefs.getStringSet("blocked_packages", emptySet()) ?: emptySet()
            val timeLimits = prefs.getString("time_limits", null)
                ?.split("|")
                ?.mapNotNull {
                    val parts = it.split(",")
                    if (parts.size == 2) parts[0] to (parts[1].toIntOrNull() ?: 0) else null
                }?.toMap() ?: emptyMap()

            // Get total device screen time
            val totalDeviceMinutes = getTotalDeviceScreenTime()
            val totalDeviceHours = totalDeviceMinutes / 60
            val totalDeviceRemainingMinutes = totalDeviceMinutes % 60

            // Get current usage for selected apps with validation
            val selectedAppUsage = blockedApps.associateWith { pkg ->
                val usage = UsageUtils.getAppUsageMinutes(this, pkg)
                // Ensure usage is not negative
                if (usage < 0) 0 else usage
            }
            
            // Get top apps usage for graph (excluding selected apps)
            val topAppsUsage = getTopAppsUsage(selectedAppUsage.keys.toSet())

            // Update UI
            findViewById<TextView>(R.id.totalScreenTime).text = getString(R.string.total_screen_time, totalDeviceHours, totalDeviceRemainingMinutes)

            // Update usage graph
            updateUsageGraph(topAppsUsage, selectedAppUsage, totalDeviceMinutes)

            // Update selected apps usage list
            updateSelectedAppsUsageList(selectedAppUsage, timeLimits)
            
            // Log stats for debugging
            android.util.Log.d("MainActivity", "Stats updated - Total Device: ${totalDeviceMinutes}m, Selected Apps: ${selectedAppUsage.values.sum()}m")
            
        } catch (e: Exception) {
            e.printStackTrace()
            android.util.Log.e("MainActivity", "Error updating stats: ${e.message}")
        }
    }

    private fun startPeriodicStatsUpdate() {
        // Stop any existing updates
        stopPeriodicStatsUpdate()
        
        periodicUpdateHandler = android.os.Handler(android.os.Looper.getMainLooper())
        periodicUpdateRunnable = object : Runnable {
            override fun run() {
                if (!isFinishing) {
                    updateStatsDisplay()
                    // Schedule next update
                    periodicUpdateHandler?.postDelayed(this, 30000) // 30 seconds
                }
            }
        }
        
        // Start the first update
        periodicUpdateRunnable?.let { runnable ->
            periodicUpdateHandler?.postDelayed(runnable, 30000)
        }
    }

    private fun stopPeriodicStatsUpdate() {
        periodicUpdateRunnable?.let { runnable ->
            periodicUpdateHandler?.removeCallbacks(runnable)
        }
        periodicUpdateHandler = null
        periodicUpdateRunnable = null
    }



    private fun getTotalDeviceScreenTime(): Int {
        return try {
            val usageStatsManager = getSystemService(USAGE_STATS_SERVICE) as UsageStatsManager

            // Get today's start time (midnight)
            val calendar = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val startTime = calendar.timeInMillis
            val endTime = System.currentTimeMillis()

            val usageStats = usageStatsManager.queryUsageStats(
                UsageStatsManager.INTERVAL_BEST,
                startTime,
                endTime
            )

            var totalScreenTimeMs = 0L
            val pm = packageManager

            for (usageStat in usageStats) {
                // Filter out apps that are not launchable by the user and our own app
                val launchIntent = pm.getLaunchIntentForPackage(usageStat.packageName)
                if (launchIntent != null && usageStat.packageName != packageName) {
                    totalScreenTimeMs += usageStat.totalTimeInForeground
                }
            }

            // Convert total milliseconds to minutes
            (totalScreenTimeMs / (1000 * 60)).toInt()
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error getting total device screen time: ${e.message}")
            0
        }
    }

    private fun getTopAppsUsage(excludePackages: Set<String>): List<Pair<String, Int>> {
        return try {
            val usageStatsManager = getSystemService(USAGE_STATS_SERVICE) as UsageStatsManager

            // Get today's start time (midnight)
            val calendar = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val startTime = calendar.timeInMillis
            val endTime = System.currentTimeMillis()

            val usageStats = usageStatsManager.queryUsageStats(
                UsageStatsManager.INTERVAL_BEST,
                startTime,
                endTime
            )

            val appUsageMap = mutableMapOf<String, Long>()
            val pm = packageManager

            for (usageStat in usageStats) {
                val packageName = usageStat.packageName
                // Filter out non-launchable apps and excluded packages
                val launchIntent = pm.getLaunchIntentForPackage(packageName)
                if (usageStat.totalTimeInForeground > 0 &&
                    launchIntent != null &&
                    !excludePackages.contains(packageName) &&
                    packageName != this.packageName
                ) {
                    appUsageMap[packageName] = (appUsageMap[packageName] ?: 0L) + usageStat.totalTimeInForeground
                }
            }

            // Convert milliseconds to minutes for the final list
            val appUsageInMinutes = appUsageMap.map { (pkg, timeMs) ->
                pkg to (timeMs / (1000 * 60)).toInt()
            }

            // Sort by usage and take top 5
            appUsageInMinutes.sortedByDescending { it.second }.take(5)
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error getting top apps usage: ${e.message}")
            emptyList()
        }
    }

    private fun updateUsageGraph(topAppsUsage: List<Pair<String, Int>>, selectedAppUsage: Map<String, Int>, totalDeviceMinutes: Int) {
        val graphContainer = findViewById<LinearLayout>(R.id.usageGraphContainer)
        graphContainer.removeAllViews()

        if (totalDeviceMinutes == 0) {
            val noDataText = TextView(this).apply {
                text = getString(R.string.no_usage_data_available)
                textSize = 14f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
                gravity = Gravity.CENTER
                setPadding(0, 16, 0, 16)
            }
            graphContainer.addView(noDataText)
            return
        }

        // Create graph for top apps
        topAppsUsage.forEach { (pkg, minutes) ->
            val percentage = (minutes.toFloat() / totalDeviceMinutes * 100).toInt()
            val appName = getAppName(pkg)
            
            val graphRow = createGraphRow(appName, minutes, percentage, false)
            graphContainer.addView(graphRow)
        }

        // Add selected apps to graph with different color
        selectedAppUsage.forEach { (pkg, minutes) ->
            val percentage = (minutes.toFloat() / totalDeviceMinutes * 100).toInt()
            val appName = getAppName(pkg)
            
            val graphRow = createGraphRow(appName, minutes, percentage, true)
            graphContainer.addView(graphRow)
        }
    }

    private fun createGraphRow(appName: String, minutes: Int, percentage: Int, isSelectedApp: Boolean): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 8, 0, 8)
        }

        // App name
        val nameText = TextView(this).apply {
            text = appName
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textPrimary))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.4f)
            maxLines = 1
        }

        // Progress bar background
        val progressBackground = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 8, 0.4f)
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
            alpha = 0.3f
        }

        // Progress bar fill
        val progressFill = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                (progressBackground.width * percentage / 100).coerceAtLeast(1),
                8
            )
            setBackgroundColor(
                if (isSelectedApp) 
                    ContextCompat.getColor(this@MainActivity, R.color.colorPrimary)
                else 
                    ContextCompat.getColor(this@MainActivity, R.color.colorSecondary)
            )
        }

        // Progress container
        val progressContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.4f)
            addView(progressFill)
        }

        // Time text
        val timeText = TextView(this).apply {
            text = getString(R.string.usage_minutes_percentage, minutes, percentage)
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.2f)
        }

        row.addView(nameText)
        row.addView(progressContainer)
        row.addView(timeText)

        return row
    }

    private fun updateSelectedAppsUsageList(selectedAppUsage: Map<String, Int>, timeLimits: Map<String, Int>) {
        val selectedAppsList = findViewById<LinearLayout>(R.id.selectedAppsUsageList)
        selectedAppsList.removeAllViews()

        if (selectedAppUsage.isEmpty()) {
            val noAppsText = TextView(this).apply {
                text = getString(R.string.no_apps_selected_for_tracking)
                textSize = 14f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
                setPadding(0, 8, 0, 8)
            }
            selectedAppsList.addView(noAppsText)
            return
        }

        // Sort apps by usage (highest first)
        val sortedApps = selectedAppUsage.entries.sortedByDescending { it.value }

        sortedApps.forEach { (pkg, used) ->
            val limit = timeLimits[pkg] ?: 0
            val appName = getAppName(pkg)
            
            val appRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 8, 0, 8)
            }

            val appNameText = TextView(this).apply {
                text = appName
                textSize = 14f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textPrimary))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val usageText = TextView(this).apply {
                text = if (limit > 0) {
                    val remaining = limit - used
                    if (remaining <= 0) {
                        setTextColor(ContextCompat.getColor(this@MainActivity, android.R.color.holo_red_dark))
                        "Used: ${used}m (Limit reached)"
                    } else {
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
                        "${used}m / ${limit}m (${remaining}m left)"
                    }
                } else {
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
                    "${used}m"
                }
                textSize = 12f
                gravity = Gravity.END
            }

            appRow.addView(appNameText)
            appRow.addView(usageText)
            selectedAppsList.addView(appRow)
        }
    }

    private fun getAppName(packageName: String): String {
        return try {
            val packageManager = packageManager
            val applicationInfo = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(applicationInfo).toString()
        } catch (_: Exception) {
            packageName
        }
    }

}
