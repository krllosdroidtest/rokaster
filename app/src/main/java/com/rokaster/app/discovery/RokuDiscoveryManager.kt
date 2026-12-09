package com.rokaster.app.discovery

import android.content.Context
import android.net.wifi.WifiManager
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.rokaster.app.model.RokuDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

private val Context.rokuPrefsDataStore by preferencesDataStore(name = "rokaster_tv_prefs")

class RokuDiscoveryManager(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(2500, TimeUnit.MILLISECONDS)
        .build()

    companion object {
        private val KEY_DEFAULT_TV_ID = stringPreferencesKey("default_tv_id")
        private val KEY_DEFAULT_TV_NAME = stringPreferencesKey("default_tv_name")
        private val KEY_DEFAULT_TV_IP = stringPreferencesKey("default_tv_ip")
        private val KEY_DEFAULT_TV_MODEL = stringPreferencesKey("default_tv_model")
    }

    val savedDefaultTvFlow: Flow<RokuDevice?> = context.rokuPrefsDataStore.data.map { prefs ->
        val ip = prefs[KEY_DEFAULT_TV_IP] ?: return@map null
        RokuDevice(
            id = prefs[KEY_DEFAULT_TV_ID] ?: ip,
            friendlyName = prefs[KEY_DEFAULT_TV_NAME] ?: "Roku TV",
            modelName = prefs[KEY_DEFAULT_TV_MODEL] ?: "Roku Device",
            ipAddress = ip
        )
    }

    suspend fun getSavedDefaultTv(): RokuDevice? = savedDefaultTvFlow.first()

    suspend fun saveDefaultTv(device: RokuDevice) {
        context.rokuPrefsDataStore.edit { prefs ->
            prefs[KEY_DEFAULT_TV_ID] = device.id
            prefs[KEY_DEFAULT_TV_NAME] = device.friendlyName
            prefs[KEY_DEFAULT_TV_IP] = device.ipAddress
            prefs[KEY_DEFAULT_TV_MODEL] = device.modelName
        }
    }

    /**
     * Discovers all Roku TVs on the local Wi-Fi network via SSDP multicast (`roku:ecp`).
     */
    suspend fun discoverRokuTvs(): List<RokuDevice> = withContext(Dispatchers.IO) {
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val multicastLock = wifiManager.createMulticastLock("rokaster_ssdp_lock")
        multicastLock.setReferenceCounted(true)

        val discoveredIps = linkedSetOf<String>()
        try {
            multicastLock.acquire()
            val query = buildString {
                append("M-SEARCH * HTTP/1.1\r\n")
                append("Host: 239.255.255.250:1900\r\n")
                append("Man: \"ssdp:discover\"\r\n")
                append("ST: roku:ecp\r\n")
                append("MX: 2\r\n\r\n")
            }

            DatagramSocket().use { socket ->
                socket.soTimeout = 2200
                val group = InetAddress.getByName("239.255.255.250")
                val bytes = query.toByteArray()
                val packet = DatagramPacket(bytes, bytes.size, group, 1900)
                socket.send(packet)

                val buf = ByteArray(2048)
                val endTime = System.currentTimeMillis() + 2400
                while (System.currentTimeMillis() < endTime) {
                    try {
                        val responsePacket = DatagramPacket(buf, buf.size)
                        socket.receive(responsePacket)
                        val body = String(responsePacket.data, 0, responsePacket.length)
                        if (body.contains("roku:ecp", ignoreCase = true) || body.contains("Roku", ignoreCase = true)) {
                            responsePacket.address.hostAddress?.let { discoveredIps.add(it) }
                        }
                    } catch (_: SocketTimeoutException) {
                        break
                    }
                }
            }
        } finally {
            if (multicastLock.isHeld) multicastLock.release()
        }

        discoveredIps.mapNotNull { ip -> fetchRokuDeviceInfo(ip) }
    }

    suspend fun fetchRokuDeviceInfo(ipAddress: String): RokuDevice? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("http://$ipAddress:8060/query/device-info")
            .get()
            .build()

        runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val xml = resp.body?.string().orEmpty()
                val friendlyName = extractXmlTag(xml, "user-device-name")
                    ?: extractXmlTag(xml, "friendly-device-name")
                    ?: "Roku TV ($ipAddress)"
                val model = extractXmlTag(xml, "model-name") ?: "Roku TV"
                val deviceId = extractXmlTag(xml, "serial-number") ?: ipAddress
                val supportsHevc = xml.contains("<supports-hevc>true", ignoreCase = true) || model.contains("4K", true)
                val supportsAv1 = model.contains("Ultra", true) || model.contains("Plus", true)

                RokuDevice(
                    id = deviceId,
                    friendlyName = friendlyName,
                    modelName = model,
                    ipAddress = ipAddress,
                    supportsHevc = supportsHevc,
                    supportsAv1 = supportsAv1,
                    supportsVp9 = true
                )
            }
        }.getOrNull()
    }

    private fun extractXmlTag(xml: String, tag: String): String? {
        val regex = Regex("<$tag>(.*?)</$tag>", RegexOption.DOT_MATCHES_ALL)
        return regex.find(xml)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
    }
}
