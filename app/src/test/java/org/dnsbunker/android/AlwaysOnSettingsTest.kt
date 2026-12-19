package org.dnsbunker.android

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import org.dnsbunker.android.core.AppState
import org.dnsbunker.android.core.ProtectionStatus
import org.dnsbunker.android.core.UserSettings
import org.dnsbunker.android.vpn.DnsVpnService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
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

    @Test fun lockdownRecoveryOpensVpnSettingsEvenWithPrivateDns() = withActivity { activity ->
        Settings.Global.putString(activity.contentResolver, "private_dns_mode", "hostname")
        try {
            ShadowVpnService.setPrepareResult(Intent("vpn.confirm"))
            activity.openLockdownSettings()
            assertEquals(Settings.ACTION_VPN_SETTINGS, shadowOf(activity).nextStartedActivity.action)
            assertNull(shadowOf(activity).nextStartedActivity)
        } finally {
            Settings.Global.putString(activity.contentResolver, "private_dns_mode", null)
        }
    }

    @Test fun deniedProtectionConsentGivesFeedbackWithoutStartingService() = withActivity { activity ->
        ShadowVpnService.setPrepareResult(Intent("vpn.confirm"))
        activity.prepareVpn()
        val shadow = shadowOf(activity)
        shadow.receiveResult(shadow.nextStartedActivityForResult.intent, Activity.RESULT_CANCELED, null)
        assertEquals(activity.getString(R.string.vpn_error_detail), ShadowToast.getTextOfLatestToast())
        assertNull(shadow.nextStartedActivityForResult)
    }

    @Test fun revokedProtectionConsentDoesNotStartServiceOrLoop() = withActivity { activity ->
        ShadowVpnService.setPrepareResult(Intent("vpn.confirm"))
        activity.prepareVpn()
        val shadow = shadowOf(activity)
        shadow.receiveResult(shadow.nextStartedActivityForResult.intent, Activity.RESULT_OK, null)
        assertEquals(activity.getString(R.string.vpn_error_detail), ShadowToast.getTextOfLatestToast())
        assertNull(shadow.nextStartedActivityForResult)
    }

    @Test fun resumeClearsUnknownLockdownWhenProtectionIsOff() {
        val original = AppState.snapshot.value
        try {
            AppState.update { it.copy(status = ProtectionStatus.OFF, lockdown = true) }
            withActivity { assertEquals(false, AppState.snapshot.value.lockdown) }
        } finally {
            AppState.update { original }
        }
    }

    @Test fun resumeRefreshesFailedProtectionOnlyWhenWanted() {
        val original = AppState.snapshot.value
        try {
            for (wanted in listOf(false, true)) {
                val controller = Robolectric.buildActivity(MainActivity::class.java)
                val activity = controller.get()
                val settings = UserSettings(activity)
                settings.update { it.copy(updateCheck = false) }
                settings.setProtectionWanted(wanted)
                AppState.update { it.copy(status = ProtectionStatus.ERROR) }
                controller.setup()
                try {
                    val service = shadowOf(activity.application).nextStartedService
                    if (wanted) assertEquals(DnsVpnService.ACTION_REFRESH, service?.action) else assertNull(service)
                } finally {
                    settings.setProtectionWanted(false)
                    controller.pause().stop().destroy()
                }
            }
        } finally {
            AppState.update { original }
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
