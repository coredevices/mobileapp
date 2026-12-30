package coredevices.pebble.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import coredevices.libindex.device.KnownIndexDevice
import coredevices.util.Permission
import io.rebble.libpebblecommon.connection.AppContext
import io.rebble.libpebblecommon.image.PebbleBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.darwin.freeifaddrs
import platform.darwin.getifaddrs
import platform.darwin.ifaddrs
import platform.posix.AF_INET
import platform.posix.AF_INET6
import platform.posix.IFF_LOOPBACK
import platform.posix.IFF_UP
import platform.posix.NI_MAXHOST
import platform.posix.NI_NUMERICHOST
import platform.posix.getnameinfo
import coreapp.util.generated.resources.Res as UtilRes
import coreapp.util.generated.resources.remove
import org.jetbrains.compose.resources.stringResource

actual fun ImageBitmap.toPngBytes(): ByteArray {
    val skiaBitmap = asSkiaBitmap()
    skiaBitmap.setAlphaType(org.jetbrains.skia.ColorAlphaType.OPAQUE)
    return Image.makeFromBitmap(skiaBitmap).encodeToData(EncodedImageFormat.PNG)!!.bytes
}

actual fun PebbleBitmap.toImageBitmap(): ImageBitmap {
    val bytes = ByteArray(pixels.size * 4)
    for (i in pixels.indices) {
        val p = pixels[i]
        bytes[i * 4] = (p and 0xFF).toByte()
        bytes[i * 4 + 1] = ((p shr 8) and 0xFF).toByte()
        bytes[i * 4 + 2] = ((p shr 16) and 0xFF).toByte()
        bytes[i * 4 + 3] = ((p shr 24) and 0xFF).toByte()
    }
    val bitmap = Bitmap()
    bitmap.installPixels(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL), bytes, width * 4)
    return bitmap.asComposeImageBitmap()
}

actual fun scanPermission(): Permission? {
    return null
}

@OptIn(ExperimentalForeignApi::class)
actual fun getIPAddress(): Pair<String?, String?> {
    return memScoped {
        val ifap = alloc<CPointerVar<ifaddrs>>()
        if (getifaddrs(ifap.ptr) != 0) {
            return@memScoped Pair(null, null)
        }

        try {
            var tempAddr = ifap.value
            var v4: String? = null
            var v6: String? = null
            val lanV4 = mutableListOf<String>()
            var wifiV6: String? = null

            while (tempAddr != null) {
                val flags = tempAddr.pointed.ifa_flags
                val addr = tempAddr.pointed.ifa_addr
                val ifName = tempAddr.pointed.ifa_name?.toKString() ?: ""

                // Check if the interface is up and not a loopback
                if ((flags and IFF_UP.toUInt()) != 0u && (flags and IFF_LOOPBACK.toUInt()) == 0u && addr != null) {
                    val family = addr.pointed.sa_family.toInt()
                    if (family == AF_INET || family == AF_INET6) {
                        val host = allocArray<ByteVar>(NI_MAXHOST)
                        val saLen = addr.pointed.sa_len
                        val ret = getnameinfo(
                            addr, 
                            saLen.toUInt(), 
                            host, 
                            NI_MAXHOST.toUInt(), 
                            null, 
                            0u, 
                            NI_NUMERICHOST
                        )
                        
                        if (ret == 0) {
                            val ipStr = host.toKString()
                            val isWifi = ifName.startsWith("en")
                            val isVpn = ifName.startsWith("utun") || ifName.startsWith("ipsec")
                            
                            if (family == AF_INET) {
                                // Self-assigned, e.g. the USB link to a Mac: not reachable from the LAN.
                                val isLinkLocal = ipStr.startsWith("169.254.")
                                if ((isWifi || isVpn) && !isLinkLocal) {
                                    lanV4 += ipStr
                                } else if (v4 == null && !isLinkLocal) {
                                    v4 = ipStr
                                }
                            } else {
                                // For IPv6, prefer non-link-local addresses (not starting with fe80)
                                val isLinkLocal = ipStr.startsWith("fe80:")
                                if (!isLinkLocal) {
                                    if (isWifi) {
                                        wifiV6 = ipStr
                                    } else if (v6 == null) {
                                        v6 = ipStr
                                    }
                                }
                            }
                        }
                    }
                }
                tempAddr = tempAddr.pointed.ifa_next
            }
            
            // Prefer WiFi/VPN addresses over cellular
            Pair(lanV4.distinct().joinToString().ifEmpty { v4 }, wifiV6 ?: v6)
        } finally {
            freeifaddrs(ifap.value)
        }
    }
}

actual fun openSystemBluetoothSettings(appContext: AppContext) {
}

@Composable
actual fun RemovePairingMenuItem(
    ring: KnownIndexDevice,
    onShowRemoveDialog: () -> Unit,
    onHideMenu: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(stringResource(UtilRes.string.remove)) },
        leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
        onClick = {
            onShowRemoveDialog()
        },
    )
}