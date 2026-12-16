/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ai

import moe.rukamori.archivetune.lyrics.language.LyricsTranslator
import moe.rukamori.archivetune.lyrics.parsing.LrcParser
import moe.rukamori.archivetune.lyrics.parsing.ttml.TtmlXmlUtils
import moe.rukamori.archivetune.lyrics.parsing.ttml.attribute
import moe.rukamori.archivetune.lyrics.parsing.ttml.hasLocalName
import moe.rukamori.archivetune.lyrics.parsing.ttml.hasSupplementaryRole
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.StringWriter
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

data class AiLyricsSegment(
    val id: Int,
    val text: String,
)

sealed interface AiLyricsDocument {
    val formatName: String
    val segments: List<AiLyricsSegment>

    fun rebuild(
        translations: Map<Int, String>,
        targetLanguage: String? = null,
    ): String
}

object AiLyricsDocumentParser {
    fun parse(rawLyrics: String): AiLyricsDocument =
        if (LrcParser.isTtml(rawLyrics)) {
            parseTtml(rawLyrics).getOrElse { parseLineBased(rawLyrics, formatName = "TTML fallback") }
        } else {
            parseLineBased(
                rawLyrics = rawLyrics,
                formatName = if (rawLyrics.lineSequence().any { SyncedLineRegex.containsMatchIn(it) }) "synced LRC" else "plain text",
            )
        }

    private fun parseLineBased(
        rawLyrics: String,
        formatName: String,
    ): AiLyricsDocument {
        val lines = rawLyrics.split('\n')
        val templates = ArrayList<LineTemplate>(lines.size)
        val segments = ArrayList<AiLyricsSegment>()
        val seenSyncedLineKeys = HashSet<String>()
        lines.forEach { line ->
            val syncedMatch = SyncedLineRegex.matchEntire(line)
            if (syncedMatch != null) {
                val syncedLineKey = syncedMatch.groupValues[1].filterNot { it.isWhitespace() }
                if (!seenSyncedLineKeys.add(syncedLineKey)) return@forEach

                val cleanedContent = LrcParser.cleanInlineWordTimingText(syncedMatch.groupValues[3])
                val segmentId =
                    if (cleanedContent.isBlank()) {
                        null
                    } else {
                        segments.size.also { segments.add(AiLyricsSegment(it, cleanedContent)) }
                    }
                templates.add(
                    LineTemplate(
                        prefix = syncedMatch.groupValues[1],
                        separator = syncedMatch.groupValues[2],
                        suffix = syncedMatch.groupValues[4],
                        content = cleanedContent,
                        segmentId = segmentId,
                        original = line,
                        isSynced = true,
                    ),
                )
            } else if (LrcMetaTagRegex.matches(line)) {
                templates.add(
                    LineTemplate(
                        prefix = "",
                        separator = "",
                        suffix = "",
                        content = "",
                        segmentId = null,
                        original = line,
                        isSynced = false,
                    ),
                )
            } else if (LrcParser.isPlainTranslationLine(line)) {
                // Skip previous plain-text translation lines so re-translating replaces them cleanly.
                return@forEach
            } else {
                val plainMatch = PlainLineRegex.matchEntire(line)
                val cleanedContent = LrcParser.cleanInlineWordTimingText(plainMatch?.groupValues?.get(2).orEmpty())
                val segmentId =
                    if (cleanedContent.isBlank()) {
                        null
                    } else {
                        segments.size.also { segments.add(AiLyricsSegment(it, cleanedContent)) }
                    }
                templates.add(
                    LineTemplate(
                        prefix = plainMatch?.groupValues?.get(1).orEmpty(),
                        separator = "",
                        suffix = plainMatch?.groupValues?.get(3).orEmpty(),
                        content = cleanedContent,
                        segmentId = segmentId,
                        original = line,
                        isSynced = false,
                    ),
                )
            }
        }
        return LineBasedLyricsDocument(formatName = formatName, templates = templates, segments = segments)
    }

    private fun parseTtml(rawLyrics: String): Result<AiLyricsDocument> =
        runCatching {
            val cleanedSource = rawLyrics.removePrefix("\uFEFF").trimStart()
            val preparedXml = TtmlXmlUtils.declareMissingNamespaces(cleanedSource)
            val document = TtmlXmlUtils.parseXml(preparedXml)
            val paragraphs = ArrayList<TtmlParagraph>()
            val segments = ArrayList<AiLyricsSegment>()
            val elements = document.getElementsByTagName("*")
            for (index in 0 until elements.length) {
                val element = elements.item(index) as? Element ?: continue
                if (!element.hasLocalName("p")) continue
                val text = extractPrimaryParagraphText(element)
                if (text.isBlank()) continue
                val segmentId = segments.size
                val existingKey = (readAttributeBySuffix(element, "key") ?: readAttributeBySuffix(element, "id"))
                    ?.removePrefix("#")
                    ?.takeIf { it.isNotBlank() }
                val lineKey =
                    existingKey
                        ?: "archivetune-translation-$segmentId".also { key -> element.setAttribute("key", key) }
                segments.add(AiLyricsSegment(segmentId, text))
                paragraphs.add(
                    TtmlParagraph(
                        element = element,
                        segmentId = segmentId,
                        key = lineKey,
                        originalText = text,
                    ),
                )
            }
            require(segments.isNotEmpty()) { "TTML has no translatable text" }
            TtmlLyricsDocument(
                document = document,
                originalHadDeclaration = cleanedSource.startsWith("<?xml", ignoreCase = true),
                paragraphs = paragraphs,
                segments = segments,
            )
        }

    private fun extractPrimaryParagraphText(paragraph: Element): String {
        val builder = StringBuilder()
        appendPrimaryText(paragraph, builder)
        return builder.toString().replace(WhitespaceRegex, " ").trim()
    }

    private fun appendPrimaryText(
        node: Node,
        out: StringBuilder,
    ) {
        val children = node.childNodes
        for (index in 0 until children.length) {
            val child = children.item(index) ?: continue
            when (child.nodeType) {
                Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> out.append(child.nodeValue.orEmpty())
                Node.ELEMENT_NODE -> {
                    val element = child as Element
                    if (element.hasSupplementaryRole()) continue
                    appendPrimaryText(element, out)
                }
            }
        }
    }

    private fun readAttributeBySuffix(
        element: Element,
        suffix: String,
    ): String? {
        val directValue = element.getAttribute(suffix).takeIf { it.isNotBlank() }
        if (directValue != null) return directValue

        val attrs = element.attributes ?: return null
        for (i in 0 until attrs.length) {
            val node = attrs.item(i) ?: continue
            val name = node.nodeName ?: continue
            if (name.equals(suffix, ignoreCase = true) || name.endsWith(":$suffix", ignoreCase = true)) {
                val value = node.nodeValue?.trim()
                if (!value.isNullOrEmpty()) return value
            }
        }
        return null
    }

    private val SyncedLineRegex =
        Regex("""^(\s*(?:\[\d{1,3}:\d{2}(?:[.:]\d{2,3})?]|\[\d{1,8},\d{1,8}])+(?:\s*(?:\[\d{1,3}:\d{2}(?:[.:]\d{2,3})?]|\[\d{1,8},\d{1,8}]))*)(\s*)(.*?)(\s*)$""")
    private val LrcMetaTagRegex = Regex("""^\s*\[[A-Za-z]+:[^\]]*]\s*$""")
    private val PlainLineRegex = Regex("""^(\s*)(.*?)(\s*)$""")
    private val WhitespaceRegex = Regex("\\s+")
}

private data class LineTemplate(
    val prefix: String,
    val separator: String,
    val suffix: String,
    val content: String,
    val segmentId: Int?,
    val original: String,
    val isSynced: Boolean,
)

private data class LineBasedLyricsDocument(
    override val formatName: String,
    private val templates: List<LineTemplate>,
    override val segments: List<AiLyricsSegment>,
) : AiLyricsDocument {
    override fun rebuild(
        translations: Map<Int, String>,
        targetLanguage: String?,
    ): String =
        templates.joinToString("\n") { template ->
            val id = template.segmentId ?: return@joinToString template.original
            val translated = translations[id]?.trim().orEmpty()
            if (translated.isBlank() || translated.equals(template.content, ignoreCase = true)) {
                template.original
            } else if (template.isSynced) {
                val translatedLine = "${template.prefix}${template.separator}$translated${template.suffix}"
                "${template.original}\n$translatedLine"
            } else {
                val translatedLine = "${template.prefix}${LrcParser.PLAIN_TRANSLATION_PREFIX}$translated${template.suffix}"
                "${template.original}\n$translatedLine"
            }
        }
}

private data class TtmlParagraph(
    val element: Element,
    val segmentId: Int,
    val key: String,
    val originalText: String,
)

private data class TtmlLyricsDocument(
    private val document: Document,
    private val originalHadDeclaration: Boolean,
    private val paragraphs: List<TtmlParagraph>,
    override val segments: List<AiLyricsSegment>,
) : AiLyricsDocument {
    override val formatName: String = "TTML"

    override fun rebuild(
        translations: Map<Int, String>,
        targetLanguage: String?,
    ): String {
        removeExistingTranslationElements(document.documentElement)

        val translatedParagraphs =
            paragraphs.mapNotNull { paragraph ->
                val translated =
                    translations[paragraph.segmentId]
                        ?.trim()
                        ?.takeIf {
                            it.isNotBlank() &&
                                !it.equals(paragraph.originalText, ignoreCase = true)
                        }
                        ?: return@mapNotNull null
                paragraph to translated
            }

        if (translatedParagraphs.isNotEmpty()) {
            val metadata = findOrCreateMetadataElement(document, document.documentElement)
            val resolvedLang = targetLanguage
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { raw -> runCatching { LyricsTranslator.resolveTargetLanguageCode(raw) }.getOrElse { raw } }
            val translationElement =
                document.createElement("translation").apply {
                    setAttribute("data-archivetune", "translation")
                    if (!resolvedLang.isNullOrBlank()) {
                        setAttribute("xml:lang", resolvedLang)
                    }
                }

            translatedParagraphs.forEach { (paragraph, translated) ->
                val textElement =
                    document.createElement("text").apply {
                        setAttribute("for", paragraph.key)
                        appendChild(document.createTextNode(translated))
                    }
                translationElement.appendChild(textElement)
            }

            if (metadata.firstChild != null) {
                metadata.insertBefore(translationElement, metadata.firstChild)
            } else {
                metadata.appendChild(translationElement)
            }
        }
        return transform(document, originalHadDeclaration)
    }

    private fun removeExistingTranslationElements(root: Element) {
        val elements = root.getElementsByTagName("*")
        val removableElements = ArrayList<Element>()
        for (index in 0 until elements.length) {
            val element = elements.item(index) as? Element ?: continue
            val isHeadTranslation = element.hasLocalName("translation")
            val isInlineTranslation =
                element.hasLocalName("span") &&
                    element.attribute("role")?.equals("x-translation", ignoreCase = true) == true
            if (isHeadTranslation || isInlineTranslation) {
                removableElements.add(element)
            }
        }
        removableElements.forEach { element ->
            element.parentNode?.removeChild(element)
        }
    }

    private fun findOrCreateMetadataElement(
        document: Document,
        root: Element,
    ): Element {
        val elements = root.getElementsByTagName("*")
        for (index in 0 until elements.length) {
            val element = elements.item(index) as? Element ?: continue
            if (element.hasLocalName("metadata")) return element
        }

        val metadata = document.createElement("metadata")
        val head = findOrCreateHeadElement(document, root)
        head.appendChild(metadata)
        return metadata
    }

    private fun findOrCreateHeadElement(
        document: Document,
        root: Element,
    ): Element {
        val elements = root.getElementsByTagName("*")
        for (index in 0 until elements.length) {
            val element = elements.item(index) as? Element ?: continue
            if (element.hasLocalName("head")) return element
        }

        val head = document.createElement("head")
        root.insertBefore(head, root.firstChild)
        return head
    }

    private fun transform(
        document: Document,
        includeDeclaration: Boolean,
    ): String {
        val transformer =
            TransformerFactory.newInstance().newTransformer().apply {
                setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, if (includeDeclaration) "no" else "yes")
                setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            }
        val writer = StringWriter()
        transformer.transform(DOMSource(document), StreamResult(writer))
        return writer.toString()
    }
}
