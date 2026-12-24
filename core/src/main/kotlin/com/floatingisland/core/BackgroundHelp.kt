package com.floatingisland.core

/** Which set of "allow background running" instructions applies to a device maker. */
enum class MakerKey { Samsung, Xiaomi, OnePlus, Huawei, Generic }

/** Maps `Build.MANUFACTURER` to a [MakerKey] (Requirement 24.7). */
object BackgroundHelp {
    fun keyFor(manufacturer: String?): MakerKey {
        val m = manufacturer.orEmpty().trim().lowercase()
        return when {
            m.contains("samsung") -> MakerKey.Samsung
            m.contains("xiaomi") || m.contains("poco") || m.contains("redmi") -> MakerKey.Xiaomi
            m.contains("oneplus") || m.contains("oppo") || m.contains("realme") -> MakerKey.OnePlus
            m.contains("huawei") || m.contains("honor") -> MakerKey.Huawei
            else -> MakerKey.Generic
        }
    }
}
