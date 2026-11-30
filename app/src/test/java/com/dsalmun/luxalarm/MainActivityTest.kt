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
import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Looper
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.dsalmun.luxalarm.testing.AppContainerTestRule
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * `isAlarmRinging` is persisted but [AlarmService] is not, so a killed process leaves the flag set
 * with no service behind it — and every future alarm blocked.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MainActivityTest {
    @get:Rule val appContainer = AppContainerTestRule()
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var application: Application
    private var controller: ActivityController<MainActivity>? = null

    private val repository
        get() = appContainer.repository

    @Before
    fun setup() {
        application = ApplicationProvider.getApplicationContext()
        // Nothing to ask for by default; individual tests revoke what they are about.
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        repository.setShouldSucceed(true)
    }

    @After
    fun tearDown() {
        controller?.destroy()
        // A static that Robolectric's per-SDK sandbox classloader carries into the next test class.
        AlarmService.isRunning = false
    }

    @Test
    fun whenAnAlarmIsRingingAndTheServiceIsAlive_theAlarmScreenIsBroughtBack() {
        repository.setRingingAlarm()
        AlarmService.isRunning = true

        startAndSettle()
        resume()

        val started = assertNotNull(nextStartedActivity(), "The user must land back on the alarm")
        assertEquals(AlarmActivity::class.java.name, started.component?.className)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
        assertEquals(0, repository.clearRingingAlarmCallCount, "The alarm is genuinely still live")
    }

    /** The flag outlived its service; nothing but reopening the app will ever clear it. */
    @Test
    fun whenTheFlagIsStaleWithNoService_itIsCleared() {
        repository.setRingingAlarm()
        AlarmService.isRunning = false

        startAndSettle()
        resume()

        assertNull(nextStartedActivity(), "There is no alarm to return to")
        assertEquals(1, repository.clearRingingAlarmCallCount)
        assertFalse(repository.isAlarmRinging())
    }

    @Test
    fun whenNoAlarmIsRinging_resumingDoesNothing() {
        AlarmService.isRunning = true

        startAndSettle()
        resume()

        assertNull(nextStartedActivity())
        assertEquals(0, repository.clearRingingAlarmCallCount)
    }

    @Test
    fun withoutNotificationPermission_itIsRequested() {
        shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val activity = create()

        val request =
            assertNotNull(
                shadowOf(activity).lastRequestedPermission,
                "The alarm's foreground notification needs this permission",
            )
        assertTrue(
            request.requestedPermissions.contains(Manifest.permission.POST_NOTIFICATIONS),
            "Requested ${request.requestedPermissions.toList()}",
        )
    }

    @Test
    fun withNotificationPermission_nothingIsRequested() {
        val activity = create()

        assertNull(shadowOf(activity).lastRequestedPermission)
    }

    /** Without exact alarms the OS may delay an alarm by minutes, which is as good as silence. */
    @Test
    fun withoutExactAlarmPermission_aRationaleLeadsToTheSystemSetting() {
        repository.setShouldSucceed(false)

        show()

        assertPromptShown(PermissionIssue.EXACT_ALARMS)
        assertNull(
            startedIntentFor(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM),
            "Settings only opens once the user has read why",
        )

        compose.onNodeWithText("Continue").performClick()

        val intent =
            assertNotNull(
                startedIntentFor(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM),
                "The exact-alarm setting must be opened",
            )
        assertEquals("package:${application.packageName}", intent.data?.toString())
    }

    @Test
    fun dismissingARationale_movesOnToTheNextPermission() {
        repository.setShouldSucceed(false)
        show()

        compose.onNodeWithText("Not now").performClick()

        assertPromptShown(PermissionIssue.FULL_SCREEN)
        assertNull(startedIntentFor(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
    }

    @Test
    fun aDismissedPermission_staysVisibleAsAnIssue() {
        repository.setShouldSucceed(false)
        show()

        compose.onNodeWithText("Not now").performClick()
        compose.onNodeWithText("Not now").performClick()

        assertNoPrompt()
        compose.onNodeWithText(PermissionIssue.EXACT_ALARMS.banner).assertIsDisplayed()
        compose.onNodeWithText(PermissionIssue.FULL_SCREEN.banner).assertIsDisplayed()
    }

    /** Granted from Settings behind the app's back: asking for it would make no sense. */
    @Test
    fun aPermissionGrantedWhileItsRationaleIsOpen_movesOnToTheNext() {
        repository.setShouldSucceed(false)
        show()
        assertPromptShown(PermissionIssue.EXACT_ALARMS)

        repository.setShouldSucceed(true)
        controller!!.pause().resume()

        assertPromptShown(PermissionIssue.FULL_SCREEN)
    }

    /** A rotation recreates the activity; it must not walk the user through Settings again. */
    @Test
    fun recreating_doesNotAskAgain() {
        show()
        compose.onNodeWithText("Not now").performClick()
        drainStartedActivities()

        controller!!.recreate()

        assertNoPrompt()
        assertNull(nextStartedActivity(), "Nothing may be launched on recreation")
    }

    @Test
    fun recreating_keepsTheRationaleOnScreen() {
        show()

        controller!!.recreate()

        assertPromptShown(PermissionIssue.FULL_SCREEN)
    }

    @Test
    fun withExactAlarmPermission_theSystemSettingIsNotOpened() {
        create()

        assertNull(startedIntentFor(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
    }

    @Test
    fun whenTheUserReturnsHavingGrantedExactAlarms_alarmsAreRearmed() {
        val settings = openExactAlarmSettings()
        repository.setShouldSucceed(true)

        returnFrom(settings)

        assertEquals(1, repository.scheduleNextAlarmCallCount)
    }

    @Test
    fun whenTheUserReturnsStillDenied_nothingIsRearmed() {
        val settings = openExactAlarmSettings()

        returnFrom(settings)

        assertEquals(0, repository.scheduleNextAlarmCallCount, "Nothing can be armed yet")
    }

    /** Denied on launch, so the rationale sends the user to the setting they return from. */
    private fun openExactAlarmSettings(): Intent {
        repository.setShouldSucceed(false)
        show()
        compose.onNodeWithText("Continue").performClick()
        return assertNotNull(
            startedIntentFor(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM),
            "Precondition: the user was sent to the exact-alarm setting",
        )
    }

    /** The setting reports no result of its own, so the app has to look again. */
    private fun returnFrom(settings: Intent) {
        shadowOf(controller!!.get()).receiveResult(settings, Activity.RESULT_CANCELED, null)
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Robolectric reports the permission as unheld, so only the "ask" branch is reachable. */
    @Test
    fun withoutFullScreenIntentPermission_aRationaleLeadsToTheSystemSetting() {
        show()
        assertPromptShown(PermissionIssue.FULL_SCREEN)

        compose.onNodeWithText("Continue").performClick()

        val intent =
            assertNotNull(
                startedIntentFor(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT),
                "The full-screen-intent setting must be opened",
            )
        assertEquals("package:${application.packageName}", intent.data?.toString())
    }

    private fun assertPromptShown(issue: PermissionIssue) {
        compose.onNodeWithText(issue.title).assertIsDisplayed()
        PermissionIssue.entries
            .filter { it != issue }
            .forEach { compose.onNodeWithText(it.title).assertDoesNotExist() }
    }

    private fun assertNoPrompt() {
        compose.onNodeWithText("Continue").assertDoesNotExist()
    }

    /** Created, resumed and on screen, so the compose rule can see and click the dialog. */
    private fun show() {
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    }

    private fun create(): MainActivity {
        val c = Robolectric.buildActivity(MainActivity::class.java).create()
        controller = c
        return c.get()
    }

    /** Discards whatever `onCreate` launched, which would be mistaken for `onResume`'s intent. */
    private fun startAndSettle(): MainActivity {
        val activity = create()
        controller?.start()
        drainStartedActivities()
        return activity
    }

    private fun drainStartedActivities() {
        while (nextStartedActivity() != null) {}
    }

    private fun resume() {
        controller?.resume()
    }

    private fun nextStartedActivity(): Intent? = shadowOf(application).nextStartedActivity

    /** Several intents may have been started, so match on the action. */
    private fun startedIntentFor(action: String): Intent? = generateSequence {
        nextStartedActivity()
    }
        .firstOrNull { it.action == action }
}
