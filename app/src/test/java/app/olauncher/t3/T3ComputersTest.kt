package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3ComputersTest {
    private val pc = T3Computer("pc", "Jomes", local = true, alwaysOn = true, state = T3ComputerState.WORKING, rank = 2)
    private val mac = T3Computer("mac", "Mac", state = T3ComputerState.ASLEEP, rank = 0)
    private val third = T3Computer("h1", "Kamrui", alwaysOn = true, state = T3ComputerState.RESTING, rank = 1)

    @Test
    fun readsWhatEachComputerSays() {
        val json = """
            {"worst":"h1","machines":[
              {"environmentId":"pc","name":"Jomes","online":true,"local":true,"alwaysOn":true,"state":"working","rank":2,"ageMs":4000,"stats":{"cpuPercent":40,"disks":[],"programs":[]}},
              {"environmentId":"mac","name":"Mac","online":false,"local":false,"alwaysOn":false,"state":"asleep","rank":0,"stats":null},
              {"environmentId":"h1","name":"Kamrui","online":false,"local":false,"alwaysOn":true,"state":"disconnected","rank":8,"stats":null},
              {"environmentId":"new","name":"New","online":true,"state":"melting","rank":9,"stats":null}
            ]}
        """.trimIndent()
        val machines = T3Stats.parse(json)
        val computers = T3Computers.of(machines)
        assertEquals(4000L, machines[0].ageMs)
        assertEquals(pc, computers[0])
        assertEquals(mac, computers[1])
        assertEquals(T3ComputerState.DISCONNECTED, computers[2].state)
        assertNull(computers[3].state)
        assertEquals("h1", T3Computers.worst(computers)?.id)
    }

    @Test
    fun anOlderServerHasNoWord() {
        val machines = T3Stats.parse("""{"machines":[{"environmentId":"pc","name":"Jomes","online":true,"stats":{"cpuPercent":4,"disks":[],"programs":[]}}]}""")
        assertNull(T3Computers.worst(T3Computers.of(machines)))
    }

    @Test
    fun picksTheWorstAndTheFirstOfEquals() {
        assertEquals("pc", T3Computers.worst(listOf(mac, pc, third))?.id)
        assertEquals("pc", T3Computers.worst(listOf(pc, mac.copy(state = T3ComputerState.WORKING, rank = 2)))?.id)
        assertEquals("mac", T3Computers.worst(listOf(pc, mac.copy(state = T3ComputerState.OVERHEATING, rank = 7)))?.id)
        assertNull(T3Computers.worst(emptyList()))
    }

    @Test
    fun oneComputersReadingLeavesTheOthers() {
        val busy = pc.copy(state = T3ComputerState.BUSY, rank = 3)
        assertEquals(listOf(busy, mac), T3Computers.update(listOf(pc, mac), busy))
        assertEquals(listOf(pc, mac, third), T3Computers.update(listOf(pc, mac), third))
    }

    @Test
    fun onlyAnAlwaysOnServerIsDisconnected() {
        val gone = T3Computers.withoutServer(listOf(pc, mac, third))
        assertEquals(listOf(T3ComputerState.DISCONNECTED, null, null), gone.map { it.state })
        assertEquals("pc", T3Computers.worst(gone)?.id)
        assertEquals(T3ComputerState.ASLEEP, T3Computers.withoutServer(listOf(pc.copy(alwaysOn = false)))[0].state)
    }

    @Test
    fun keptWordsSurviveARestart() {
        val all = listOf(pc, mac, third.copy(state = null, rank = -1))
        assertEquals(all, T3Computers.decode(T3Computers.encode(all)))
        assertEquals(emptyList<T3Computer>(), T3Computers.decode("nonsense"))
        assertEquals(emptyList<T3Computer>(), T3Computers.decode(null))
    }

    @Test
    fun needsTwoFailuresApartToBeSure() {
        val reach = T3Reach()
        assertFalse(reach.failed(0))
        assertFalse(reach.failed(44_000))
        assertTrue(reach.failed(45_000))
        reach.answered()
        assertFalse(reach.failed(50_000))
        assertFalse(reach.failed(50_000 + T3Reach.FORGET_MS + 1))
    }

    @Test
    fun thePhonesOwnConnectionIsntBlamedOnTheComputer() {
        assertTrue(T3Computers.canTell(needsVpn = true, internet = true, vpn = true))
        assertFalse(T3Computers.canTell(needsVpn = true, internet = true, vpn = false))
        assertFalse(T3Computers.canTell(needsVpn = false, internet = false, vpn = false))
        assertFalse(T3Computers.canTell(needsVpn = null, internet = true, vpn = true))
    }

    @Test
    fun knowsWhichAddressesNeedTailscale() {
        assertEquals(true, T3Requests.needsVpn("http://100.101.1.2:3773", false))
        assertEquals(true, T3Requests.needsVpn("https://jomes.tail1.ts.net", false))
        assertEquals(true, T3Requests.needsVpn("http://[fd7a:115c:a1e0::1]:3773", false))
        assertEquals(false, T3Requests.needsVpn("https://t3.example.com", false))
        assertNull(T3Requests.needsVpn("http://192.168.1.5:3773", false))
        assertNull(T3Requests.needsVpn("http://10.0.2.2:8787", false))
        assertEquals(false, T3Requests.needsVpn("http://10.0.2.2:8787", true))
        assertNull(T3Requests.needsVpn(null, true))
    }
}
