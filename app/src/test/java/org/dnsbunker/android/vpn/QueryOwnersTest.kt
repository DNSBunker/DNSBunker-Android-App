package org.dnsbunker.android.vpn

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Process
import java.net.InetSocketAddress
import org.dnsbunker.android.R
import org.dnsbunker.android.core.AskingApp
import org.dnsbunker.android.core.Flow
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class QueryOwnersTest {
    private val context = RuntimeEnvironment.getApplication()
    private val flow = Flow(true, InetSocketAddress("198.18.0.2", 40_000), InetSocketAddress("198.18.0.1", 53))
    private val owners = QueryOwners(context) { error("must not be asked") }

    private fun install(pkg: String, label: String, uid: Int) {
        val info = PackageInfo().apply {
            packageName = pkg
            applicationInfo = ApplicationInfo().apply { packageName = pkg; name = label; nonLocalizedLabel = label; this.uid = uid }
        }
        shadowOf(context.packageManager).installPackage(info)
        val packages = context.packageManager.getPackagesForUid(uid).orEmpty().toList() + pkg
        shadowOf(context.packageManager).setPackagesForUid(uid, *packages.distinct().toTypedArray())
    }

    @Test fun findsTheAccountThatOwnsTheSocket() {
        val asked = mutableListOf<Flow>()
        assertEquals(10_123, QueryOwners(context) { asked += it; 10_123 }.uid(flow))
        assertEquals(listOf(flow), asked)
        assertNull("the socket is gone", QueryOwners(context) { Process.INVALID_UID }.uid(flow))
        for ((account, app) in listOf(20_123 to 10_123, 1_029_999 to 1_019_999, 19_999 to 19_999, 30_000 to 30_000, 1_000 to 1_000))
            assertEquals("ads run under an account of their own", app, QueryOwners(context) { account }.uid(flow))
        assertNull(QueryOwners(context) { throw SecurityException("not the active VPN") }.uid(flow))
    }

    @Test fun appsSystemAndSharedAccountsGetReadableNames() {
        install("test.browser", "Browser", 10_123)
        for (index in 1..3) install("test.shared$index", "Part $index", 10_300)
        val system = AskingApp(context.getString(R.string.apps_system_tag))
        assertEquals(AskingApp("Browser", "test.browser"), owners.app(10_123))
        assertEquals(system, owners.app(1_051))
        assertEquals("other users have a system too", system, owners.app(1_001_051))
        assertEquals(AskingApp("Part 1 / Part 2 / …", "test.shared1"), owners.app(10_300))
        assertNull("no package belongs to this account", owners.app(10_999))
    }

    @Test fun renamedAppsAreReadAgainAfterAPackageChange() {
        install("test.old", "Old", 10_400)
        assertEquals("Old", owners.app(10_400)?.name)
        install("test.old", "New", 10_400)
        assertEquals("Old", owners.app(10_400)?.name)
        owners.forget()
        assertEquals("New", owners.app(10_400)?.name)
    }

    @Test fun onlyRealAppsCanBeBlocked() {
        install("test.game", "Game", 10_500)
        install("test.core", "Core", Process.SYSTEM_UID)
        install("test.self", "Self", Process.myUid())
        assertEquals(mapOf("test.game" to 10_500), owners.accounts(setOf("test.game", "test.core", "test.self", "test.gone")))
    }

    @Test @Config(sdk = [29]) fun olderAndroidAsksForEveryApp() {
        assertFalse(QueryOwners.supported)
        assertNull(owners.uid(flow))
    }
}
