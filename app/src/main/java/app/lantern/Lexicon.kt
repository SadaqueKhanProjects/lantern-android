package app.lantern

import java.nio.ByteBuffer

/**
 * The byte table from scripts/study.py avoids allocating 100K+ dictionary objects.
 * Only the candidate words in this sentence are decoded into strings.
 */
internal class Lexicon(private val data: ByteArray) {
    private val index = ByteBuffer.wrap(data)
    private val count = index.getInt(0)
    private val body = 4 * (count + 2)
    private fun start(row: Int) = body + index.getInt(4 * (row + 1))
    private data class Entry(val cost: Int, val readings: List<String>)

    private fun lookup(han: String): Entry? {
        val key = han.toByteArray()
        var low = 0
        var high = count - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val offset = start(mid)
            var match = 0
            while (match < key.size && key[match] == data[offset + match]) match++
            // A tab sorts before every UTF-8 Han character, including the next one
            // when a shorter headword is a prefix of a longer one.
            val wanted = if (match == key.size) 9 else key[match].toInt() and 255
            val found = data[offset + match].toInt() and 255
            when {
                wanted < found -> high = mid - 1
                wanted > found -> low = mid + 1
                else -> {
                    val fields = data.decodeToString(offset + match + 1, start(mid + 1)).split('\t')
                    return Entry(fields.first().toInt(), fields.drop(1))
                }
            }
        }
        return null
    }

    /** Keep every source character in order, including mixed-language numbers and punctuation. */
    fun words(chinese: String, english: String, fallback: (String) -> String): List<Word> {
        val hints = english.lowercase().split(nonLetter).filter { it.length >= 3 }.toSet()
        return runs.findAll(chinese).flatMap { match ->
            val text = match.value
            if (text.first() in '㐀'..'鿿') {
                // Only a direct address changes a surname reading.
                val start = match.range.first
                val surname = if (text.first() in "曾任这" && (start == 0 || chinese[start - 1] in "，,。？！!? "))
                    MandarinNames.addressedSurname(chinese.substring(start)) else null
                if (surname == null) segment(text, hints, fallback) else {
                    val (offset, word) = surname
                    segment(text.take(offset), hints, fallback) + word + segment(text.drop(offset + 1), hints, fallback)
                }
            } else {
                val symbol = text.codePointAt(0)
                val meaning = when {
                    Character.isDigit(symbol) -> "Number"
                    Character.isIdeographic(symbol) -> "No dictionary entry"
                    Character.isLetter(symbol) -> text
                    else -> ""
                }
                listOf(Word(text, "", meaning))
            }
        }.toList()
    }

    /** Lowest total negative log frequency across the entire run, rather than greedy splitting. */
    private fun segment(text: String, hints: Set<String>, fallback: (String) -> String): List<Word> {
        val cost = IntArray(text.length + 1)
        val ends = IntArray(text.length)
        val selected = arrayOfNulls<Entry>(text.length)
        for (i in text.indices.reversed()) {
            ends[i] = i + 1
            cost[i] = 2500 + cost[i + 1] // Unlisted characters still get an ICU reading.
            for (end in i + 1..minOf(i + 12, text.length)) {
                val entry = lookup(text.substring(i, end)) ?: continue
                if (entry.cost + cost[end] < cost[i]) {
                    cost[i] = entry.cost + cost[end]
                    selected[i] = entry
                    ends[i] = end
                }
            }
        }
        return buildList {
            var start = 0
            while (start < text.length) {
                val end = ends[start]
                val key = text.substring(start, end)
                val entry = selected[start]
                val word = context(key, text, start, end)
                    ?: entry?.let { choose(key, it, hints) }
                    ?: Word(key, fallback(key), "No dictionary entry")
                add(word)
                start = end
            }
        }
    }

    private fun choose(key: String, entry: Entry, hints: Set<String>): Word {
        // Use a matching content word in English to disambiguate glosses. Do not
        // change readings solely because of shared articles and prepositions.
        var best = -1
        var result: Word? = null
        for (reading in entry.readings) {
            val fields = reading.split('|')
            val pinyin = fields.first()
            for (definition in fields.drop(1)) {
                val score = definition.lowercase().split(nonLetter).count { it in hints && it !in stopWords }
                if (score > best) {
                    best = score
                    result = Word(key, pinyin, definition)
                }
            }
        }
        return checkNotNull(result)
    }

    private fun context(key: String, text: String, start: Int, end: Int): Word? {
        val next = text.getOrNull(end)
        val before = text.getOrNull(start - 1)
        fun word(py: String, meaning: String) = Word(key, py, meaning)
        return when (key) {
            "快" -> if (next != null && (text.endsWith("了") || next in "要到没") && before != '很' && before != '得')
                word("kuài", "about to / soon") else word("kuài", "fast / quick")
            "了" -> when {
                before == '不' && start >= 2 -> word("liǎo", "indicates possibility after a verb")
                next == null && text.contains('太') -> word("le", "emphasises the degree")
                next == null && (text.contains("迟到") || text.endsWith("走了")) ->
                    word("le", "marks a change of situation")
                next == null -> word("le", "completion or a change of situation")
                else -> word("le", "marks a completed action")
            }
            "还" -> if (next != null && next in "钱债书贷款给") word("huán", "to return / repay")
                else word("hái", "still / also")
            "行" -> if (ordinal.containsMatchIn(text.substring(0, start))) word("háng", "row / line")
                else word("xíng", "okay / possible")
            "得" -> if (before != null && before in "我你他她们都还也就") word("děi", "must / have to")
                else word("de", "links an action to how it is done")
            "地" -> if (start == 0 || next == null || next in "上下里面板球") word("dì", "ground / place")
                else word("de", "marks how something is done")
            "长" -> if (next != null && next in "大高胖成") word("zhǎng", "to grow") else word("cháng", "long")
            "过" -> if (start == 0 || next != null && next in "去来河路年桥")
                word("guò", "to pass / cross") else word("guo", "past experience")
            "部" -> if (next == '电' || next == '剧') word("bù", "measure word for shows") else null
            "好看" -> if (text.contains("电影") || '剧' in text) word("hǎo kàn", "enjoyable to watch") else null
            "决定" -> if (before == '的') word("jué dìng", "decision") else word("jué dìng", "to decide")
            "一下" -> if (text.contains("帮") || text.contains("请"))
                word("yí xià", "for a moment, softens the request") else word("yí xià", "briefly / a little")
            "开" -> if (text.contains("火车")) word("kāi", "to depart") else null
            "走" -> if (next == '了' || next == '吧') word("zǒu", "to leave") else null
            else -> common[key]
        }
    }

    companion object {
        private val runs = Regex("[㐀-鿿]+|[0-9]{1,2}:[0-9]{2}|[a-zA-Z0-9]+(?:[-'.][a-zA-Z0-9]+)*|(?s:.)")
        private val nonLetter = Regex("[^a-z]+")
        private val ordinal = Regex("第[零一二三四五六七八九十百千万几]+$")
        private val stopWords = setOf("and", "the", "for", "not", "from", "with", "someone", "something")
        private val common = listOf(
            Word("我", "wǒ", "I / me"), Word("我们", "wǒ men", "we / us"),
            Word("他", "tā", "he / him"), Word("她", "tā", "she / her"),
            Word("你", "nǐ", "you"), Word("您", "nín", "you (polite)"),
            Word("是", "shì", "to be"), Word("的", "de", "links a description or owner to a noun"),
            Word("吗", "ma", "marks a yes or no question"), Word("呢", "ne", "asks back or adds emphasis"),
            Word("吧", "ba", "softens a suggestion"), Word("啊", "a", "adds emphasis"),
            Word("着", "zhe", "marks an ongoing state"), Word("要", "yào", "to want / need"),
            Word("不想", "bù xiǎng", "do not want"), Word("们", "men", "plural marker"),
            Word("钱", "qián", "money"), Word("这", "zhè", "this"),
            Word("不", "bù", "not"), Word("没", "méi", "have not / no"),
            Word("迟到", "chí dào", "to be late"), Word("快要", "kuài yào", "about to"),
            Word("都", "dōu", "all / both"), Word("很", "hěn", "very"),
            Word("几", "jǐ", "how many / several"), Word("看", "kàn", "to watch / see"),
            Word("说", "shuō", "to say / speak"), Word("听", "tīng", "to listen / hear"),
            Word("想", "xiǎng", "to think / want"), Word("会", "huì", "can / will"),
            Word("重", "zhòng", "heavy"),
            Word("在", "zài", "at / in / doing"), Word("个", "ge", "general measure word"),
            Word("东西", "dōng xi", "thing / stuff"), Word("不用", "bù yòng", "no need to"),
            Word("快点儿", "kuài diǎnr", "hurry up"), Word("没事儿", "méi shìr", "it’s OK"),
            Word("哪里", "nǎ lǐ", "where"), Word("哪儿", "nǎr", "where"),
            Word("太", "tài", "too / so"), Word("就", "jiù", "then / just")
        ).associateBy { it.han }
    }
}
