package org.positronicbrain.robbie.phone

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class ManifestTest {
    private val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("src/main/AndroidManifest.xml"))

    private fun elements(tag: String): List<Element> =
        manifest.getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }

    @Test
    fun noLinkFromAnotherAppReachesPairing() {
        assertFalse(elements("data").any { it.getAttribute("android:scheme") == "robbie" })
        assertFalse(
            elements("category").any { it.getAttribute("android:name") == "android.intent.category.BROWSABLE" },
        )
    }

    @Test
    fun aPhoneWithoutACameraCanStillInstall() {
        val features = elements("uses-feature").filter { "camera" in it.getAttribute("android:name") }
        assertTrue(features.any { it.getAttribute("android:name") == "android.hardware.camera" })
        features.forEach { assertEquals("false", it.getAttribute("android:required")) }
    }
}
