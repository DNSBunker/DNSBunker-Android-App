package org.dnsbunker.android

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import org.dnsbunker.android.core.UserSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowVpnService

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AlwaysOnSettingsTest {
    private fun withActivity(block: (MainActivity) -> Unit) {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        val activity = controller.get()
        UserSettings(activity).update { it.copy(updateCheck = false) }
        controller.setup()
        try {
            block(activity)
            assertNull(shadowOf(activity.application).nextStartedService)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun privateDnsTakesPriorityOverVpnConsent() = withActivity { activity ->
        Settings.Global.putString(activity.contentResolver, "private_dns_mode", "hostname")
        try {
            ShadowVpnService.setPrepareResult(Intent("vpn.confirm"))
            activity.openAlwaysOnSettings()
            assertEquals(Settings.ACTION_WIRELESS_SETTINGS, shadowOf(activity).nextStartedActivity.action)
        } finally {
            Settings.Global.putString(activity.contentResolver, "private_dns_mode", null)
        }
    }

    @Test fun alreadyAuthorizedOpensSettingsDirectly() = withActivity { activity ->
        ShadowVpnService.setPrepareResult(null)
        activity.openAlwaysOnSettings()
        assertEquals(Settings.ACTION_VPN_SETTINGS, shadowOf(activity).nextStartedActivity.action)
    }

    @Test fun freshInstallWaitsForConsent() = withActivity { activity ->
        ShadowVpnService.setPrepareResult(Intent("vpn.confirm"))
        activity.openAlwaysOnSettings()
        val shadow = shadowOf(activity)
        val consent = shadow.nextStartedActivityForResult.intent
        assertEquals("vpn.confirm", consent.action)
        assertNull(shadow.nextStartedActivityForResult)
        ShadowVpnService.setPrepareResult(null)
        shadow.receiveResult(consent, Activity.RESULT_OK, null)
        assertEquals(Settings.ACTION_VPN_SETTINGS, shadow.nextStartedActivityForResult.intent.action)
    }

    @Test fun cancellationStaysInApp() = withActivity { activity ->
        ShadowVpnService.setPrepareResult(Intent("vpn.confirm"))
        activity.openAlwaysOnSettings()
        val shadow = shadowOf(activity)
        shadow.receiveResult(shadow.nextStartedActivityForResult.intent, Activity.RESULT_CANCELED, null)
        assertNull(shadow.nextStartedActivityForResult)
    }

    @Test fun revokedGrantDoesNotLoopOrOpenEmptyList() = withActivity { activity ->
        ShadowVpnService.setPrepareResult(Intent("vpn.confirm"))
        activity.openAlwaysOnSettings()
        val shadow = shadowOf(activity)
        shadow.receiveResult(shadow.nextStartedActivityForResult.intent, Activity.RESULT_OK, null)
        assertNull(shadow.nextStartedActivityForResult)
    }
}
