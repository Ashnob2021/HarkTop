package com.hark.resolver.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RangesTest {

    @Test
    fun parsesCidrsAndIps() {
        assertEquals("5.200.0.0/16", Cidr.parse("5.200.14.9/16").toString())
        assertEquals("2.188.21.10/32", Cidr.parse("2.188.21.10").toString())
        assertNull(Cidr.parse("5.200.0.0/7"))
        assertNull(Cidr.parse("300.1.1.1"))
        assertNull(Cidr.parse("1.2.3"))
        assertEquals(3, Ranges.parseManual("1.1.1.0/30, 8.8.8.8\n x 9.9.9.9;").size)
    }

    @Test
    fun addressesAreOrderedAndUnique() {
        val dns = Ipv4.parse("5.200.200.200")!!
        val blocks = listOf(Cidr(dns, 32), Ranges.slash24(dns), Cidr.parse("5.200.0.0/16")!!)
        val list = Ranges.addresses(blocks).toList()
        assertEquals(dns, list.first())
        assertEquals(list.size, list.toSet().size)
        // /16 minus .0 and .255 of each /24 = 256 * 254
        assertEquals(256 * 254, list.size)
        // The /24 neighbourhood comes right after the DNS server itself.
        assertTrue(list.subList(1, 254).all { (it and 0xffffff00L) == (dns and 0xffffff00L) })
    }

    @Test
    fun nestedBlockAfterBiggerOneIsSkipped() {
        val big = Cidr.parse("10.0.0.0/23")!!
        val small = Cidr.parse("10.0.1.0/24")!!
        assertEquals(Ranges.addresses(listOf(big)).count(), Ranges.addresses(listOf(big, small)).count())
    }

    @Test
    fun unscannableAddressesAreSkipped() {
        assertEquals(0, Ranges.addresses(listOf(Cidr.parse("127.0.0.0/24")!!, Cidr.parse("224.0.0.1")!!)).count())
    }
}
