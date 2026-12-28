package io.github.bxiidn.andwindow.download

import android.content.Context
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class CatalogFile(val language: String, val label: String, val url: String, val size: Long, val sha256: String? = null) {
    val fileName get() = url.substringBefore('?').substringAfterLast('/')
}

@Serializable
data class CatalogEntry(
    val id: String,
    val name: String,
    val windows: Boolean,
    val publisher: String,
    val about: Map<String, String>,
    /** Official download page, for media whose links are made per visit. */
    val page: String? = null,
    val files: List<CatalogFile> = emptyList(),
) {
    fun about(locale: Locale) = about[if (locale.language in listOf("in", "id")) "in" else "en"].orEmpty()
    fun bestFile(locale: Locale) = files.firstOrNull { it.language.startsWith(locale.language + "-") } ?: files.firstOrNull()
}

@Serializable
data class Catalog(val version: Int, val entries: List<CatalogEntry>) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String) = json.decodeFromString<Catalog>(text)
        fun load(context: Context) = parse(context.assets.open("catalog.json").use { it.readBytes().decodeToString() })

        /** Only Microsoft's own hosts may hand the app a file from the in-app download page. */
        fun isMicrosoft(host: String?) = host != null && (host == "microsoft.com" || host.endsWith(".microsoft.com"))

        /** `..._en-us.iso` and `Win11_25H2_English_Arm64.iso` both name their language. */
        fun languageOf(fileName: String): String {
            Regex("""_([a-z]{2})-([a-z]{2})\.iso$""", RegexOption.IGNORE_CASE).find(fileName)?.let {
                return it.groupValues[1].lowercase() + "-" + it.groupValues[2].uppercase()
            }
            val name = fileName.lowercase().replace("_", "").replace(" ", "")
            return NAMES.firstOrNull { name.contains(it.first) }?.second ?: "en-US"
        }

        // The longer name comes first where one contains the other.
        private val NAMES = listOf(
            "englishinternational" to "en-GB", "english" to "en-US", "brazilianportuguese" to "pt-BR", "portuguese" to "pt-PT",
            "chinese(simplified)" to "zh-CN", "chinesesimplified" to "zh-CN", "chinese(traditional)" to "zh-TW", "chinesetraditional" to "zh-TW",
            "frenchcanadian" to "fr-CA", "french" to "fr-FR", "spanish(mexico)" to "es-MX", "spanish" to "es-ES", "german" to "de-DE",
            "italian" to "it-IT", "japanese" to "ja-JP", "korean" to "ko-KR", "russian" to "ru-RU", "turkish" to "tr-TR", "thai" to "th-TH",
            "polish" to "pl-PL", "arabic" to "ar-SA", "czech" to "cs-CZ", "swedish" to "sv-SE", "ukrainian" to "uk-UA", "dutch" to "nl-NL",
        )
    }
}
