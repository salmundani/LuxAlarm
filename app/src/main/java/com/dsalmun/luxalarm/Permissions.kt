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
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri

enum class PermissionIssue(
    val title: String,
    val rationale: String,
    val banner: String,
) {
    NOTIFICATIONS(
        title = "Allow notifications",
        rationale =
            "A ringing alarm shows itself, and the screen to turn it off, through a notification. " +
                "Without notifications that screen may not appear when an alarm rings.",
        banner = "Notifications are off, so the alarm screen may not appear when an alarm rings.",
    ),
    EXACT_ALARMS(
        title = "Allow alarms & reminders",
        rationale =
            "Android needs this permission to ring an alarm at the exact minute you set. " +
                "Without it, Lux Alarm can't schedule alarms.",
        banner = "Alarms & reminders is off, so alarms can't be scheduled.",
    ),
    FULL_SCREEN(
        title = "Allow full-screen alarms",
        rationale =
            "This lets the alarm screen open over the lock screen when an alarm rings. " +
                "Without it you only get a notification, and have to tap it to turn the alarm off.",
        banner = "Full-screen alarms are off, so a ringing alarm only shows as a notification.",
    ),
}

/** In the order they are asked for: notifications first, as the system dialog needs no detour. */
fun currentPermissionIssues(context: Context): List<PermissionIssue> = buildList {
    if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
    ) {
        add(PermissionIssue.NOTIFICATIONS)
    }
    if (!AppContainer.repository.canScheduleExactAlarms()) add(PermissionIssue.EXACT_ALARMS)
    if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            !context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
    ) {
        add(PermissionIssue.FULL_SCREEN)
    }
}

/** Each issue only arises on an API level that has its screen; see [currentPermissionIssues]. */
@SuppressLint("InlinedApi")
fun PermissionIssue.settingsIntent(context: Context): Intent {
    val packageUri = "package:${context.packageName}".toUri()
    return when (this) {
        PermissionIssue.NOTIFICATIONS ->
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        PermissionIssue.EXACT_ALARMS ->
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).setData(packageUri)
        PermissionIssue.FULL_SCREEN ->
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).setData(packageUri)
    }
}

/** Some OEM and Go builds lack the specific screens; the app's details page always exists. */
fun appDetailsSettingsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        .setData("package:${context.packageName}".toUri())

@Composable
fun PermissionRationaleDialog(
    issue: PermissionIssue,
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(issue.title) },
        text = { Text(issue.rationale) },
        confirmButton = { TextButton(onClick = onContinue) { Text("Continue") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}

@Composable
fun PermissionBanners(
    issues: List<PermissionIssue>,
    onFix: (PermissionIssue) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (issues.isEmpty()) return
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        issues.forEach { issue ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors =
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
            ) {
                Row(
                    modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = issue.banner,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                    )
                    TextButton(onClick = { onFix(issue) }) { Text("Fix") }
                }
            }
        }
    }
}
