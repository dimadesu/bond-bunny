package com.dimadesu.bondbunny

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SrtlaLibModelsTest {

    @Test
    fun `transport types map to distinct virtual IPs and native network type IDs`() {
        assertEquals("10.0.1.1", SrtlaSender.getVirtualIPForNetworkType("WIFI"))
        assertEquals("10.0.2.1", SrtlaSender.getVirtualIPForNetworkType("CELLULAR"))
        assertEquals("10.0.3.1", SrtlaSender.getVirtualIPForNetworkType("ETHERNET"))
        assertNull(SrtlaSender.getVirtualIPForNetworkType("UNKNOWN"))

        assertEquals(1, SrtlaSender.getNetworkTypeId("WIFI"))
        assertEquals(2, SrtlaSender.getNetworkTypeId("CELLULAR"))
        assertEquals(3, SrtlaSender.getNetworkTypeId("ETHERNET"))
        assertEquals(0, SrtlaSender.getNetworkTypeId("UNKNOWN"))
    }

    @Test
    fun `relay virtual IP allocator assigns 254 slots, exhausts cleanly, and reuses freed slots`() {
        val usedSlots = ConcurrentHashMap.newKeySet<Int>()

        val allocated = (1..254).map { index ->
            val ip = SrtlaSender.allocateRelayVirtualIp(usedSlots)
            assertEquals("10.0.100.$index", ip)
            ip!!
        }
        assertEquals(254, allocated.toSet().size)

        // Pool exhausted at 254 relays
        assertNull(SrtlaSender.allocateRelayVirtualIp(usedSlots))

        // Non-relay IPs or invalid values do not free any slot
        SrtlaSender.freeRelayVirtualIp(usedSlots, null)
        SrtlaSender.freeRelayVirtualIp(usedSlots, "10.0.1.1")
        SrtlaSender.freeRelayVirtualIp(usedSlots, "10.0.100.notanumber")
        assertEquals(254, usedSlots.size)

        // Freeing a relay slot makes that exact slot reusable
        SrtlaSender.freeRelayVirtualIp(usedSlots, "10.0.100.42")
        assertEquals(253, usedSlots.size)
        assertEquals("10.0.100.42", SrtlaSender.allocateRelayVirtualIp(usedSlots))
        assertNull(SrtlaSender.allocateRelayVirtualIp(usedSlots))
    }

    @Test
    fun `ConnectionBitrateData formats with dot decimal separator regardless of default Locale`() {
        val originalLocale = Locale.getDefault()
        try {
            // Comma-decimal locale (e.g. German/French) must not break formatted log/debug output
            Locale.setDefault(Locale.GERMANY)

            val active = ConnectionBitrateData(
                4.256,
                "WIFI",
                "192.168.1.10",
                65,
                20,
                3,
                true,
            )
            val inactive = ConnectionBitrateData(
                0.0,
                "CELLULAR",
                "10.64.64.64",
                0,
                15,
                0,
                false,
            )

            assertEquals(
                "WIFI (192.168.1.10): 4.26 Mbps (65% load, 20 pkts window, 3 in-flight, ACTIVE)",
                active.toString(),
            )
            assertTrue(inactive.toString().endsWith("INACTIVE)"))
        } finally {
            Locale.setDefault(originalLocale)
        }
    }
}
