package com.suzu.downloader.res

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class StringsLocalizationParityTest {

    private fun resolveStringsFile(qualifier: String): File {
        val candidates = listOf(
            File("app/src/main/res/$qualifier/strings.xml"),
            File("src/main/res/$qualifier/strings.xml"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $qualifier/strings.xml from working dir: ${File(".").absolutePath}")
    }

    private fun parseStringKeys(file: File): Set<String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val keys = linkedSetOf<String>()
        for (i in 0 until nodes.length) {
            val name = nodes.item(i).attributes?.getNamedItem("name")?.nodeValue
            if (!name.isNullOrBlank()) {
                assertTrue("Duplicate string key '$name' in ${file.path}", keys.add(name))
            }
        }
        return keys
    }

    @Test
    fun allLocalesHaveIdenticalStringKeys() {
        val baseKeys = parseStringKeys(resolveStringsFile("values"))
        val inKeys = parseStringKeys(resolveStringsFile("values-in"))
        val idKeys = parseStringKeys(resolveStringsFile("values-id"))

        val missingInIn = baseKeys - inKeys
        val extraInIn = inKeys - baseKeys
        assertEquals("values-in missing keys vs values", emptySet<String>(), missingInIn)
        assertEquals("values-in extra keys vs values", emptySet<String>(), extraInIn)

        val missingInId = baseKeys - idKeys
        val extraInId = idKeys - baseKeys
        assertEquals("values-id missing keys vs values", emptySet<String>(), missingInId)
        assertEquals("values-id extra keys vs values", emptySet<String>(), extraInId)
    }
}
