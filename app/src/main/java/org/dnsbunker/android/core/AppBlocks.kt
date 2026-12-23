package org.dnsbunker.android.core

data class AppBlocks(val wifi: Set<String> = emptySet(), val mobile: Set<String> = emptySet(), val local: Boolean = true) {
    val all: Set<String> get() = wifi + mobile

    fun on(mobileData: Boolean): Set<String> = if (mobileData) mobile else wifi

    fun withWifi(pkg: String, blocked: Boolean) = copy(wifi = if (blocked) wifi + pkg else wifi - pkg)
    fun withMobile(pkg: String, blocked: Boolean) = copy(mobile = if (blocked) mobile + pkg else mobile - pkg)

    operator fun minus(packages: Set<String>) = copy(wifi = wifi - packages, mobile = mobile - packages)
}
