package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class T3StatsTest {
    private val gb = 1024.0 * 1024.0 * 1024.0

    @Test
    fun parsesOnlineAndOfflineMachines() {
        val json = """
            {"machines":[
              {"environmentId":"pc","name":"Jomes","online":true,"stats":{"cpuPercent":12,
                "memory":{"used":${14.1 * gb},"total":${31.9 * gb}},"wsl":{"used":${5.2 * gb},"total":${8.7 * gb}},
                "disks":[{"name":"C:","free":${212 * gb},"total":${476 * gb}}],
                "programs":[{"name":"Google Chrome","bytes":${3.1 * gb}},{"name":"","bytes":1}]}},
              {"environmentId":"mac","name":"Mac","online":false,"stats":null}
            ]}
        """.trimIndent()
        val machines = T3Stats.parse(json)
        assertEquals(listOf("Jomes", "Mac"), machines.map { it.name })
        val pc = machines[0].stats!!
        assertEquals(12, pc.cpuPercent)
        assertEquals("14.1", T3Stats.gb(pc.memory!!.used))
        assertEquals(32L, T3Stats.wholeGb(pc.memory!!.total))
        assertEquals(9L, T3Stats.wholeGb(pc.wsl!!.total))
        assertEquals("212", T3Stats.gb(pc.disks[0].free))
        assertEquals(listOf("Google Chrome"), pc.programs.map { it.name })
        assertNull(machines[1].stats)
    }

    @Test
    fun missingPartsAreLeftOut() {
        val stats = T3Stats.parse("""{"machines":[{"name":"Mac","online":true,"stats":{"cpuPercent":null,"memory":null,"disks":[],"programs":[]}}]}""")[0].stats!!
        assertNull(stats.cpuPercent)
        assertNull(stats.memory)
        assertNull(stats.wsl)
    }

    @Test
    fun drivesAndSmallSizes() {
        assertEquals("C", T3Stats.driveLetter("C:"))
        assertNull(T3Stats.driveLetter("Disk"))
        assertEquals("0.5", T3Stats.gb(0.5 * gb))
        assertEquals(512L, T3Stats.mb(0.5 * gb))
        assertEquals("1.4", T3Stats.tb(1434 * gb))
        assertEquals(false, T3Stats.overTb(1000 * gb))
    }
}
