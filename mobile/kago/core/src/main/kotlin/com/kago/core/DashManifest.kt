package com.kago.core

import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

class DashManifest private constructor(val isEncrypted: Boolean, val isLive: Boolean) {
    companion object {
        /** Null bila XML rusak atau memuat DOCTYPE (ditolak untuk mencegah serangan XXE). */
        fun parse(text: String): DashManifest? {
            if (text.contains("<!DOCTYPE", ignoreCase = true)) return null
            return runCatching {
                val document = DocumentBuilderFactory.newInstance()
                    .apply { isNamespaceAware = true }
                    .newDocumentBuilder()
                    .parse(InputSource(StringReader(text.removePrefix("\uFEFF").trimStart())))
                DashManifest(
                    isEncrypted = document.getElementsByTagNameNS("*", "ContentProtection").length > 0,
                    isLive = document.documentElement.getAttribute("type") == "dynamic",
                )
            }.getOrNull()
        }
    }
}
