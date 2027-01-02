package app.lantern

import java.text.Normalizer

/** Recognise explicit forms of address without romanising every possible surname in prose. */
internal class MandarinNames(
    private val reading: (String) -> String,
    private val translate: (String) -> String
) {
    private val titles = mapOf(
        "律师" to "Attorney", "法官" to "Judge", "医生" to "Dr.", "教授" to "Professor",
        "老师" to "Teacher", "先生" to "Mr.", "女士" to "Ms.", "警官" to "Officer"
    )
    private val address = Regex("""([$SURNAMES])(${titles.keys.joinToString("|")})(.*)""")
    private val arrival = Regex("""(刚才|已经)?(?:来|到)了(吗)?""")
    private val introduction = Regex("""(我叫|他叫|她叫|这位是)([$SURNAMES])([一-鿿]{1,2})""")
    private val tone = Regex("\\p{M}+")
    private val sentenceStart = Regex("^(?:Do|Did|Can|Could|Will|Would|Have|Are|Is|Hello|Hi|Please|Thank|What|When|How|Why|Where|You)\\b")

    private fun latin(pinyin: String) = Normalizer.normalize(pinyin, Normalizer.Form.NFD)
        .replace(tone, "").replace(" ", "").lowercase().replaceFirstChar { it.uppercase() }

    private fun name(text: String): String = latin(surnameReading(text) ?: reading(text))

    fun gloss(source: String): String? {
        val text = source.trimEnd('。', '.', '！', '!', '?', '？')
        val question = source.endsWith('?') || source.endsWith('？')
        if (!question) introduction.matchEntire(text)?.let {
            val (intro, surname, given) = it.destructured
            // A title is not a given name, and 叫 can also mean asking someone to act.
            if (given in titles) {
                if (intro != "这位是") return null
                return "This is " + titles.getValue(given) + " " + name(surname) + "."
            }
            if (given.any { it in "的了去来做说们吗吧呢在" }) return null
            val lead = when (intro) {
                "我叫" -> "My name is"
                "他叫" -> "His name is"
                "她叫" -> "Her name is"
                else -> "This is"
            }
            val first = latin(reading(given))
            if (first.isNotBlank()) return "$lead ${name(surname)} $first."
        }
        val (surname, title, rest) = address.matchEntire(text)?.destructured ?: return null
        val who = "${titles.getValue(title)} ${name(surname)}"
        if (rest.isEmpty()) return who + if (question) "?" else "."
        if (rest.first() in "，, ") {
            val tail = source.substring(surname.length + title.length).trimStart('，', ',', ' ')
            if (tail.isBlank()) return null
            val english = sentenceStart.replace(translate(tail)) { it.value.lowercase() }
            return if (english.isBlank()) null else "$who, $english"
        }
        arrival.matchEntire(rest)?.let {
            val (time, particle) = it.destructured
            val just = if (time == "刚才") " just" else ""
            val already = if (time == "已经") " already" else ""
            return if (question || particle.isNotEmpty()) "Did $who$just$already arrive?"
                else "$who$just$already arrived."
        }
        return null
    }

    companion object {
        private const val SURNAMES = "白高方王黄朱林金钱马石江宋丁周吴李陈张刘赵孙杨许徐郑何任戴梁邓冯蔡陆魏严郭罗沈姚曾"
        private val direct = Regex("^(?:这位是)?([曾任])(?:教授|律师|法官|医生|老师|先生|女士|警官)(?:$|[，,。？！!? ]|来了|到了|已经|刚才)")
        fun surnameReading(han: String) = when (han) {
            "曾" -> "zēng"
            "任" -> "rén"
            else -> null
        }

        fun addressedSurname(text: String): Pair<Int, Word>? {
            val surname = direct.find(text)?.groups?.get(1) ?: return null
            val reading = surnameReading(surname.value) ?: return null
            return surname.range.first to Word(surname.value, reading, "surname")
        }
    }
}
