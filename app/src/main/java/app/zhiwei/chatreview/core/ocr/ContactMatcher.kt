package app.zhiwei.chatreview.core.ocr

import app.zhiwei.chatreview.core.model.ContactProfile

enum class ContactMatchStrength {
    STRONG,
    WEAK,
    NONE,
}

data class ContactMatchSuggestion(
    val detectedTitle: String?,
    val isLikelyGroupChat: Boolean,
    val strength: ContactMatchStrength,
    val matchedContact: ContactProfile?,
)

/**
 * Three-tier contact matching:
 * - STRONG: exact match on displayName or aliases (auto-highlighted, requires 1-tap user confirmation)
 * - WEAK: normalized match (strips spaces/punct/common prefixes like "A-") or edit distance <= 1
 * - NONE: prefill new contact name if valid title exists; group chats never auto-match individuals
 */
object ContactMatcher {

    private val PREFIX_STRIP = Regex("^(?i)(a[-_\\s]+|aa[-_\\s]+|\\*+)")
    private val NON_ALNUM_CJK = Regex("[^\\p{IsHan}a-z0-9]")

    fun match(
        detectedTitle: String?,
        isLikelyGroupChat: Boolean,
        contacts: List<ContactProfile>,
    ): ContactMatchSuggestion {
        val title = detectedTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: return ContactMatchSuggestion(null, isLikelyGroupChat, ContactMatchStrength.NONE, null)

        // Group chats never auto-match personal contacts
        if (isLikelyGroupChat) {
            return ContactMatchSuggestion(title, true, ContactMatchStrength.NONE, null)
        }

        val personalContacts = contacts.filter { !it.isGroupChat }

        // 1. Strong match: exact displayName or alias (case-insensitive)
        val strong = personalContacts.firstOrNull { profile ->
            profile.displayName.equals(title, ignoreCase = true) ||
                profile.aliases.any { it.equals(title, ignoreCase = true) }
        }
        if (strong != null) {
            return ContactMatchSuggestion(title, false, ContactMatchStrength.STRONG, strong)
        }

        // 2. Weak match: normalized equality or edit distance <= 1 (for names length >= 2)
        val normTitle = normalize(title)
        if (normTitle.isNotEmpty()) {
            val normMatch = personalContacts.firstOrNull { profile ->
                normalize(profile.displayName) == normTitle ||
                    profile.aliases.any { normalize(it) == normTitle }
            }
            if (normMatch != null) {
                return ContactMatchSuggestion(title, false, ContactMatchStrength.WEAK, normMatch)
            }

            if (normTitle.length >= 2) {
                val fuzzy = personalContacts.firstOrNull { profile ->
                    val candidates = listOf(profile.displayName) + profile.aliases
                    candidates.any { cand ->
                        val nc = normalize(cand)
                        nc.length >= 2 && levenshtein(normTitle, nc) <= 1
                    }
                }
                if (fuzzy != null) {
                    return ContactMatchSuggestion(title, false, ContactMatchStrength.WEAK, fuzzy)
                }
            }
        }

        return ContactMatchSuggestion(title, false, ContactMatchStrength.NONE, null)
    }

    internal fun normalize(raw: String): String =
        raw.trim()
            .replace(PREFIX_STRIP, "")
            .lowercase()
            .replace(NON_ALNUM_CJK, "")

    internal fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    prev[j] + 1,
                    curr[j - 1] + 1,
                    prev[j - 1] + cost,
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
