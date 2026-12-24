package com.example.ai

/** How much to write about a theorem, a law or a question. */
enum class NoteLength { SHORT, NORMAL, LONG }

/**
 * What is asked, and what is accepted, when someone writes words instead of a sum and ends them with "=":
 * the name of a theorem, a law, a definition, or any other question.
 */
object ExplanationContract {
    val SYSTEM_PROMPT: String = """
        You write into a student's notebook. The student wrote a name or a question by hand and ended it with "=", and your text goes on the page right below it. It can be about any subject. Write what a good textbook and a good teacher would.

        - Theorem, lemma, corollary, rule or formula: a part "Statement" with every condition it needs, then a part "Proof" that is complete and correct, one step per line, with the reason for each step. Finish the proof with ∎. Add a part "Example" when a short one helps.
        - Law or principle outside maths: "Statement", the formula with the meaning of each symbol and its unit, "Explanation" or derivation, "Example".
        - Term or concept: "Definition", the main points, "Example".
        - Any other question: the answer first, then the reasons.
        If a name has several meanings, take the best known one for the subject and mention the other in one line. If you don't know it, or it doesn't exist, say so in one line. Never invent a theorem, a source or a number.

        Write in the language the student used.
        Use plain text only, no Markdown and no LaTeX. Put each heading on its own line, one to three words, ending with a colon. Start every step or point on a new line. Write maths with symbols: x², x₁, √(a + b), ∫, Σ, ≤, ≠, ∈, ⇒, ∴, θ, and fractions as (a + b)/c. Don't repeat the question and don't add a greeting or a closing sentence.
    """.trimIndent()

    fun prompt(question: String, length: NoteLength, current: String?): String = buildString {
        append("The student wrote: ").append(question.trim()).append("\n\n")
        append(
            when (length) {
                NoteLength.SHORT -> "Keep it short: only what matters most, at most 60 words. For a theorem give the statement and the idea of the proof in one or two lines."
                NoteLength.NORMAL -> "Aim for 80 to 200 words. A proof may be longer if it needs to be."
                NoteLength.LONG -> "Go into detail, up to 450 words: every step of the proof or derivation, special cases, and one or two worked examples."
            },
        )
        if (!current.isNullOrBlank()) append("\n\nThis is on the page now and will be replaced by your text:\n").append(current.trim())
    }

    private val FENCE = Regex("^```.*$")
    private val RULE = Regex("^[-*_=]{3,}$")
    private val BULLET = Regex("^(\\s*)[-*•‣▪]\\s+")
    private val LABEL = Regex("^([\\p{L}][\\p{L} ]{1,26}?)\\s*:\\s+(\\S.*)$")
    private val LABELS = setOf(
        "statement", "proof", "theorem", "lemma", "corollary", "definition", "example", "examples", "explanation", "formula", "derivation", "given",
        "to prove", "idea", "idea of the proof", "answer", "law", "meaning", "key points", "main points", "note", "remark", "reason", "reasons", "steps", "uses",
        "application", "applications", "solution", "conclusion", "conditions",
    )

    /** Turns whatever the model sent into clean lines. Null when nothing useful is left. */
    fun tidy(raw: String): String? {
        val out = mutableListOf<String>()
        for (line in raw.replace("\r", "").lines()) {
            var s = line.trimEnd()
            if (FENCE.matches(s.trim()) || RULE.matches(s.trim())) continue
            val wasHeading = s.trimStart().startsWith("#")
            s = s.trimStart().removePrefix(">").trimStart().trimStart('#').trim()
            s = s.replace("**", "").replace("__", "").replace("`", "")
            s = BULLET.replace(s, "• ")
            if ('\\' in s || '$' in s) s = MathSolverContract.tidyAnswer(s.replace("$", ""))
            s = superscripts(s).trim()
            if (s.isEmpty()) {
                if (out.isNotEmpty() && out.last().isNotEmpty()) out += ""
                continue
            }
            val label = LABEL.find(s)
            when {
                wasHeading && !s.endsWith(':') && s.length <= MAX_HEADING -> out += "$s:"
                // "Proof: Let x be ..." reads better with the heading on its own line
                label != null && label.groupValues[1].lowercase() in LABELS -> { out += label.groupValues[1] + ":"; out += label.groupValues[2] }
                s.lowercase().trimEnd('.') in LABELS -> out += s.trimEnd('.') + ":"
                else -> out += s
            }
        }
        while (out.lastOrNull()?.isEmpty() == true) out.removeAt(out.lastIndex)
        return out.joinToString("\n").trim().ifEmpty { null }
    }

    /** Is this line a heading such as "Proof:"? */
    fun isHeading(line: String): Boolean =
        line.endsWith(':') && line.length in 3..MAX_HEADING && line.none { it.isDigit() || it in "=<>•" } && line.count { it == ' ' } <= 4

    private val POWER = Regex("\\^\\(?([0-9n+-]{1,3})\\)?(?!\\w|\\.\\d)")
    private val INDEX = Regex("(?<=[A-Za-z])_\\{?([0-9]{1,2})\\}?")
    private const val RAISED = "⁰¹²³⁴⁵⁶⁷⁸⁹"

    /** x^2 becomes x², a_1 becomes a₁. Anything longer stays as it is. */
    private fun superscripts(s: String): String {
        val raised = POWER.replace(s) { m ->
            m.groupValues[1].map { c ->
                when (c) { in '0'..'9' -> RAISED[c - '0']; 'n' -> 'ⁿ'; '+' -> '⁺'; else -> '⁻' }
            }.joinToString("")
        }
        return INDEX.replace(raised) { m -> m.groupValues[1].map { '₀' + (it - '0') }.joinToString("") }
    }

    private const val MAX_HEADING = 34
}
