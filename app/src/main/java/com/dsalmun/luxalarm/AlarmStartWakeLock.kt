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

import android.content.Context
import android.os.PowerManager

/**
 * Keeps the CPU awake from the alarm broadcast until the ringtone plays. AlarmManager's wake lock
 * ends with the broadcast, but the service starts and prepares the ringtone asynchronously, so the
 * device could otherwise suspend in between and leave the alarm silent.
 */
object AlarmStartWakeLock {
    private const val TIMEOUT_MS = 10 * 60_000L

    private var wakeLock: PowerManager.WakeLock? = null

    /** Does nothing while already held, so each fallback ringtone can call it as it prepares. */
    @Synchronized
    fun acquire(context: Context) {
        if (wakeLock?.isHeld == true) return
        wakeLock =
            (context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LuxAlarm:starting")
                .apply {
                    setReferenceCounted(false)
                    acquire(TIMEOUT_MS)
                }
    }

    @Synchronized
    fun release() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }
}
