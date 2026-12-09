package coredevices.libindex.device

/**
 * Both sides of the link between the phone and an Index device, in dBm.
 */
data class RSSIMeasurement(
    /** The device's mean measurement of the phone's signal. */
    val deviceRSSI: Float,
    /** The phone's measurement of the device's signal on the same connection, if it could be read. */
    val phoneRSSI: Float?,
)
