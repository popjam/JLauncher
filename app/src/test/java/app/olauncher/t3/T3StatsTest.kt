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

    @Test
    fun heatAndBattery() {
        val json = """
            {"machines":[
              {"name":"Jomes","online":true,"stats":{"cpuPercent":40,"disks":[],"programs":[],
                "heat":{"celsius":68.4,"level":"normal"},"battery":{"percent":77.2,"charging":true,"onBattery":false}}},
              {"name":"Mac","online":true,"stats":{"cpuPercent":90,"disks":[],"programs":[],
                "heat":{"celsius":null,"level":"hot"},"battery":{"percent":41,"charging":true,"onBattery":true}}},
              {"name":"Old","online":true,"stats":{"cpuPercent":1,"disks":[],"programs":[],"heat":{"level":"lukewarm"},"battery":{"charging":true}}}
            ]}
        """.trimIndent()
        val (pc, mac, old) = T3Stats.parse(json).map { it.stats!! }
        assertEquals(T3StatHeat(68, T3HeatLevel.NORMAL), pc.heat)
        assertEquals(T3StatBattery(77, charging = true, onBattery = false), pc.battery)
        assertEquals(T3StatHeat(null, T3HeatLevel.HOT), mac.heat)
        assertEquals(T3StatBattery(41, charging = false, onBattery = true), mac.battery)
        assertNull(old.heat)
        assertNull(old.battery)
    }

    @Test
    fun peakIsTheHighestLoadOfAnyMachine() {
        val json = """
            {"machines":[
              {"name":"Jomes","online":true,"stats":{"cpuPercent":100,"memory":{"used":${4 * gb},"total":${32 * gb}},"disks":[],"programs":[]}},
              {"name":"Mac","online":true,"stats":{"cpuPercent":10,"memory":{"used":${12 * gb},"total":${16 * gb}},"disks":[],"programs":[]}}
            ]}
        """.trimIndent()
        val machines = T3Stats.parse(json)
        assertEquals(100, T3Stats.peak(machines))
        assertEquals(75, T3Stats.peak(machines.drop(1)))
        assertNull(T3Stats.peak(T3Stats.parse("""{"machines":[{"name":"Mac","online":false}]}""")))
    }
}
