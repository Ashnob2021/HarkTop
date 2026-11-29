package com.hark.netdoctor

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.InetAddress

enum class Status { RUNNING, OK, WARN, FAIL, INFO }

data class Step(val id: String, val title: String, val status: Status, val detail: String)

data class Options(val cfScan: Boolean, val format: OutputFormat)

data class Report(val config: ProxyConfig, val fixes: Fixes, val json: String, val verdict: String, val healthy: Boolean)

/**
 * Walks the connection the way a client would — internet, DNS, DoH, TCP, TLS/SNI — and at each
 * failure tries the remedies in turn, keeping the first one that works.
 */
class Diagnoser(private val opts: Options, private val emit: (Step) -> Unit) {

    private fun ms(v: Long) = "${v}ms"

    suspend fun run(link: String): Report = withContext(Dispatchers.IO) {
        // 1. Parse
        emit(Step("parse", "خواندن کانفیگ", Status.RUNNING, ""))
        val c = try { ConfigParser.parse(link) } catch (e: Exception) {
            emit(Step("parse", "خواندن کانفیگ", Status.FAIL, e.message ?: "لینک نامعتبر"))
            throw e
        }
        emit(Step("parse", "خواندن کانفیگ", Status.OK,
            "${c.protocol.uppercase()} · ${c.host}:${c.port} · ${c.network} · ${c.security}" +
                (if (c.usesTls) " · SNI: ${c.sni}" else "")))

        // 2. Internet baseline
        emit(Step("net", "اتصال پایه اینترنت", Status.RUNNING, ""))
        val base = listOf("1.1.1.1" to 443, "8.8.8.8" to 443, "9.9.9.9" to 443, "185.222.222.222" to 443)
            .map { (ip, p) -> async { ip to Probes.tcp(ip, p, 2500) } }.awaitAll()
        val baseOk = base.filter { it.second.ok }
        if (baseOk.isEmpty()) {
            emit(Step("net", "اتصال پایه اینترنت", Status.FAIL,
                "به هیچ مقصد خارجی وصل نشد. اینترنت گوشی قطع است یا اینترنت بین‌الملل بسته است. وای‌فای/داده را عوض کن و دوباره امتحان کن."))
            return@withContext Report(c, Fixes(), XrayBuilder.build(c, Fixes(), opts.format), "اینترنت بین‌الملل در دسترس نیست.", false)
        }
        emit(Step("net", "اتصال پایه اینترنت", Status.OK,
            "${baseOk.size} از ${base.size} مقصد در دسترس · کمترین تأخیر ${ms(baseOk.minOf { it.second.ms })}"))

        // 3. System DNS
        val isIpHost = ConfigParser.isIp(c.host)
        var sysIps = emptyList<String>()
        var dnsPoisoned = false
        if (!isIpHost) {
            emit(Step("sysdns", "DNS سیستم", Status.RUNNING, ""))
            try {
                sysIps = InetAddress.getAllByName(c.host).mapNotNull { it.hostAddress }.filter { !it.contains(':') }
                val bogus = sysIps.filter { DohResolver.isBogus(it) }
                if (bogus.isNotEmpty()) {
                    dnsPoisoned = true
                    emit(Step("sysdns", "DNS سیستم", Status.FAIL,
                        "پاسخ جعلی: ${bogus.joinToString()} — دامنه در DNS فیلتر شده. با DoH حلش می‌کنم."))
                    sysIps = sysIps - bogus.toSet()
                } else {
                    emit(Step("sysdns", "DNS سیستم", Status.OK, sysIps.joinToString()))
                }
            } catch (e: Exception) {
                dnsPoisoned = true
                emit(Step("sysdns", "DNS سیستم", Status.FAIL, "دامنه پیدا نشد (${Probes.classify(e).first}). با DoH حلش می‌کنم."))
            }
        }

        // 4. DoH sweep
        val queryName = if (isIpHost) "www.google.com" else c.host
        emit(Step("doh", "تست ${DohResolver.SERVERS.size} سرور DoH", Status.RUNNING, "در حال پرس‌وجوی همزمان از همه..."))
        val doh = DohResolver.sweep(queryName)
        val good = doh.filter { it.ok && it.ips.isNotEmpty() && it.ips.none { ip -> DohResolver.isBogus(ip) } }
            .sortedBy { it.ms }
        val dohIps = good.flatMap { it.ips }.groupingBy { it }.eachCount().entries
            .sortedByDescending { it.value }.map { it.key }
        if (good.isEmpty()) {
            emit(Step("doh", "تست ${DohResolver.SERVERS.size} سرور DoH", Status.FAIL,
                "هیچ DoH جواب نداد. احتمالاً DoH هم بسته است؛ از IP مستقیم سرور استفاده کن."))
        } else {
            val top = good.take(4).joinToString("\n") { "• ${it.server.name} — ${ms(it.ms)}" }
            emit(Step("doh", "تست ${DohResolver.SERVERS.size} سرور DoH", Status.OK,
                "${good.size} از ${doh.size} جواب دادند. سریع‌ترین‌ها:\n$top" +
                    (if (!isIpHost) "\nIP واقعی: ${dohIps.take(4).joinToString()}" else "")))
        }

        // 4b. Anti-poisoning check: a resolver that lies about x.com would send every app to a dead IP.
        var trustedDoh = good.map { it.server }
        if (good.isNotEmpty()) {
            emit(Step("dohcheck", "اعتبارسنجی DoH (ضد مسمومیت)", Status.RUNNING, "مقایسه‌ی جواب x.com و youtube با مرجع..."))
            val (valid, notes) = DohResolver.validate(good.take(8).map { it.server })
            trustedDoh = valid
            if (valid.isEmpty()) {
                emit(Step("dohcheck", "اعتبارسنجی DoH (ضد مسمومیت)", Status.WARN,
                    (notes + "هیچ DoH سالمی رد نشد؛ Cloudflare از داخل تونل استفاده می‌شود.").joinToString("\n")))
            } else {
                emit(Step("dohcheck", "اعتبارسنجی DoH (ضد مسمومیت)", if (notes.isEmpty()) Status.OK else Status.WARN,
                    (listOf("سالم: " + valid.take(3).joinToString { it.name }) + notes).joinToString("\n")))
            }
        }

        // 5. Candidate IPs
        val candidates: List<String> = if (isIpHost) listOf(c.host)
        else (sysIps + dohIps).distinct().take(6)
        if (candidates.isEmpty()) {
            emit(Step("tcp", "اتصال TCP به سرور", Status.FAIL, "هیچ IP معتبری برای ${c.host} پیدا نشد. دامنه یا سرور از کار افتاده است."))
            val fx = Fixes(doh = trustedDoh.take(3))
            return@withContext Report(c, fx, XrayBuilder.build(c, fx, opts.format), "دامنه‌ی سرور به هیچ IP معتبری نمی‌رسد.", false)
        }

        // 6. TCP to each candidate
        emit(Step("tcp", "اتصال TCP به ${candidates.size} IP روی پورت ${c.port}", Status.RUNNING, ""))
        val tcp = candidates.map { ip -> async { ip to Probes.tcp(ip, c.port) } }.awaitAll()
        val tcpOk = tcp.filter { it.second.ok }.sortedBy { it.second.ms }
        var bestIp: String? = tcpOk.firstOrNull()?.first
        val isCf = candidates.any { Probes.isCloudflare(it) }
        if (tcpOk.isEmpty()) {
            val first = tcp.first()
            val alt = Probes.tcp(first.first, if (c.port == 443) 80 else 443, 2500)
            val why = if (alt.ok) "IP باز است ولی پورت ${c.port} بسته شده (فیلتر پورت). باید روی سرور پورت دیگری مثل 443 یا 2053 تعریف شود."
            else "IP سرور (${first.first}) کامل مسدود است: ${Probes.kindFa(first.second.kind)}."
            emit(Step("tcp", "اتصال TCP به سرور", Status.FAIL, why))
        } else {
            emit(Step("tcp", "اتصال TCP به سرور", Status.OK,
                tcpOk.take(3).joinToString("\n") { "• ${it.first} — ${ms(it.second.ms)}" } +
                    (if (isCf) "\n(پشت Cloudflare است)" else "")))
        }

        // 7. TLS / SNI
        var chosenFrag: FragPlan? = null
        var sniOffset = -1
        var tlsOk = !c.usesTls
        if (c.usesTls && bestIp != null) {
            emit(Step("tls", "دست‌دادن TLS با SNI ${c.sni}", Status.RUNNING, ""))
            val direct = Probes.tls(bestIp, c.port, c.sni)
            sniOffset = direct.sniOffset
            if (direct.result.ok) {
                tlsOk = true
                emit(Step("tls", "دست‌دادن TLS با SNI ${c.sni}", Status.OK,
                    "${ms(direct.result.ms)} · ${direct.result.detail}\nنیازی به فرگمنت نیست."))
            } else if (direct.result.kind == "alert") {
                tlsOk = true
                emit(Step("tls", "دست‌دادن TLS با SNI ${c.sni}", Status.WARN,
                    "سرور پاسخ داد ولی هشدار TLS فرستاد (${direct.result.message}). مسیر باز است؛ اگر وصل نشد، SNI یا تنظیمات Reality/TLS سمت سرور را چک کن."))
            } else {
                emit(Step("tls", "دست‌دادن TLS با SNI ${c.sni}", Status.FAIL,
                    "${Probes.kindFa(direct.result.kind)} — نشانه‌ی دخالت DPI. بررسی SNI و فرگمنت..."))

                // 7b. Is it the SNI? Same SNI vs a control SNI on a neutral server.
                emit(Step("sni", "آزمون فیلتر SNI", Status.RUNNING, ""))
                val neutral = "1.1.1.1"
                val withSni = Probes.tls(neutral, 443, c.sni, timeoutMs = 4000).result
                val control = Probes.tls(neutral, 443, "one.one.one.one", timeoutMs = 4000).result
                when {
                    control.serverAnswered && !withSni.serverAnswered ->
                        emit(Step("sni", "آزمون فیلتر SNI", Status.FAIL, "SNI «${c.sni}» فیلتر است (روی سرور بی‌طرف هم قطع شد). فرگمنت را امتحان می‌کنم."))
                    control.serverAnswered && withSni.serverAnswered ->
                        emit(Step("sni", "آزمون فیلتر SNI", Status.INFO, "خود SNI فیلتر نیست؛ مشکل از IP یا ترکیب IP+SNI است. فرگمنت را امتحان می‌کنم."))
                    else ->
                        emit(Step("sni", "آزمون فیلتر SNI", Status.WARN, "TLS به سرور مرجع هم بسته است؛ احتمالاً فیلترینگ گسترده TLS. فرگمنت را امتحان می‌کنم."))
                }

                // 7c. Fragmentation plans
                emit(Step("frag", "آزمون ${FragPlan.PLANS.size} روش فرگمنت ClientHello", Status.RUNNING, ""))
                val log = StringBuilder()
                for (plan in FragPlan.PLANS) {
                    val r = Probes.tls(bestIp, c.port, c.sni, plan)
                    log.append(if (r.result.ok) "✓ " else "✗ ").append(plan.label)
                        .append(if (r.result.ok) " — ${ms(r.result.ms)}" else " — ${Probes.kindFa(r.result.kind)}").append('\n')
                    emit(Step("frag", "آزمون ${FragPlan.PLANS.size} روش فرگمنت ClientHello", Status.RUNNING, log.toString().trim()))
                    if (r.result.ok) { chosenFrag = plan; if (r.sniOffset > 0) sniOffset = r.sniOffset; break }
                }
                if (chosenFrag != null) {
                    tlsOk = true
                    emit(Step("frag", "آزمون ${FragPlan.PLANS.size} روش فرگمنت ClientHello", Status.OK,
                        log.toString().trim() + "\nروش «${chosenFrag.label}» کار کرد و در کانفیگ اعمال شد."))
                } else {
                    emit(Step("frag", "آزمون ${FragPlan.PLANS.size} روش فرگمنت ClientHello", Status.FAIL,
                        log.toString().trim() + "\nهیچ روش فرگمنتی رد نشد."))
                }
            }
        }

        // 8. Clean Cloudflare IP scan
        var cleanIp: String? = null
        val cdnStyle = c.network in setOf("ws", "grpc", "httpupgrade", "xhttp", "splithttp") && c.security == "tls"
        if (opts.cfScan || (isCf && cdnStyle && (!tlsOk || bestIp == null))) {
            if (!cdnStyle && !isCf) {
                emit(Step("cf", "اسکن IP تمیز Cloudflare", Status.INFO, "این کانفیگ پشت CDN نیست (${c.network}/${c.security})؛ اسکن IP تمیز کمکی نمی‌کند."))
            } else {
                val sample = Probes.randomCfIps(80)
                emit(Step("cf", "اسکن IP تمیز Cloudflare", Status.RUNNING, "تست ${sample.size} IP تصادفی از رنج‌های Cloudflare..."))
                val sem = Semaphore(16)
                val frag = chosenFrag
                val res = coroutineScope {
                    sample.map { ip ->
                        async { sem.withPermit { ip to Probes.tls(ip, c.port, c.sni, frag, 3500).result } }
                    }.awaitAll()
                }
                val clean = res.filter { it.second.ok }.sortedBy { it.second.ms }
                if (clean.isNotEmpty()) {
                    cleanIp = clean.first().first
                    bestIp = cleanIp
                    tlsOk = true
                    emit(Step("cf", "اسکن IP تمیز Cloudflare", Status.OK,
                        "${clean.size} IP تمیز پیدا شد. بهترین‌ها:\n" +
                            clean.take(5).joinToString("\n") { "• ${it.first} — ${ms(it.second.ms)}" } +
                            "\n$cleanIp در کانفیگ گذاشته شد."))
                } else {
                    emit(Step("cf", "اسکن IP تمیز Cloudflare", Status.FAIL, "از ${sample.size} IP هیچ‌کدام با SNI «${c.sni}» دست نداد."))
                }
            }
        }

        // 9. Build
        val fx = Fixes(
            serverIp = if (!isIpHost) bestIp?.takeIf { cleanIp == null } else null,
            cleanIp = cleanIp,
            frag = chosenFrag,
            sniOffset = sniOffset,
            doh = trustedDoh.take(3)
        )
        val applied = mutableListOf<String>()
        if (!isIpHost && fx.cleanIp == null) applied += "دامنه‌ی سرور حفظ شد و از طریق DoH حل می‌شود${if (dnsPoisoned) " (DNS اپراتور جعلی بود)" else ""}"
        if (fx.doh.isNotEmpty()) applied += "DNS روی ${fx.doh.joinToString(" و ") { it.name }} تنظیم شد"
        if (fx.frag != null) applied += "فرگمنت: ${fx.frag.label}"
        if (fx.cleanIp != null) applied += "IP تمیز: ${fx.cleanIp}"
        val healthy = bestIp != null && tlsOk
        emit(Step("build", "ساخت کانفیگ نهایی", if (healthy) Status.OK else Status.WARN,
            (if (applied.isEmpty()) "مسیر سالم بود؛ کانفیگ استاندارد ساخته شد." else applied.joinToString("\n") { "• $it" })))

        val verdict = when {
            healthy && applied.size <= 1 && chosenFrag == null && !dnsPoisoned -> "مسیر سالم است. کانفیگ آماده‌ی اتصال است."
            healthy -> "مشکل پیدا و برطرف شد. کانفیگ اصلاح‌شده آماده است."
            else -> "همه‌ی راه‌ها امتحان شد ولی مسیر باز نشد. جزئیات هر مرحله را ببین؛ احتمالاً سرور یا IP آن باید عوض شود."
        }
        Report(c, fx, XrayBuilder.build(c, fx, opts.format), verdict, healthy)
    }
}
