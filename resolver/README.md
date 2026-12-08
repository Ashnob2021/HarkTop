# Resolver Finder (ریزالوریاب)

Android app (module `resolver/`, package `com.hark.resolver`) that finds DNS
resolvers inside the phone's own network that actually carry a dnstt or
NoizDNS tunnel to *your* server.

A resolver only counts as working when a real tunnel client, started for that
resolver alone, gets an answer from your server's SOCKS5 proxy through the
tunnel (fast mode), and in full mode also fetches an HTTP page through it.

## How it scans

1. **Candidates** (ours): the active network's DNS servers, their /24
   neighbours, the detected operator's announced ranges or all of Iran
   (`ir_ranges.json`), and manual IPs/CIDRs.
2. **Liveness sweep**: SlipNet's basic check (an A query for a random name
   under the parent zone; any reply counts), sent from one socket at the
   chosen rate so whole ranges can be covered.
3. **DNS compatibility scan** (SlipNet's `scanResolverDnsTunnel`), score 0-6:
   NS delegation + glue, TXT, random nested subdomain, tunnel realism (a
   dnstt-shaped long base32 TXT query), EDNS max payload (512/900/1232),
   correct NXDOMAIN (no hijacking).
4. **Real tunnel test** for resolvers scoring at least 2 (SlipNet's default):
   a private noizdns/dnstt client on a free local port that uses only this
   resolver. Fast mode: SOCKS5 greeting through the tunnel (user/pass when
   set). Full mode: plus CONNECT and an HTTP HEAD. At most 10 at once.
5. **Ranking**: working tunnels first, then lowest handshake (+ HTTP) time,
   then DNS score.

## Credits and license

The scanning engine is ported from [SlipNet](https://github.com/anonvector/SlipNet)
by anonvector (AGPL-3.0). The tunnel client is SlipNet's `noizdns/mobile` Go
library (with its `dnstt` fork), vendored under `resolver/go/` and built with
gomobile in CI. Files ported from SlipNet carry the header
`Ported from SlipNet by anonvector, AGPL-3.0`.

Because of that, this module (everything under `resolver/`) is licensed under
the GNU Affero General Public License v3.0; see [LICENSE](LICENSE).

Vendored sources (unmodified):

| Path | Upstream | Commit | License |
|---|---|---|---|
| `go/noizdns` | https://github.com/anonvector/noizdns | 17ac5cf4e45c | MIT (see `go/noizdns/LICENSE`) |
| `go/dnstt` | https://github.com/anonvector/dnstt | 51bdba3948d4 | AGPL-3.0 (see `go/dnstt/COPYING`) |

`go/gomobile` pins the build (same `kcp-go` replacement as SlipNet's
`gomobile-build/go.mod`). `go/build-aar.sh` produces `libs/noizdns.aar`.
