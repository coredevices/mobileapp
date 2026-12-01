package io.rebble.libpebblecommon.metadata.pbw.appinfo

import kotlinx.serialization.Serializable

/** http(s) image URLs shown in the app's locker UI for a sideloaded pbw. */
@Serializable
public data class Images internal constructor(
    val screenshot: String? = null,
    val list: String? = null,
    val listTintable: Boolean = false,
)
