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
package com.dsalmun.luxalarm.testing

import android.os.PowerManager
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowPowerManager

/** Robolectric only remembers the latest wake lock, and the media player creates its own too. */
@Implements(PowerManager::class)
class ShadowRecordingPowerManager : ShadowPowerManager() {
    @Implementation
    override fun newWakeLock(levelAndFlags: Int, tag: String?): PowerManager.WakeLock =
        super.newWakeLock(levelAndFlags, tag).also { created += it }

    companion object {
        private val created = mutableListOf<PowerManager.WakeLock>()

        fun isHeld(tag: String): Boolean = created.any { shadowOf(it).tag == tag && it.isHeld }

        fun reset() = created.clear()
    }
}
