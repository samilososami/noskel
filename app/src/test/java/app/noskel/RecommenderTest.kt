package app.noskel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RecommenderTest {
    private val models = Catalog.parse(File("src/main/assets/models.json").readText())
    private fun phone(gb: Double, bandwidth: Double = 40.0) = Device("", "", (gb * 1e9).toLong(), 200_000_000_000, 0xF8, bandwidth)

    @Test fun everyPhoneGetsSomethingThatFits() {
        for (gb in listOf(3.8, 5.6, 7.4, 11.4, 15.4, 23.5)) for (free in listOf(true, false)) for (vision in listOf(true, false)) {
            val best = Recommender.rank(models, phone(gb), Wishes(vision = vision, free = free)).first()
            assertTrue("${best.model.name} on $gb GB", best.memory <= Recommender.limit((gb * 1e9).toLong()))
            assertEquals(vision, best.mmproj != null)
        }
    }

    @Test fun moreMemoryNeverMeansAWorseModelWhenQualityComesFirst() {
        val picks = listOf(3.8, 7.4, 11.4, 23.5).map { Recommender.rank(models, phone(it), Wishes(priority = Priority.QUALITY)).first().model.scores["chat"]!! }
        assertEquals(picks.sorted(), picks)
    }

    @Test fun codeAndConversationAreDifferentJobs() {
        val code = Recommender.rank(models, phone(11.4), Wishes(uses = setOf(Use.CODE, Use.MATH), priority = Priority.QUALITY)).first()
        assertTrue(code.model.id.startsWith("qwen"))
    }

    /** A 3 GB model made a real 8 GB phone unusable. */
    @Test fun eightGigabytesNeverGetAFourBillionQwen() {
        for (w in listOf(Wishes(priority = Priority.QUALITY), Wishes(uses = Use.entries.toSet(), free = true)))
            assertTrue(Recommender.rank(models, phone(7.4), w).none { it.model.id == "qwen3.5-4b" || it.memory > 2_900_000_000 })
    }

    @Test fun aMeasuredSpeedCorrectsTheEstimate() {
        val real = Recommender.bandwidth(1_200_000_000, 2.0, 2.0, 11.0)
        assertEquals(11.0, Recommender.speed(1_200_000_000, 2.0, 2.0, real), .01)
    }

    @Test fun slowCoresAreLeftOut() {
        assertEquals(0xF8L, Device.pick(listOf(2016, 2016, 2016, 2803, 2803, 2803, 2803, 3360).map { it * 1000L }, .7))
        assertEquals(6, java.lang.Long.bitCount(Device.pick(List(6) { 3530L } + List(2) { 4320L }, .7)))
    }
}
