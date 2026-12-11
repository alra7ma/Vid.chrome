package com.example.data.network

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Xml
import com.example.data.tasks.TaskCategory
import com.example.data.tasks.TaskCenterManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL

data class DlnaDevice(
    val udn: String,
    val friendlyName: String,
    val manufacturer: String,
    val locationUrl: String,
    val avTransportControlUrl: String
)

data class DlnaActionResult(
    val success: Boolean,
    val message: String
)

class DlnaMediaCaster(
    private val context: Context,
    private val localWifiServer: LocalWifiHttpServer,
    private val taskCenterManager: TaskCenterManager
) {
    suspend fun discoverDevices(timeoutMs: Int = 3200): List<DlnaDevice> = withContext(Dispatchers.IO) {
        val taskId = "dlna_scan_${System.currentTimeMillis()}"
        taskCenterManager.startTask(
            id = taskId,
            title = "البحث عن أجهزة التلفاز DLNA",
            detail = "إرسال استعلام SSDP عبر الشبكة المحلية...",
            category = TaskCategory.DLNA_CAST
        )

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = wifiManager?.createMulticastLock("vidyohatek_dlna_lock")?.apply {
            setReferenceCounted(true)
            runCatching { acquire() }
        }

        val locations = linkedSetOf<String>()
        try {
            val queries = listOf(
                buildSsdpSearchPayload("urn:schemas-upnp-org:device:MediaRenderer:1"),
                buildSsdpSearchPayload("urn:schemas-upnp-org:service:AVTransport:1"),
                buildSsdpSearchPayload("ssdp:all")
            )
            DatagramSocket().use { socket ->
                socket.soTimeout = 750
                val multicastGroup = InetAddress.getByName("239.255.255.250")
                queries.forEach { queryBytes ->
                    val packet = DatagramPacket(queryBytes, queryBytes.size, multicastGroup, 1900)
                    runCatching { socket.send(packet) }
                }

                val deadline = System.currentTimeMillis() + timeoutMs
                val buffer = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    val responsePacket = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(responsePacket)
                        val text = String(responsePacket.data, 0, responsePacket.length, Charsets.UTF_8)
                        val stOrNt = text.lowercase()
                        if (stOrNt.contains("mediarenderer") || stOrNt.contains("avtransport") || stOrNt.contains("location:")) {
                            parseSsdpLocation(text)?.let { locations += it }
                        }
                    } catch (_: SocketTimeoutException) {
                        // keep polling until deadline
                    }
                }
            }

            val devices = locations.mapNotNull { loc -> fetchDeviceDescriptor(loc) }
                .distinctBy { it.avTransportControlUrl }

            taskCenterManager.finishTask(
                id = taskId,
                taskType = "DLNA_DISCOVERY",
                title = "فحص أجهزة DLNA",
                detail = if (devices.isEmpty()) "لم يتم العثور على شاشات متصلة" else "تم اكتشاف ${devices.size} جهاز عرض.",
                success = true
            )
            devices
        } catch (t: Throwable) {
            taskCenterManager.finishTask(
                id = taskId,
                taskType = "DLNA_DISCOVERY",
                title = "فحص أجهزة DLNA",
                detail = t.localizedMessage ?: "تعذر فحص الشبكة",
                success = false
            )
            emptyList()
        } finally {
            runCatching {
                if (lock?.isHeld == true) lock.release()
            }
        }
    }

    suspend fun fetchDeviceDescriptor(locationUrl: String): DlnaDevice? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(locationUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 3000
                requestMethod = "GET"
            }
            conn.inputStream.bufferedReader().use { reader ->
                val xml = reader.readText()
                parseDeviceXml(xml, locationUrl)
            }
        }.getOrNull()
    }

    suspend fun castVideo(
        device: DlnaDevice,
        videoUriString: String,
        title: String
    ): DlnaActionResult = withContext(Dispatchers.IO) {
        val taskId = "dlna_cast_${System.currentTimeMillis()}"
        taskCenterManager.startTask(
            id = taskId,
            title = "بث إلى ${device.friendlyName}",
            detail = "تجهيز رابط البث المحلي وإرسال الفيديو للتلفاز...",
            category = TaskCategory.DLNA_CAST
        )
        runCatching {
            val streamUrl = localWifiServer.buildVideoStreamUrl(videoUriString)
            val safeTitle = escapeXml(title.ifBlank { "فيديو فيديوهاتك" })
            val safeUrl = escapeXml(streamUrl)
            val didl = escapeXml(
                """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/"><item id="0" parentID="-1" restricted="1"><dc:title>$safeTitle</dc:title><upnp:class>object.item.videoItem</upnp:class><res protocolInfo="http-get:*:video/mp4:*">$safeUrl</res></item></DIDL-Lite>"""
            )
            val setUriBody = """
                <?xml version="1.0" encoding="utf-8"?>
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
                  <s:Body>
                    <u:SetAVTransportURI xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                      <InstanceID>0</InstanceID>
                      <CurrentURI>$safeUrl</CurrentURI>
                      <CurrentURIMetaData>$didl</CurrentURIMetaData>
                    </u:SetAVTransportURI>
                  </s:Body>
                </s:Envelope>
            """.trimIndent()

            sendSoapAction(device.avTransportControlUrl, "SetAVTransportURI", setUriBody)
            val playRes = play(device)
            taskCenterManager.finishTask(
                id = taskId,
                taskType = "DLNA_CAST",
                title = "بث إلى ${device.friendlyName}",
                detail = if (playRes.success) "بدأ تشغيل ($title) على التلفاز." else playRes.message,
                success = playRes.success
            )
            if (playRes.success) {
                DlnaActionResult(true, "تم إرسال البث إلى ${device.friendlyName} بنجاح")
            } else {
                playRes
            }
        }.getOrElse { err ->
            val msg = err.localizedMessage ?: "فشل البث عبر DLNA"
            taskCenterManager.finishTask(
                id = taskId,
                taskType = "DLNA_CAST",
                title = "فشل البث إلى ${device.friendlyName}",
                detail = msg,
                success = false
            )
            DlnaActionResult(false, msg)
        }
    }

    suspend fun play(device: DlnaDevice): DlnaActionResult = withContext(Dispatchers.IO) {
        val body = """
            <?xml version="1.0" encoding="utf-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
              <s:Body>
                <u:Play xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                  <InstanceID>0</InstanceID>
                  <Speed>1</Speed>
                </u:Play>
              </s:Body>
            </s:Envelope>
        """.trimIndent()
        sendSoapSafely(device.avTransportControlUrl, "Play", body, "تم التشغيل على التلفاز")
    }

    suspend fun pause(device: DlnaDevice): DlnaActionResult = withContext(Dispatchers.IO) {
        val body = """
            <?xml version="1.0" encoding="utf-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
              <s:Body>
                <u:Pause xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                  <InstanceID>0</InstanceID>
                </u:Pause>
              </s:Body>
            </s:Envelope>
        """.trimIndent()
        sendSoapSafely(device.avTransportControlUrl, "Pause", body, "تم الإيقاف المؤقت على التلفاز")
    }

    suspend fun stop(device: DlnaDevice): DlnaActionResult = withContext(Dispatchers.IO) {
        val body = """
            <?xml version="1.0" encoding="utf-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
              <s:Body>
                <u:Stop xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                  <InstanceID>0</InstanceID>
                </u:Stop>
              </s:Body>
            </s:Envelope>
        """.trimIndent()
        sendSoapSafely(device.avTransportControlUrl, "Stop", body, "تم إيقاف البث على التلفاز")
    }

    private fun sendSoapSafely(
        controlUrl: String,
        action: String,
        body: String,
        successMsg: String
    ): DlnaActionResult = runCatching {
        sendSoapAction(controlUrl, action, body)
        DlnaActionResult(true, successMsg)
    }.getOrElse { err ->
        DlnaActionResult(false, err.localizedMessage ?: "خطأ في أمر $action")
    }

    private fun sendSoapAction(controlUrl: String, action: String, soapXml: String) {
        val bytes = soapXml.toByteArray(Charsets.UTF_8)
        val conn = (URL(controlUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 5000
            readTimeout = 5000
            doOutput = true
            setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            setRequestProperty("SOAPACTION", "\"urn:schemas-upnp-org:service:AVTransport:1#$action\"")
            setRequestProperty("Content-Length", bytes.size.toString())
        }
        conn.outputStream.use { it.write(bytes) }
        val code = conn.responseCode
        if (code !in 200..299) {
            val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
            throw IllegalStateException("HTTP $code: $err")
        }
    }

    companion object {
        private fun buildSsdpSearchPayload(searchTarget: String): ByteArray {
            val msg = "M-SEARCH * HTTP/1.1\r\n" +
                "HOST: 239.255.255.250:1900\r\n" +
                "MAN: \"ssdp:discover\"\r\n" +
                "MX: 2\r\n" +
                "ST: $searchTarget\r\n\r\n"
            return msg.toByteArray(Charsets.US_ASCII)
        }

        fun parseSsdpLocation(rawResponse: String): String? {
            rawResponse.lineSequence().forEach { line ->
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val key = line.substring(0, idx).trim()
                    if (key.equals("LOCATION", ignoreCase = true)) {
                        return line.substring(idx + 1).trim().takeIf { it.startsWith("http", ignoreCase = true) }
                    }
                }
            }
            return null
        }

        fun parseDeviceXml(xmlContent: String, locationUrl: String): DlnaDevice? {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(xmlContent))

            var friendlyName = ""
            var manufacturer = ""
            var udn = locationUrl
            var inService = false
            var currentServiceType = ""
            var currentControlUrl = ""
            var avTransportControl: String? = null

            var currentTag = ""
            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        currentTag = parser.name.orEmpty()
                        if (currentTag.equals("service", ignoreCase = true)) {
                            inService = true
                            currentServiceType = ""
                            currentControlUrl = ""
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val txt = parser.text?.trim().orEmpty()
                        if (txt.isNotEmpty()) {
                            when {
                                !inService && currentTag.equals("friendlyName", ignoreCase = true) && friendlyName.isBlank() ->
                                    friendlyName = txt
                                !inService && currentTag.equals("manufacturer", ignoreCase = true) && manufacturer.isBlank() ->
                                    manufacturer = txt
                                !inService && currentTag.equals("UDN", ignoreCase = true) ->
                                    udn = txt
                                inService && currentTag.equals("serviceType", ignoreCase = true) ->
                                    currentServiceType = txt
                                inService && currentTag.equals("controlURL", ignoreCase = true) ->
                                    currentControlUrl = txt
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name.equals("service", ignoreCase = true)) {
                            if (currentServiceType.contains("AVTransport", ignoreCase = true) &&
                                currentControlUrl.isNotBlank()
                            ) {
                                avTransportControl = currentControlUrl
                            }
                            inService = false
                        }
                        currentTag = ""
                    }
                }
                eventType = parser.next()
            }

            val rawCtrl = avTransportControl ?: return null
            val resolvedControl = runCatching {
                URL(URL(locationUrl), rawCtrl).toString()
            }.getOrDefault(rawCtrl)

            return DlnaDevice(
                udn = udn,
                friendlyName = friendlyName.ifBlank { "تلفاز ذكي (DLNA)" },
                manufacturer = manufacturer.ifBlank { "UPnP MediaRenderer" },
                locationUrl = locationUrl,
                avTransportControlUrl = resolvedControl
            )
        }

        private fun escapeXml(input: String): String = input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }
}
