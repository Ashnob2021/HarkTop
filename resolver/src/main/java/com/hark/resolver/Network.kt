package com.hark.resolver

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.hark.resolver.core.Cidr
import com.hark.resolver.core.Ipv4
import com.hark.resolver.core.RangeSet
import org.json.JSONObject
import java.net.Inet4Address

/** What the phone's current network says about itself, read without any outside connection. */
data class NetworkInfo(
    val dnsServers: List<Long>,
    val ownAddresses: List<Long>,
    val vpnActive: Boolean,
    val privateDnsActive: Boolean,
    val transport: String,
)

object Network {

    fun read(context: Context): NetworkInfo {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val net = cm.activeNetwork
        val lp = net?.let { cm.getLinkProperties(it) }
        val caps = net?.let { cm.getNetworkCapabilities(it) }
        val vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val transport = when {
            caps == null -> "—"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }
        fun v4(a: java.net.InetAddress) = (a as? Inet4Address)?.address?.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xff) }
        val dns = lp?.dnsServers.orEmpty().mapNotNull(::v4).distinct()
        val own = lp?.linkAddresses.orEmpty().mapNotNull { v4(it.address) }.distinct()
        val privateDns = if (android.os.Build.VERSION.SDK_INT >= 28) lp?.isPrivateDnsActive == true else false
        return NetworkInfo(dns, own, vpn, privateDns, transport)
    }

    fun loadRanges(context: Context): List<RangeSet> {
        val text = context.assets.open("ir_ranges.json").bufferedReader().use { it.readText() }
        val root = JSONObject(text)
        val out = ArrayList<RangeSet>()
        val ops = root.getJSONArray("operators")
        for (i in 0 until ops.length()) {
            val o = ops.getJSONObject(i)
            val arr = o.getJSONArray("cidrs")
            val asn = o.getInt("asn")
            out.add(RangeSet("as$asn", o.getString("name"), asn, List(arr.length()) { arr.getString(it) }.mapNotNull(Cidr::parse)))
        }
        val all = root.getJSONArray("country")
        out.add(RangeSet("ir", context.getString(R.string.range_country), null, List(all.length()) { all.getString(it) }.mapNotNull(Cidr::parse)))
        return out
    }

    /** The operator whose announced ranges hold the network's DNS servers or the phone's own address. */
    fun detectOperator(info: NetworkInfo, ranges: List<RangeSet>): RangeSet? {
        val ops = ranges.filter { it.asn != null }
        for (ip in info.dnsServers + info.ownAddresses) {
            ops.firstOrNull { it.contains(ip) }?.let { return it }
        }
        return null
    }

    fun isPrivate(ip: Long): Boolean {
        val a = (ip shr 24).toInt()
        val b = ((ip shr 16) and 0xff).toInt()
        return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 100 && b in 64..127)
    }

    fun describe(ip: Long) = Ipv4.format(ip)
}
