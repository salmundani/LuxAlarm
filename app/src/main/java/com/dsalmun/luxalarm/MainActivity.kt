/*
 * This file is part of Lux Alarm, authored by Daniel Salmun.
 *
 * Lux Alarm is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Lux Alarm is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Lux Alarm.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.dsalmun.luxalarm

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.dsalmun.luxalarm.ui.theme.LuxAlarmTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private companion object {
        const val KEY_PENDING_PROMPT = "pending_permission_prompt"
        const val KEY_PROMPT_QUEUE = "permission_prompt_queue"
    }

    @VisibleForTesting
    internal var permissionIssues by mutableStateOf(emptyList<PermissionIssue>())
        private set

    @VisibleForTesting
    internal var pendingPrompt by mutableStateOf<PermissionIssue?>(null)
        private set

    private val promptQueue = ArrayDeque<PermissionIssue>()

    private val requestNotificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshPermissionIssues()
            showNextPrompt()
        }

    private val requestExactAlarmPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            onExactAlarmPermissionResult()
            showNextPrompt()
        }

    private val settingsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            refreshPermissionIssues()
            showNextPrompt()
        }

    /** Granting the permission does not re-arm the alarms its revocation cancelled. */
    @VisibleForTesting
    internal fun onExactAlarmPermissionResult() {
        refreshPermissionIssues()
        if (AppContainer.repository.canScheduleExactAlarms()) {
            lifecycleScope.launch { AppContainer.repository.scheduleNextAlarm() }
        }
        // Still denied: the banner on the alarm list says so and offers the setting again.
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionIssues()
        val promptGrantedFromSettings = pendingPrompt != null && pendingPrompt !in permissionIssues
        if (promptGrantedFromSettings) {
            pendingPrompt = null
            showNextPrompt()
        }
        if (AppContainer.repository.isAlarmRinging()) {
            if (AlarmService.isRunning) {
                val intent =
                    Intent(this, AlarmActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                startActivity(intent)
            } else {
                AppContainer.repository.clearRingingAlarm()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        refreshPermissionIssues()

        if (savedInstanceState == null) {
            // Not on recreation: a rotation must not walk the user through it all again.
            promptQueue.addAll(permissionIssues)
            showNextPrompt()
        } else {
            restorePrompts(savedInstanceState)
        }

        setContent {
            LuxAlarmTheme {
                LuxAlarmApp(permissionIssues = permissionIssues, onFixPermission = ::fixPermission)
                pendingPrompt?.let { issue ->
                    PermissionRationaleDialog(
                        issue = issue,
                        onContinue = ::continuePrompt,
                        onDismiss = ::dismissPrompt,
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PENDING_PROMPT, pendingPrompt?.name)
        outState.putStringArrayList(KEY_PROMPT_QUEUE, ArrayList(promptQueue.map { it.name }))
    }

    private fun restorePrompts(savedInstanceState: Bundle) {
        savedInstanceState.getStringArrayList(KEY_PROMPT_QUEUE)?.forEach { name ->
            promptQueue.add(PermissionIssue.valueOf(name))
        }
        pendingPrompt =
            savedInstanceState.getString(KEY_PENDING_PROMPT)?.let { PermissionIssue.valueOf(it) }
    }

    private fun refreshPermissionIssues() {
        permissionIssues = currentPermissionIssues(this)
    }

    // NOTIFICATIONS is only ever an issue on API 33+, where POST_NOTIFICATIONS exists.
    @SuppressLint("InlinedApi")
    private fun showNextPrompt() {
        while (true) {
            val next = promptQueue.removeFirstOrNull() ?: return
            if (next !in permissionIssues) continue
            if (
                next == PermissionIssue.NOTIFICATIONS &&
                    !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            ) {
                // A first ask: the system dialog explains itself. Already denied for good, it
                // returns at once, and the banner on the alarm list takes over.
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                pendingPrompt = next
            }
            return
        }
    }

    @VisibleForTesting
    internal fun continuePrompt() {
        val issue = pendingPrompt ?: return
        pendingPrompt = null
        fixPermission(issue)
    }

    @VisibleForTesting
    internal fun dismissPrompt() {
        pendingPrompt = null
        showNextPrompt()
    }

    // NOTIFICATIONS is only ever an issue on API 33+, where POST_NOTIFICATIONS exists.
    @SuppressLint("InlinedApi")
    private fun fixPermission(issue: PermissionIssue) {
        when (issue) {
            PermissionIssue.NOTIFICATIONS ->
                if (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                    requestNotificationPermissionLauncher.launch(
                        Manifest.permission.POST_NOTIFICATIONS,
                    )
                } else {
                    // Denied for good: only the system settings can turn notifications back on.
                    launchSettings(settingsLauncher, issue.settingsIntent(this))
                }
            PermissionIssue.EXACT_ALARMS ->
                launchSettings(requestExactAlarmPermissionLauncher, issue.settingsIntent(this))
            PermissionIssue.FULL_SCREEN ->
                launchSettings(settingsLauncher, issue.settingsIntent(this))
        }
    }

    private fun launchSettings(launcher: ActivityResultLauncher<Intent>, intent: Intent) {
        try {
            launcher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w("MainActivity", "No activity for ${intent.action}, opening app details", e)
            launcher.launch(appDetailsSettingsIntent(this))
        }
    }
}
