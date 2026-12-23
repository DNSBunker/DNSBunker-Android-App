package org.dnsbunker.android.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.os.Process
import android.system.OsConstants
import org.dnsbunker.android.R
import org.dnsbunker.android.core.AskingApp
import org.dnsbunker.android.core.Flow
import java.util.concurrent.ConcurrentHashMap

internal class QueryOwners(
    private val context: Context,
    private val ownerUid: (Flow) -> Int = systemLookup(context),
) {
    companion object {
        private const val USER_RANGE = 100_000

        private const val SANDBOX_OFFSET = 10_000
        private val sandboxes = 20_000..29_999

        val supported: Boolean get() = Build.VERSION.SDK_INT >= 30

        fun isCore(uid: Int): Boolean = uid % USER_RANGE < Process.FIRST_APPLICATION_UID

        private fun systemLookup(context: Context): (Flow) -> Int {
            val manager by lazy { context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager }
            return { flow ->
                val protocol = if (flow.udp) OsConstants.IPPROTO_UDP else OsConstants.IPPROTO_TCP
                if (Build.VERSION.SDK_INT >= 29) manager.getConnectionOwnerUid(protocol, flow.app, flow.target) else -1
            }
        }
    }

    private val apps = ConcurrentHashMap<Int, AskingApp>()

    fun forget() = apps.clear()

    fun uid(flow: Flow): Int? {
        if (!supported) return null
        val uid = try { ownerUid(flow) } catch (_: RuntimeException) { return null }
        return if (uid < 0) null else if (uid % USER_RANGE in sandboxes) uid - SANDBOX_OFFSET else uid
    }

    fun accounts(packages: Set<String>): Map<String, Int> = packages.mapNotNull { pkg ->
        val uid = runCatching { context.packageManager.getApplicationInfo(pkg, 0).uid }.getOrNull()
        if (uid == null || isCore(uid) || uid == Process.myUid()) null else pkg to uid
    }.toMap()

    fun app(uid: Int): AskingApp? {
        apps[uid]?.let { return it }
        val app = if (isCore(uid)) AskingApp(context.getString(R.string.apps_system_tag)) else {
            val manager = context.packageManager
            val names = manager.getPackagesForUid(uid).orEmpty().sorted().mapNotNull { pkg ->
                runCatching { pkg to manager.getApplicationLabel(manager.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
            }
            val label = names.map { it.second }.distinct().sorted().joinToString(" / ", limit = 2, truncated = "…")
            if (label.isBlank()) return null
            AskingApp(label, names.first().first)
        }
        apps[uid] = app
        return app
    }
}
