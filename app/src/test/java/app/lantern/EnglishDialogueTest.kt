package app.lantern

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EnglishDialogueTest {
    private val table = listOf(File("generated/assets/study"), File("../generated/assets/study"))
        .first { it.isDirectory }.resolve("dialogue.tsv")
    private val dialogue = Dialogue(table.readLines())

    @Test fun safeBoundariesPreserveNamesNumbersAndQuestionMarks() {
        val source = "Dr. A. Lee paid 2.50 at the U.S. branch. Are you okay? I'm fine, thanks!"
        val turns = dialogue.turns(source)
        assertEquals(listOf("Dr. A. Lee paid 2.50 at the U.S. branch.", "Are you okay?", "I'm fine, thanks!"), turns)
        assertEquals(source, turns.joinToString(" "))
        assertEquals("我很好，谢谢！", turns.map { dialogue.lookup(it) }.last())
        val hesitation = "I... I saw Mr. Lin."
        assertEquals(listOf(hesitation), dialogue.turns(hesitation))
    }

    @Test fun permissionTransportAndOffersDoNotShareTheSameReply() {
        dialogue.lookup("Would you mind if I sat here?")
        assertEquals("不介意。", dialogue.lookup("No."))
        dialogue.lookup("Need a lift home?")
        assertEquals("不用了，谢谢。", dialogue.lookup("No."))
        dialogue.lookup("Do you need a ride?")
        assertEquals("好啊，麻烦你了。", dialogue.lookup("Yes, please."))
        dialogue.lookup("Want some water?")
        assertEquals("好啊。", dialogue.lookup("Yeah."))
        dialogue.lookup("Do you want a fight?")
        assertNull(dialogue.lookup("I'm good."))
    }

    @Test fun uncertainRepliesRequireTheImmediatelyPrecedingCue() {
        dialogue.lookup("Shall we go for a walk?")
        assertEquals("我也参加。", dialogue.lookup("I'm down."))
        assertNull(dialogue.lookup("I'm down."))
        dialogue.lookup("Wanna come along?", 0)
        assertNull(dialogue.lookup("I'm in.", 11_000_000_000L))
        dialogue.lookup("The flight was cancelled.")
        dialogue.reset()
        assertNull(dialogue.lookup("Great!"))
        dialogue.lookup("The train wasn't cancelled.")
        assertNull(dialogue.lookup("Oh, great."))
        dialogue.lookup("We missed the last train.")
        assertEquals("这下可好了！", dialogue.lookup("Oh, great."))
    }

    @Test fun literalUsesStayAvailableAlongsideIdioms() {
        assertNull(dialogue.lookup("A piece of cake."))
        dialogue.lookup("Was the test difficult?")
        assertEquals("这太简单了！", dialogue.lookup("A piece of cake."))
        dialogue.lookup("What are you eating?")
        assertEquals("这是一块蛋糕。", dialogue.lookup("A piece of cake."))
        dialogue.lookup("What's the price?")
        assertNull(dialogue.lookup("I don't buy it."))
        assertEquals("我不信。", dialogue.lookup("I don't buy it."))
        dialogue.lookup("The audition starts soon.")
        assertEquals("祝你演出顺利！", dialogue.lookup("Break a leg!"))
        assertNull(dialogue.lookup("Break a leg!"))
    }

    @Test fun pairedRepliesAndNamesRequireCompleteReadableTurns() {
        assertEquals("你好，你好吗？", dialogue.lookup("Hello, how are you?"))
        assertEquals("对不起，我快迟到了！", dialogue.lookup("Sorry, I'm running late!"))
        assertEquals("汤姆，能麻烦你帮我处理这件事吗？", dialogue.lookup("Tom, could you please lend me a hand with this?"))
        assertEquals("你能在这儿帮我们一下吗？", dialogue.lookup("Will you give us a hand here?"))
        assertEquals("你好吗？我很好。", dialogue.lookup("How are you, I'm good."))
        assertNull(dialogue.lookup("Can you give me a hand grenade?"))
        assertNull(dialogue.lookup("She said, it's up to you."))
        assertNull(dialogue.lookup("Tom, I'm running late?"))
        assertNull(dialogue.lookup("Sorry, I'm running late because of the rain."))
        assertNull(dialogue.lookup("Yes, but not now."))
    }

    @Test fun negativeTurnsAndHesitationKeepTheirMeaning() {
        assertEquals("我不是不在乎。", dialogue.lookup("It's not that I don't care."))
        assertEquals("我完全同意。", dialogue.lookup("I couldn't agree more."))
        assertEquals("我们现在就走吧，好吗？", dialogue.lookup("Why don't we leave now?"))
        assertEquals("他……", dialogue.lookup("He ..."))
        assertNull(dialogue.lookup("He... really?"))
        assertNull(dialogue.lookup("It isn't a piece of cake."))
    }
}
