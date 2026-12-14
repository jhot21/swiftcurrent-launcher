package me.jhot.swiftcurrent.core

/** A flattened component, "package/.Class", as stored in favorites and settings. */
@JvmInline
value class ComponentKey(val flat: String) {
    val packageName: String get() = flat.substringBefore('/')
    val className: String get() = if ('/' in flat) flat.substringAfter('/') else ""
}
