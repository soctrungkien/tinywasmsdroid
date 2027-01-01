#!/usr/bin/env python3
"""TinyWasmDroid host bridge.

The browser page cannot open raw TCP/UDP sockets and cannot drive Chrome's
DevTools protocol on its own. This small helper runs on the computer and
offers both to the page over a localhost HTTP endpoint:

  * network for Android apps: a port of Tinydroid's host/src/net.rs socket
    state machine (non-blocking TCP/UDP sockets, DNS in the background,
    in-device datagram mailboxes, Linux errno values),
  * WebView: Chrome/Edge in headless mode, spoken to through its DevTools
    protocol over a WebSocket (adapted from host/src/web.rs),
  * uploads for <input type=file> inside WebView pages.

The page talks to it with synchronous XMLHttpRequests from its Web Worker.

Run:  python tinywasm-helper.py [--port 8765] [--data DIR] [--offline]
                               [--allow-origin URL]... [--allow-any-origin]
                               [--verbose]
Check: curl http://127.0.0.1:8765/health
       curl http://127.0.0.1:8765/probe      (uses curl on this computer)
"""
import base64
import collections
import json
import os
import secrets
import select
import socket
import struct
import subprocess
import sys
import threading
import time
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

IS_WIN = os.name == "nt"
CREATE_NO_WINDOW = 0x08000000 if IS_WIN else 0
DEVNULL = subprocess.DEVNULL
HAVE_POLL = hasattr(select, "poll")

EAGAIN = 11
EINPROGRESS = 115
SELF = [127, 0, 0, 1]
SIX = [0, 0, 0, 1]
WLAN = [10, 0, 2, 16]
COMPUTER = [10, 0, 2, 2]
NAMES = [10, 0, 2, 3]
ROOM = 212992

# Windows socket errors -> Linux errno values (host/src/win/sock.rs)
WSA = {
    10035: 11, 10036: 115, 10037: 114, 10004: 4, 10009: 9, 10038: 9, 10013: 13, 10014: 14, 10022: 22,
    10024: 24, 10040: 90, 10047: 97, 10048: 98, 10049: 99, 10050: 100, 10051: 101, 10052: 102, 10053: 103,
    10054: 104, 10055: 105, 10056: 106, 10057: 107, 10058: 32, 10060: 110, 10061: 111, 10064: 113, 10065: 113,
}


# BSD/macOS socket errors -> Linux errno values (the emulator speaks Linux)
DARWIN = {
    32: 32, 35: 11, 36: 115, 37: 114, 38: 88, 39: 89, 40: 90, 41: 91, 42: 92, 43: 93, 44: 94,
    45: 95, 46: 96, 47: 97, 48: 98, 49: 99, 50: 100, 51: 101, 52: 102, 53: 103, 54: 104, 55: 105,
    56: 106, 57: 107, 58: 108, 59: 109, 60: 110, 61: 111, 64: 112, 65: 113, 66: 39, 68: 87, 69: 122,
    70: 116, 71: 66, 77: 37, 78: 38, 84: 75, 89: 125, 90: 43, 91: 42, 92: 84, 94: 74, 95: 72, 96: 61,
    97: 67, 98: 63, 99: 60, 100: 71, 101: 62,
}
DARWIN_ONLY = sys.platform == "darwin"


def wsa(e):
    return WSA.get(e, 5) if IS_WIN else (DARWIN.get(e, e) if DARWIN_ONLY else e)


def err_of(exc, udp=False):
    """Linux errno for a Python socket exception."""
    if isinstance(exc, (BlockingIOError, InterruptedError, socket.timeout)):
        return EAGAIN
    if isinstance(exc, OSError):
        if IS_WIN:
            n = getattr(exc, "winerror", None) or exc.errno or 5
            if n == 10054 and udp:
                return 11  # ICMP port unreachable on a datagram socket: not fatal
            return wsa(n)
        n = exc.errno
        if n is None:
            n = 5
        if n == 4:  # EINTR
            return EAGAIN
        if DARWIN_ONLY:
            n = DARWIN.get(n, n)
        if udp and n in (104, 111):
            return EAGAIN
        return n
    return 5


def ip4(b):
    """v4() of core/src/vfs.rs: bytes -> [a,b,c,d] or None."""
    if isinstance(b, (list, tuple)):
        return list(b) if len(b) == 4 else None
    if len(b) == 4:
        return list(b)
    if len(b) == 16:
        if all(x == 0 for x in b[:15]):
            return [0, 0, 0, b[15]]
        if all(x == 0 for x in b[:10]) and list(b[10:12]) == [255, 255]:
            return list(b[12:16])
    return None


def here(ip):
    return ip[0] == 127 or ip == [0, 0, 0, 0] or ip == SIX or ip == WLAN


def seen(ip):
    if ip == SIX:
        return bytes([0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1])
    return bytes(ip)


def back(h):
    """4.3.2.1.in-addr.arpa -> [1,2,3,4]"""
    suf = ".in-addr.arpa"
    if not h.endswith(suf):
        return None
    p = h[:-len(suf)]
    try:
        parts = [int(x) for x in p.split(".")]
    except ValueError:
        return None
    if len(parts) != 4 or any(x < 0 or x > 255 for x in parts):
        return None
    parts.reverse()
    return parts


def ipstr(a):
    return "%d.%d.%d.%d" % tuple(a)


def b64d(s):
    if s == "-" or s == "":
        return b""
    return base64.b64decode(s.encode("ascii"))


def b64e(b):
    if not b:
        return "-"
    return base64.b64encode(b).decode("ascii")


def b64t(s):
    """Text as a base64 token."""
    return b64e(s.encode("utf-8"))


def untok(s):
    return b64d(s).decode("utf-8", "replace")


class NetErr(Exception):
    def __init__(self, code):
        self.code = code


# ---------------------------------------------------------------------------
# Network: port of host/src/net.rs
# ---------------------------------------------------------------------------
class SockState:
    __slots__ = ("fd", "udp", "st", "err", "to", "raw_to", "req", "ans", "ask_i", "at", "share", "mail")

    def __init__(self, fd, udp):
        self.fd = fd
        self.udp = udp
        self.st = "new"       # new | connecting | asking | open | dead
        self.err = 0
        self.to = ([0, 0, 0, 0], 0)
        self.raw_to = None    # for a connected datagram socket: (ip bytes, port) on the host network
        self.req = b""
        self.ans = bytearray()
        self.ask_i = 0
        self.at = None        # (ip list, port): address within the device
        self.share = False
        self.mail = collections.deque()


USE_POLL = HAVE_POLL and not IS_WIN


def _poll_ready(sock):
    if USE_POLL:
        try:
            p = select.poll()
            mask = select.POLLIN | select.POLLOUT | getattr(select, "POLLRDHUP", 0)
            p.register(sock, mask)
            r = p.poll(0)
            if not r:
                return 0
            return r[0][1] & 0xFFFF
        except (OSError, ValueError):
            return 0
    try:
        r, w, x = select.select([sock], [sock], [sock], 0)
    except (OSError, ValueError):
        return 0
    m = 0
    if r:
        m |= 1
    if w:
        m |= 4
    if x:
        m |= 8
    return m


def _connected(sock):
    """None: still on its way; else 0 or a Linux errno."""
    try:
        if USE_POLL:
            p = select.poll()
            p.register(sock, select.POLLOUT)
            r = p.poll(0)
            if not r:
                return None
            v = sock.getsockopt(socket.SOL_SOCKET, socket.SO_ERROR)
            return wsa(v) if v else 0
        w = select.select([], [sock], [sock], 0)
        if not w[1] and not w[2]:
            return None
        v = sock.getsockopt(socket.SOL_SOCKET, socket.SO_ERROR)
        if v:
            return wsa(v)
        if w[2]:
            return 111
        return 0
    except (OSError, ValueError):
        return 5


def _sock_open(udp):
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM if udp else socket.SOCK_STREAM)
        s.setblocking(False)
        try:
            if not udp:
                s.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            else:
                s.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
                # Windows reports an ICMP "port unreachable" as an error on the
                # next recvfrom; Tinydroid switches that off (SIO_UDP_CONNRESET).
                if IS_WIN:
                    try:
                        s.ioctl(socket.SIO_UDP_CONNRESET, False)
                    except (AttributeError, OSError):
                        pass
        except OSError:
            pass
        return s
    except OSError as e:
        raise NetErr(err_of(e))


class Net:
    def __init__(self, on=True, offline=False, verbose=False):
        self.on = bool(on and not offline)
        self.s = []
        self.dns = {}          # host -> None (pending) or list of ip bytes
        self.dns_lock = threading.Lock()
        self.asks = None
        self.at = None         # time.monotonic() of last traffic
        self.count = [0, 0, 0, 0]
        self.rang = False
        self.verbose = verbose
        self.resolvers_cache = None

    def busy(self):
        self.at = time.monotonic()

    def quiet(self):
        if self.at is None:
            return 1 << 63
        return max(0, int((time.monotonic() - self.at) * 1e9))

    # ---- names ----
    def resolve(self, h):
        if h == "localhost":
            return [bytes(SELF)]
        if not self.on:
            raise NetErr(2)
        b = back(h)
        if b is not None and b[:3] == WLAN[:3]:
            raise NetErr(2)
        self.busy()
        with self.dns_lock:
            got = self.dns.get(h, "missing")
            if got == "missing":
                self.dns[h] = None
                pending = True
            elif got is None:
                pending = True
            else:
                pending = False
                del self.dns[h]
        if pending and got == "missing":
            t = threading.Thread(target=self._lookup, args=(h,), daemon=True)
            t.start()
            raise NetErr(EAGAIN)
        if pending:
            raise NetErr(EAGAIN)
        if not got:
            raise NetErr(2)
        return list(got)

    def _lookup(self, h):
        res = []
        try:
            b = back(h)
            if b is not None:
                try:
                    name = socket.gethostbyaddr(ipstr(b))[0]
                    res = [name.encode("utf-8")]
                except OSError:
                    res = []
            else:
                infos = socket.getaddrinfo(h, 0, socket.AF_INET, socket.SOCK_STREAM)
                for fam, typ, proto, canon, sa in infos:
                    a = sa[0]
                    try:
                        octs = [int(x) for x in a.split(".")]
                    except ValueError:
                        continue
                    if len(octs) == 4:
                        v = bytes(octs)
                        if v not in res:
                            res.append(v)
        except (OSError, UnicodeError):
            res = []
        with self.dns_lock:
            self.dns[h] = res

    def _resolvers(self):
        if self.resolvers_cache is not None:
            return list(self.resolvers_cache)
        out = []
        if IS_WIN:
            try:
                cmd = ("(Get-DnsClientServerAddress -AddressFamily IPv4 | "
                       "Where-Object { $_.ServerAddresses } | "
                       "ForEach-Object { $_.ServerAddresses }) -join ','")
                r = subprocess.run(["powershell", "-NoProfile", "-NonInteractive", "-Command", cmd],
                                   capture_output=True, text=True, timeout=5, creationflags=CREATE_NO_WINDOW)
                for part in (r.stdout or "").strip().split(","):
                    try:
                        socket.inet_aton(part.strip())
                        out.append(part.strip())
                    except OSError:
                        pass
            except Exception:
                pass
        else:
            try:
                with open("/etc/resolv.conf", "r", encoding="utf-8", errors="replace") as f:
                    for line in f:
                        line = line.strip()
                        if line.startswith("nameserver"):
                            v = line.split()[1] if len(line.split()) > 1 else ""
                            try:
                                socket.inet_aton(v)
                                out.append(v)
                            except OSError:
                                pass
            except OSError:
                pass
            if not out and sys.platform == "darwin":
                try:
                    r = subprocess.run(["scutil", "--dns"], capture_output=True, text=True, timeout=3)
                    for line in r.stdout.splitlines():
                        line = line.strip()
                        if line.startswith("nameserver["):
                            v = line.split(":", 1)[1].strip()
                            try:
                                socket.inet_aton(v)
                                out.append(v)
                            except OSError:
                                pass
                except Exception:
                    pass
        res = []
        for a in out:
            try:
                o = [int(x) for x in a.split(".")]
            except ValueError:
                continue
            if len(o) == 4 and o not in res:
                res.append(o)
        self.resolvers_cache = res
        return list(res)

    def servers(self):
        if not self.on:
            return ""
        l = self._resolvers()
        if not l:
            l = [[8, 8, 8, 8]]
        self.asks = next((a for a in l if a[0] == 127), None)
        shown = [NAMES if a[0] == 127 else a for a in l]
        out = []
        for a in shown:
            if a not in out:
                out.append(a)
        return ",".join(ipstr(a) for a in out)

    def way(self, ip):
        if ip == NAMES and self.asks is None:
            self.servers()
        if ip == COMPUTER:
            return [127, 0, 0, 1]
        if ip == NAMES:
            return list(self.asks) if self.asks is not None else list(NAMES)
        return list(ip)

    # ---- sockets ----
    def sock(self, h):
        if 0 <= h < len(self.s) and self.s[h] is not None:
            return self.s[h]
        raise NetErr(9)

    def socket(self, ty):
        udp = (ty & 15) == 2
        fd = _sock_open(udp)
        st = SockState(fd, udp)
        i = next((k for k, x in enumerate(self.s) if x is None), None)
        if i is None:
            self.s.append(st)
            i = len(self.s) - 1
        else:
            self.s[i] = st
        return i

    def connect(self, h, ipb, port):
        s = self.sock(h)
        ip = ip4(ipb) if len(ipb) else None
        if len(ipb) and ip is None:
            raise NetErr(101)
        if ip is None:
            if s.udp:
                s.st = "new"
                s.req = b""
                s.raw_to = None
            return
        # somebody in the device (datagram mailbox)?
        near = self.near(h, (ip, port))
        if near is not None:
            self.known(h)
            s = self.sock(h)
            s.to = near
            s.st = "open"
            s.raw_to = None
            return
        if here(ip):
            if not s.udp:
                raise NetErr(111)
            self.known(h)
            s = self.sock(h)
            s.to = (ip, port)
            s.st = "open"
            s.raw_to = None
            return
        if not self.on:
            raise NetErr(101)
        self.busy()
        if s.udp:
            self.known(h)
        there = self.way(ip)
        s = self.sock(h)
        if s.udp:
            # Datagram sockets are kept unconnected in the operating system;
            # only the peer is remembered, so that changing it never needs
            # an AF_UNSPEC connect (which differs between systems).
            s.to = (ip, port)
            s.raw_to = (there, port)
            s.st = "open"
            return
        if s.st == "new":
            s.to = (ip, port)
            try:
                e = s.fd.connect_ex((ipstr(there), port))
            except OSError as ex:
                e = err_of(ex)
            if e:
                e = wsa(e)
                if e == EAGAIN:
                    e = EINPROGRESS
            if e == 0:
                s.st = "open"
            elif e == EINPROGRESS:
                s.st = "connecting"
            else:
                s.st = "dead"
                s.err = e
                raise NetErr(e)
        s.go()
        if s.st == "open":
            return
        if s.st == "dead":
            raise NetErr(s.err)
        raise NetErr(EINPROGRESS)

    def send(self, h, b, to=None):
        n = self.put(h, b, to)
        self.count[2] += n
        self.count[3] += (n + 1399) // 1400
        return n

    def put(self, h, b, to=None):
        near = self.near(h, to)
        if near is not None:
            return self.post(h, b, near)
        if not self.on:
            # still let an in-device delivery happen above; everything else is offline
            s = self.sock(h)
            if not s.udp:
                raise NetErr(101)
        s = self.sock(h)
        udp = s.udp
        at = None
        if to is not None and udp:
            ip = ip4(to[0])
            if ip is None:
                raise NetErr(101)
            at = (ip, to[1])
        elif to is None and udp and s.st == "open":
            at = s.to
        if at is not None and here(at[0]):
            return len(b)
        if not self.on:
            raise NetErr(101)
        self.busy()
        if udp:
            self.known(h)
        if to is not None and at is not None:
            s = self.sock(h)
            there = self.way(at[0])
            try:
                return s.fd.sendto(b, (ipstr(there), at[1]))
            except OSError as e:
                raise NetErr(err_of(e, udp=True))
        s = self.sock(h)
        s.go()
        if s.st == "open":
            if udp:
                if s.raw_to is None:
                    raise NetErr(107)
                try:
                    return s.fd.sendto(b, (ipstr(s.raw_to[0]), s.raw_to[1]))
                except OSError as e:
                    raise NetErr(err_of(e, udp=True))
            try:
                return s.fd.send(b)
            except OSError as e:
                raise NetErr(err_of(e))
        if s.st == "dead":
            raise NetErr(s.err)
        if s.st == "new":
            raise NetErr(107)
        raise NetErr(EAGAIN)

    def recv(self, h, n, peek):
        s = self.sock(h)
        if s.mail:
            from_, d = s.mail[0] if peek else s.mail.popleft()
            k = min(len(d), n)
            return d[:k], (seen(from_[0]), from_[1])
        s.go()
        if not s.udp:
            if s.st == "dead":
                raise NetErr(s.err)
            if s.st == "new":
                raise NetErr(107)
            if s.st != "open":
                raise NetErr(EAGAIN)
            try:
                data = s.fd.recv(n) if n > 0 else b""
            except OSError as e:
                raise NetErr(err_of(e))
            if data == b"" and n > 0:
                # peer closed: poll says readable, read returns 0
                pass
            self.busy()
            if not peek:
                self.count[0] += len(data)
                self.count[1] += (len(data) + 1399) // 1400
            return data[:n], None
        # datagrams
        while True:
            try:
                data, addr = s.fd.recvfrom(max(1, n), socket.MSG_PEEK if peek else 0)
            except OSError as e:
                er = err_of(e, udp=True)
                # Windows calls recvfrom on a socket that never sent anything an invalid argument
                if IS_WIN and er == 22:
                    er = EAGAIN
                raise NetErr(er)
            if s.raw_to is not None and s.st == "open":
                exp = (ipstr(s.raw_to[0]), s.raw_to[1])
                if (addr[0], addr[1]) != exp:
                    if peek:
                        # throw the packet of somebody else away, then look again
                        try:
                            s.fd.recvfrom(max(1, n))
                        except OSError as e:
                            er = err_of(e, udp=True)
                            if IS_WIN and er == 22:
                                er = EAGAIN
                            raise NetErr(er)
                        continue
                    continue
            break
        self.busy()
        if not peek:
            self.count[0] += len(data)
            self.count[1] += (len(data) + 1399) // 1400
        try:
            parts = [int(x) for x in addr[0].split(".")]
        except ValueError:
            parts = [0, 0, 0, 0]
        if len(parts) != 4:
            parts = [0, 0, 0, 0]
        if parts[0] == 127:
            if addr[1] == 53 and self.asks == parts:
                shown = list(NAMES)
            else:
                shown = list(COMPUTER)
        else:
            shown = parts
        return data[:n], (bytes(shown), addr[1])

    def avail(self, h):
        s = self.sock(h)
        if s.mail:
            return len(s.mail[0][1])
        s.go()
        if s.udp or s.st == "open":
            try:
                if HAVE_POLL:
                    import fcntl
                    import termios
                    import array
                    a = array.array("i", [0])
                    fcntl.ioctl(s.fd.fileno(), termios.FIONREAD, a, True)
                    return max(0, a[0])
                if not select.select([s.fd], [], [], 0)[0]:
                    return 0
                d = s.fd.recv(1, socket.MSG_PEEK)
                return len(d)
            except (OSError, ValueError):
                return 0
        return 0

    def udp(self, h):
        try:
            return self.sock(h).udp
        except NetErr:
            return False

    def poll(self, h):
        try:
            s = self.sock(h)
        except NetErr:
            return 0x20
        s.go()
        if s.st == "dead":
            return 0x1D
        if s.st == "new" and not s.udp:
            return 0x14
        if s.st in ("connecting", "asking"):
            return 0
        return (_poll_ready(s.fd) | (1 if s.mail else 0)) & 0xFFFF

    def error(self, h):
        try:
            s = self.sock(h)
        except NetErr as e:
            return e.code
        return s.err if s.st == "dead" else 0

    def name(self, h, peer):
        s = self.sock(h)
        if peer:
            if s.st == "open":
                return seen(s.to[0]), s.to[1]
            return None
        if s.at is not None:
            a = s.at
            if s.st == "open" and a[0] == [0, 0, 0, 0]:
                if s.to[0] == SIX:
                    ip = list(SIX)
                elif s.to[0][0] == 127:
                    ip = list(SELF)
                else:
                    ip = list(WLAN)
            else:
                ip = list(a[0])
            return seen(ip), a[1]
        try:
            addr = s.fd.getsockname()
            ip = [int(x) for x in addr[0].split(".")]
            port = addr[1]
        except (OSError, ValueError):
            ip, port = [0, 0, 0, 0], 0
        if ip[0] == 127:
            return bytes(WLAN), port
        return bytes(ip), port

    # ---- datagrams within the device ----
    def share(self, h):
        try:
            self.sock(h).share = True
        except NetErr:
            pass

    def bind(self, h, ipb, port):
        ip = ip4(ipb) if len(ipb) else None
        if ip is None:
            raise NetErr(99)
        s = self.sock(h)
        if s.at is not None:
            raise NetErr(22)

        def taken(net, p, all_):
            for o in net.s:
                if o is None or o.at is None:
                    continue
                a = o.at
                if a[1] != p:
                    continue
                if all_:
                    return True
                if s.share and o.share:
                    continue
                if a[0] == ip or a[0] == [0, 0, 0, 0] or ip == [0, 0, 0, 0]:
                    return True
            return False

        if port != 0:
            if taken(self, port, False):
                raise NetErr(98)
        else:
            ns = time.time_ns() % 1_000_000_000
            start = 32768 + ((ns >> 8) % 28000)
            found = None
            for k in range(28000):
                p = 32768 + ((start - 32768 + k) % 28000)
                if not taken(self, p, True):
                    found = p
                    break
            if found is None:
                raise NetErr(98)
            port = found
        self.sock(h).at = (ip, port)

    def known(self, h):
        s = self.sock(h)
        if s.at is None:
            self.bind(h, bytes([0, 0, 0, 0]), 0)
        return self.sock(h).at

    def near(self, h, to):
        try:
            s = self.sock(h)
        except NetErr:
            return None
        if not s.udp:
            return None
        if to is not None:
            ip = ip4(to[0])
            if ip is None:
                return None
            port = to[1]
        elif s.st == "open":
            ip, port = s.to
        else:
            return None
        if not here(ip):
            return None
        if ip == [0, 0, 0, 0] or ip == SELF:
            all_ = [SELF, SIX]
        elif ip == SIX:
            all_ = [SIX, SELF]
        else:
            all_ = [ip, ip]
        for a in all_:
            if self.box_of((a, port)) is not None:
                return (a, port)
        return None

    def box_of(self, to):
        for i in range(len(self.s) - 1, -1, -1):
            o = self.s[i]
            if o is not None and o.at is not None and o.at[1] == to[1] and (o.at[0] == to[0] or o.at[0] == [0, 0, 0, 0]):
                return i
        return None

    def post(self, h, b, to):
        if len(b) > 65507:
            raise NetErr(90)
        frm = self.known(h)
        if frm[0] == [0, 0, 0, 0]:
            frm = (list(to[0]), frm[1])
        i = self.box_of(to)
        if i is None:
            return len(b)
        dst = self.s[i]
        hears = dst.st != "open" or dst.to == frm
        room = sum(len(m[1]) + 256 for m in dst.mail) + len(b)
        if hears and room <= ROOM:
            dst.mail.append((frm, bytes(b)))
            self.rang = True
        return len(b)

    def shut(self, h, how):
        try:
            self.sock(h).fd.shutdown(how)
        except (OSError, NetErr):
            pass

    def close(self, h):
        if 0 <= h < len(self.s) and self.s[h] is not None:
            s = self.s[h]
            self.s[h] = None
            try:
                s.fd.close()
            except OSError:
                pass


def _s_go(s):
    """Finish a connection as far as possible right now."""
    if s.st == "connecting":
        r = _connected(s.fd)
        if r is None:
            return
        if r == 0:
            s.st = "open" if not s.req else "asking"
            s.ask_i = 0
        else:
            s.st = "dead"
            s.err = r
            return
    while s.st == "asking":
        if s.ask_i < len(s.req):
            try:
                k = s.fd.send(s.req[s.ask_i:])
            except OSError as e:
                er = err_of(e)
                if er == EAGAIN:
                    return
                s.st = "dead"
                s.err = er
                return
            if k == 0:
                return
            s.ask_i += k
            continue
        try:
            b = s.fd.recv(1)
        except OSError as e:
            er = err_of(e)
            if er == EAGAIN:
                return
            s.st = "dead"
            s.err = er
            return
        if len(b) == 1:
            s.ans.extend(b)
            if s.ans.endswith(b"\r\n\r\n"):
                if bytes(s.ans[9:12]) == b"200":
                    s.st = "open"
                else:
                    s.st = "dead"
                    s.err = 111
            elif len(s.ans) > 8192:
                s.st = "dead"
                s.err = 111
        else:
            s.st = "dead"
            s.err = 104


SockState.go = _s_go


# ---------------------------------------------------------------------------
# WebSocket client for Chrome's DevTools protocol (no Origin header)
# ---------------------------------------------------------------------------
def _xor(data, mask):
    n = len(data)
    if not n:
        return b""
    m = (mask * (n // 4 + 1))[:n]
    return (int.from_bytes(data, "big") ^ int.from_bytes(m, "big")).to_bytes(n, "big")


class WS:
    def __init__(self, host, port, path, timeout=8):
        self.sock = socket.create_connection((host, port), timeout=timeout)
        key = base64.b64encode(secrets.token_bytes(16)).decode("ascii")
        # No Origin header: Chrome 111+ accepts non-browser clients without one.
        req = ("GET %s HTTP/1.1\r\nHost: %s:%d\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
               "Sec-WebSocket-Key: %s\r\nSec-WebSocket-Version: 13\r\n\r\n" % (path, host, port, key))
        self.sock.sendall(req.encode("ascii"))
        buf = b""
        while b"\r\n\r\n" not in buf:
            d = self.sock.recv(4096)
            if not d:
                raise OSError("websocket closed during handshake")
            buf += d
            if len(buf) > 65536:
                raise OSError("websocket handshake too large")
        head, self.buf = buf.split(b"\r\n\r\n", 1)
        first = head.split(b"\r\n", 1)[0].decode("latin-1", "replace")
        if " 101 " not in first + " ":
            raise OSError("websocket refused: " + first)
        self.sock.settimeout(None)
        self.send_lock = threading.Lock()
        self.closed = False

    def _read_exact(self, n):
        while len(self.buf) < n:
            d = self.sock.recv(max(65536, n - len(self.buf)))
            if not d:
                raise EOFError("websocket closed")
            self.buf += d
        out, self.buf = self.buf[:n], self.buf[n:]
        return out

    def _frame(self, opcode, payload=b""):
        n = len(payload)
        b1 = 0x80 | opcode
        if n < 126:
            hdr = bytes([b1, 0x80 | n])
        elif n < 65536:
            hdr = bytes([b1, 0x80 | 126]) + struct.pack(">H", n)
        else:
            hdr = bytes([b1, 0x80 | 127]) + struct.pack(">Q", n)
        mask = secrets.token_bytes(4)
        data = hdr + mask + _xor(payload, mask)
        with self.send_lock:
            if self.closed:
                return
            self.sock.sendall(data)

    def send_text(self, s):
        self._frame(1, s.encode("utf-8"))

    def recv_text(self):
        msg = bytearray()
        while True:
            h = self._read_exact(2)
            fin = bool(h[0] & 0x80)
            opcode = h[0] & 0x0F
            masked = bool(h[1] & 0x80)
            n = h[1] & 0x7F
            if n == 126:
                n = struct.unpack(">H", self._read_exact(2))[0]
            elif n == 127:
                n = struct.unpack(">Q", self._read_exact(8))[0]
            mask = self._read_exact(4) if masked else None
            payload = self._read_exact(n) if n else b""
            if mask is not None:
                payload = _xor(payload, mask)
            if opcode == 9:       # ping
                self._frame(10, payload)
                continue
            if opcode == 10:      # pong
                continue
            if opcode == 8:
                raise EOFError("websocket closed by peer")
            if opcode in (0, 1):
                msg.extend(payload)
                if fin:
                    return msg.decode("utf-8", "replace")
                continue
            # ignore binary or reserved frames

    def close(self):
        try:
            self._frame(8, b"")
        except Exception:
            pass
        with self.send_lock:
            self.closed = True
        try:
            self.sock.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass
        try:
            self.sock.close()
        except OSError:
            pass


# ---------------------------------------------------------------------------
# WebView: Chrome/Edge in headless mode over CDP (adapted from host/src/web.rs)
# ---------------------------------------------------------------------------
THRIFT = [
    "--headless=new", "--no-first-run", "--no-default-browser-check", "--in-process-gpu", "--disable-gpu",
    "--renderer-process-limit=1", "--enable-low-end-device-mode", "--disable-extensions", "--disable-default-apps",
    "--disable-component-extensions-with-background-pages", "--disable-background-networking", "--disable-component-update",
    "--disable-domain-reliability", "--disable-breakpad", "--disable-sync", "--disable-client-side-phishing-detection",
    "--metrics-recording-only", "--no-pings", "--disk-cache-size=1048576", "--media-cache-size=1048576",
    "--disable-gpu-shader-disk-cache", "--hide-scrollbars", "--overscroll-history-navigation=0",
    "--allow-pre-commit-input", "--password-store=basic", "--use-mock-keychain", "--disable-notifications",
]
OFF = ("--disable-features=BackForwardCache,OverscrollHistoryNavigation,SpareRendererForSitePerProcess,Translate,"
       "OptimizationHints,OptimizationGuideModelDownloading,MediaRouter,DialMediaRouteProvider,AutofillServerCommunication,"
       "InterestFeedContentSuggestions,CertificateTransparencyComponentUpdater,OptimizationTargetPrediction,"
       "GlobalMediaControls,AudioServiceOutOfProcess")
PREFS = ('{"credentials_enable_service":false,"credentials_enable_autosignin":false,'
         '"profile":{"password_manager_enabled":false,"password_manager_leak_detection":false},'
         '"autofill":{"profile_enabled":false,"credit_card_enabled":false},"translate":{"enabled":false}}')


def _exists_file(p):
    try:
        return os.path.isfile(p)
    except OSError:
        return False


def find_browser():
    env = os.environ.get("TINYWASM_BROWSER")
    if env is None:
        env = os.environ.get("TINYDROID_BROWSER")
    if env is not None:
        return env if env and _exists_file(env) else (env or None)
    if IS_WIN:
        try:
            import winreg
            for root in (winreg.HKEY_LOCAL_MACHINE, winreg.HKEY_CURRENT_USER):
                try:
                    k = winreg.OpenKey(root, r"SOFTWARE\Microsoft\Windows\CurrentVersion\App Paths\chrome.exe")
                    p, _ = winreg.QueryValueEx(k, "")
                    winreg.CloseKey(k)
                    p = str(p).strip().strip('"')
                    if _exists_file(p):
                        return p
                except OSError:
                    pass
        except ImportError:
            pass
        homes = [os.environ.get(v) for v in ("ProgramFiles", "ProgramW6432", "ProgramFiles(x86)", "LOCALAPPDATA")]
        names = [r"Google\Chrome\Application\chrome.exe", r"Chromium\Application\chrome.exe",
                 r"Google\Chrome Beta\Application\chrome.exe", r"Google\Chrome Dev\Application\chrome.exe",
                 r"Google\Chrome SxS\Application\chrome.exe", r"BraveSoftware\Brave-Browser\Application\brave.exe",
                 r"Vivaldi\Application\vivaldi.exe",
                 r"Microsoft\Edge\Application\msedge.exe"]
        for n in names:
            for h in homes:
                if not h:
                    continue
                p = os.path.join(h, n)
                if _exists_file(p):
                    return p
        return None
    names = ["google-chrome-stable", "google-chrome", "chrome", "chromium", "chromium-browser",
             "microsoft-edge-stable", "microsoft-edge", "brave-browser", "brave", "vivaldi-stable", "ungoogled-chromium"]
    places = ["/opt/google/chrome/chrome", "/opt/microsoft/msedge/msedge", "/opt/brave.com/brave/brave",
              "/usr/lib/chromium/chromium", "/usr/lib64/chromium-browser/chromium-browser", "/snap/bin/chromium",
              "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
              "/Applications/Chromium.app/Contents/MacOS/Chromium",
              "/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge"]
    for n in names:
        for d in os.environ.get("PATH", "").split(os.pathsep):
            if d:
                p = os.path.join(d, n)
                if _exists_file(p) and os.access(p, os.X_OK):
                    return p
    for p in places:
        if _exists_file(p) and os.access(p, os.X_OK):
            return p
    return None


class Page:
    __slots__ = ("n", "target", "session", "wait")

    def __init__(self, n):
        self.n = n
        self.target = ""
        self.session = ""
        self.wait = []


class Web:
    def __init__(self, device_dir, lang, net_on, proc, ws, verbose=False):
        self.device_dir = os.path.abspath(device_dir)
        self.lang = lang or "en-US"
        self.net_on = net_on
        self.proc = proc
        self.ws = ws
        self.verbose = verbose
        self.pages = []
        self.first = None
        self.made = {}
        self.id = 1000000000
        self.version = ""
        self.up = False
        self.gone = False
        self.eof = False
        self.raw = collections.deque()
        self.cv = threading.Condition()
        self.reader = None

    def start_reader(self):
        def run():
            try:
                while True:
                    m = self.ws.recv_text()
                    with self.cv:
                        self.raw.append(m)
                        self.cv.notify_all()
            except Exception:
                pass
            with self.cv:
                self.eof = True
                self.cv.notify_all()
        self.reader = threading.Thread(target=run, name="cdp-reader", daemon=True)
        self.reader.start()

    def tell_raw(self, m):
        if self.verbose:
            print("web >", m[:300], flush=True)
        try:
            self.ws.send_text(m)
        except Exception:
            self.eof = True

    def own(self, n, step, method, params):
        self.id += 1
        self.made[self.id] = (n, step)
        self.tell_raw(json.dumps({"id": self.id, "method": method, "params": params}, separators=(",", ":")))

    def page(self, n):
        for p in self.pages:
            if p.n == n:
                return p
        return None

    def send(self, n, m):
        p = self.page(n)
        if p is None:
            return
        if not p.session:
            p.wait.append(m)
            return
        body = m.strip()
        if body.endswith("}"):
            body = body[:-1]
        self.tell_raw(body + ',"sessionId":"' + p.session + '"}')

    def add(self, n):
        self.pages.append(Page(n))
        if self.up:
            self.give(n)

    def give(self, n):
        t = self.first
        if t is not None:
            self.first = None
            self.attach(n, t)
        else:
            self.own(n, 3, "Target.createTarget", {"url": "about:blank", "newWindow": True})

    def attach(self, n, t):
        p = self.page(n)
        if p is not None:
            p.target = t
        self.own(n, 4, "Target.attachToTarget", {"targetId": t, "flatten": True})

    def shut(self, n):
        p = None
        for i, x in enumerate(self.pages):
            if x.n == n:
                p = self.pages.pop(i)
                break
        if p is None:
            return
        if not self.pages and p.session:
            self.own(0, 1, "Target.detachFromTarget", {"sessionId": p.session})
            self.own(0, 1, "Target.createTarget", {"url": "about:blank", "newWindow": True})
        if p.target:
            self.own(0, 1, "Target.closeTarget", {"targetId": p.target})

    def done(self, n, step, obj):
        res = obj.get("result") if isinstance(obj.get("result"), dict) else {}
        if step == 0:
            prod = res.get("product", "")
            self.version = prod.split("/", 1)[1] if "/" in prod else ""
            return None
        if step == 2:
            self.first = None
            for t in res.get("targetInfos") or []:
                if isinstance(t, dict) and t.get("type") == "page":
                    tid = t.get("targetId")
                    if isinstance(tid, str):
                        self.first = tid
                        break
            self.up = True
            for p in list(self.pages):
                self.give(p.n)
            return None
        if step == 3:
            t = res.get("targetId")
            if isinstance(t, str):
                self.attach(n, t)
            return None
        if step == 4:
            k = res.get("sessionId")
            if not isinstance(k, str) or not k:
                return None
            p = self.page(n)
            if p is None:
                return None
            p.session = k
            waiting, p.wait = p.wait, []
            for x in waiting:
                self.send(n, x)
            return (n, json.dumps({"method": "Tinydroid.ready", "params": {"version": self.version}},
                                  separators=(",", ":")))
        return None

    def sort(self, m):
        if self.verbose:
            print("web <", m[:300], flush=True)
        obj = None
        try:
            obj = json.loads(m)
        except Exception:
            return None
        if not isinstance(obj, dict):
            return None
        oid = obj.get("id")
        if isinstance(oid, int) and oid in self.made:
            n, step = self.made.pop(oid)
            return self.done(n, step, obj)
        sid = obj.get("sessionId")
        if isinstance(sid, str):
            for p in self.pages:
                if p.session == sid:
                    return (p.n, m)
            return None
        if obj.get("method") == "Target.targetCreated":
            info = (obj.get("params") or {}).get("targetInfo")
            if isinstance(info, dict) and "openerId" in info and info.get("type") == "page":
                t = info.get("targetId")
                if isinstance(t, str):
                    self.own(0, 1, "Target.closeTarget", {"targetId": t})
        return None

    def next(self):
        while True:
            m = None
            with self.cv:
                if self.raw:
                    m = self.raw.popleft()
            if m is not None:
                r = self.sort(m)
                if r is not None:
                    return r
                continue
            gone = self.eof or self.gone or (self.proc is not None and self.proc.poll() is not None)
            if gone:
                self.gone = True
                return (0, '{"method":"Tinydroid.gone","params":{}}')
            return None


def _finish_proc(proc, ms):
    if proc is None:
        return
    try:
        if proc.poll() is None:
            deadline = time.monotonic() + ms / 1000.0
            while time.monotonic() < deadline:
                if proc.poll() is not None:
                    return
                time.sleep(0.01)
            proc.terminate()
            try:
                proc.wait(timeout=1.0)
            except Exception:
                proc.kill()
                try:
                    proc.wait(timeout=1.0)
                except Exception:
                    pass
    except Exception:
        pass


class WebHost:
    def __init__(self, device_dir, lang="en-US", net_on=True, verbose=False):
        self.device_dir = os.path.abspath(device_dir)
        self.lang = lang or "en-US"
        self.net_on = net_on
        self.verbose = verbose
        self.web = None
        self.old = None

    def there(self):
        b = find_browser()
        return bool(b)

    def retire(self, w, wait_ms=200):
        try:
            if w.ws is not None:
                w.ws.close()
        except Exception:
            pass
        if w.proc is not None:
            _finish_proc(w.proc, wait_ms)

    def quit(self):
        w = self.web
        self.web = None
        if w is None:
            return
        try:
            w.own(0, 1, "Browser.close", {})
        except Exception:
            pass
        try:
            if w.ws is not None:
                w.ws.close()
        except Exception:
            pass
        if self.old is not None:
            _finish_proc(self.old, 300)
        self.old = w.proc
        w.proc = None

    def shutdown(self):
        self.quit()
        if self.old is not None:
            _finish_proc(self.old, 1500)
            self.old = None

    def open(self, scale, guest_folder):
        if self.web is not None and not self.web.gone:
            return True
        exe = find_browser()
        if not exe:
            if self.verbose:
                print("web: no Chrome/Chromium/Edge found", flush=True)
            return False
        if self.old is not None:
            _finish_proc(self.old, 2000)
            self.old = None
        # guest paths are kept below the helper's device folder
        rel = guest_folder.lstrip("/\\").replace("\\", "/")
        parts = []
        for c in rel.split("/"):
            if c in ("", "."):
                continue
            if c == "..":
                return False
            parts.append(c)
        if not parts:
            return False
        folder = os.path.abspath(os.path.join(self.device_dir, *parts))
        base = os.path.abspath(self.device_dir)
        if not (folder == base or folder.startswith(base + os.sep)):
            return False
        try:
            os.makedirs(folder, exist_ok=True)
            os.makedirs(os.path.join(folder, "Default"), exist_ok=True)
            prefs = os.path.join(folder, "Default", "Preferences")
            if not os.path.exists(prefs):
                with open(prefs, "w", encoding="utf-8") as f:
                    f.write(PREFS)
        except OSError as e:
            if self.verbose:
                print("web: folder:", e, flush=True)
            return False
        flags = OFF.split("=", 1)[1]
        if IS_WIN:
            flags += ",CalculateNativeWinOcclusion"
        args = [exe] + list(THRIFT) + ["--remote-debugging-port=0", "--disable-features=" + flags]
        if IS_WIN:
            args.append("--disable-backgrounding-occluded-windows")
            args.append("--do-not-de-elevate")
            if os.environ.get("TINYDROID_WEB_LOG") or os.environ.get("TINYWASM_WEB_LOG"):
                args.append("--enable-logging")
        else:
            try:
                if os.geteuid() == 0:
                    args.append("--no-sandbox")
            except AttributeError:
                pass
        if os.environ.get("TINYWASM_CHROME_NO_SANDBOX"):
            if "--no-sandbox" not in args:
                args.append("--no-sandbox")
        args.extend(["--user-data-dir=" + folder, "--lang=" + self.lang,
                     "--force-device-scale-factor=" + str(scale)])
        proxy = os.environ.get("TINYWASM_WEB_PROXY")
        if not self.net_on:
            args.extend(["--no-proxy-server", "--host-resolver-rules=MAP * ~NOTFOUND"])
        elif proxy:
            args.append("--proxy-server=" + proxy.rstrip("/"))
        else:
            args.append("--host-resolver-rules=MAP 10.0.2.2 127.0.0.1")
        args.append("about:blank")
        port_file = os.path.join(folder, "DevToolsActivePort")
        try:
            os.remove(port_file)
        except OSError:
            pass
        log = None
        if os.environ.get("TINYDROID_WEB_LOG") or os.environ.get("TINYWASM_WEB_LOG"):
            try:
                log = open(os.path.join(folder, "chrome_debug.log"), "ab")
            except OSError:
                log = None
        try:
            proc = subprocess.Popen(args, stdin=DEVNULL, stdout=DEVNULL,
                                    stderr=log if log is not None else DEVNULL,
                                    creationflags=CREATE_NO_WINDOW if IS_WIN else 0, close_fds=True)
        except OSError as e:
            if self.verbose:
                print("web: cannot start browser:", e, flush=True)
            return False
        finally:
            if log is not None:
                try:
                    log.close()
                except OSError:
                    pass
        deadline = time.monotonic() + 25.0
        port, path = None, None
        while time.monotonic() < deadline:
            if proc.poll() is not None:
                break
            try:
                with open(port_file, "r", encoding="utf-8", errors="replace") as f:
                    lines = f.read().splitlines()
                if len(lines) >= 2 and lines[0].strip().isdigit() and lines[1].strip().startswith("/"):
                    port = int(lines[0].strip())
                    path = lines[1].strip()
                    break
            except OSError:
                pass
            time.sleep(0.03)
        if port is None:
            if self.verbose:
                print("web: browser did not open its DevTools port", flush=True)
            _finish_proc(proc, 500)
            return False
        ws = None
        for _ in range(40):
            if proc.poll() is not None:
                break
            try:
                ws = WS("127.0.0.1", port, path)
                break
            except OSError:
                time.sleep(0.1)
        if ws is None:
            if self.verbose:
                print("web: cannot connect to browser DevTools", flush=True)
            _finish_proc(proc, 500)
            return False
        w = Web(self.device_dir, self.lang, self.net_on, proc, ws, self.verbose)
        w.start_reader()
        self.web = w
        w.own(0, 0, "Browser.getVersion", {})
        w.own(0, 1, "Target.setDiscoverTargets", {"discover": True})
        w.own(0, 2, "Target.getTargets", {})
        if self.verbose:
            print("web: engine started:", exe, "port", port, "folder", folder, flush=True)
        return True

    def tell(self, c):
        if c == "there":
            return self.there()
        if c == "own":
            return False
        if c.startswith("open "):
            rest = c[5:]
            sp = rest.find(" ")
            if sp < 0:
                return False
            return self.open(rest[:sp], rest[sp + 1:])
        if c == "quit":
            self.quit()
            return True
        w = self.web
        if w is None:
            return False
        if c.startswith("page "):
            try:
                n = int(c[5:].strip())
            except ValueError:
                return False
            w.add(n)
            return True
        if c.startswith("send "):
            rest = c[5:]
            sp = rest.find(" ")
            if sp < 0:
                return False
            try:
                n = int(rest[:sp])
            except ValueError:
                return False
            m = rest[sp + 1:]
            marker = '"tinydroid:\\/'
            if marker in m:
                d = os.path.abspath(self.device_dir).replace("\\", "\\\\").replace('"', '\\"')
                m = m.replace(marker, '"' + d + '/')
            w.send(n, m)
            return True
        if c.startswith("shut "):
            try:
                n = int(c[5:].strip())
            except ValueError:
                return False
            w.shut(n)
            return True
        return False

    def said(self):
        w = self.web
        if w is None:
            return None
        m = w.next()
        if m is None:
            return None
        if m[0] == 0:
            self.web = None
            self.retire(w, 200)
        return m

    def kb(self):
        return 0


# ---------------------------------------------------------------------------
# The bridge: request protocol used by web/www/device.js
# ---------------------------------------------------------------------------
class Bridge:
    def __init__(self, device_dir, net, web, allow_origins=(), allow_any=False, verbose=False):
        self.device_dir = os.path.abspath(device_dir)
        self.net = net
        self.web = web
        self.allow_origins = set(allow_origins or ())
        self.allow_any = allow_any
        self.verbose = verbose
        # Network calls never wait for Chrome, so they have a lock of their own.
        self.net_lock = threading.RLock()
        self.web_lock = threading.RLock()

    # The project's own GitHub Pages site may use the loopback helper without
    # extra flags; browsers send Origin: https://soctrungkien.github.io with
    # Referrer-Policy: strict-origin-when-cross-origin on that cross-origin call.
    DEFAULT_ORIGINS = ("https://soctrungkien.github.io", "http://soctrungkien.github.io")

    def origin_ok(self, origin):
        if not origin:
            return True
        if origin in self.allow_origins or origin in self.DEFAULT_ORIGINS or self.allow_any:
            return True
        try:
            u = urllib.parse.urlparse(origin)
            if u.scheme in ("http", "https") and u.hostname in ("localhost", "127.0.0.1", "::1"):
                return True
        except Exception:
            pass
        return False

    def upload(self, guest_path, data):
        gp = urllib.parse.unquote(guest_path or "")
        if "/app_webview/send/" not in gp or ".." in gp.split("/"):
            return False
        parts = [c for c in gp.replace("\\", "/").split("/") if c not in ("", ".")]
        target = os.path.abspath(os.path.join(self.device_dir, *parts))
        base = os.path.abspath(self.device_dir)
        if not target.startswith(base + os.sep):
            return False
        try:
            os.makedirs(os.path.dirname(target), exist_ok=True)
            with open(target, "wb") as f:
                f.write(data)
            return True
        except OSError:
            return False

    def health(self):
        exe = find_browser()
        return {
            "ok": True,
            "name": "TinyWasmDroid host bridge",
            "version": "1.0",
            "net": self.net.on,
            "web": bool(exe),
            "browser": exe or "",
            "device": self.device_dir,
            "engine": self.web.web is not None and not self.web.web.gone,
        }

    def host(self, raw):
        try:
            text = raw.decode("utf-8", "replace").strip("\r\n")
        except Exception:
            return "ERR 22"
        if not text:
            return "ERR 22"
        p = text.split()
        op = p[0]
        if self.verbose:
            shown = op + (" " + p[1] if len(p) > 1 and op == "web" else "")
            print("rpc", shown, flush=True)
        lock = self.web_lock if op == "web" else self.net_lock
        try:
            with lock:
                return self.dispatch(p)
        except NetErr as e:
            return "ERR %d" % e.code
        except Exception as e:
            if self.verbose:
                print("rpc error:", op, repr(e), flush=True)
            return "ERR 5"

    def _arg(self, p, i):
        if len(p) <= i:
            raise NetErr(22)
        return p[i]

    def dispatch(self, p):
        k = p[0]
        if k == "web":
            return self.web_op(p)
        net = self.net
        if k == "ping":
            return "OK 1"
        if k == "resolve":
            h = untok(self._arg(p, 1))
            addrs = net.resolve(h)
            if not addrs:
                return "ERR 2"
            return "OK " + " ".join(b64e(a) for a in addrs)
        if k == "servers":
            return "OK " + net.servers()
        if k == "socket":
            ty = int(self._arg(p, 1))
            return "OK %d" % net.socket(ty)
        if k == "connect":
            h = int(self._arg(p, 1))
            ipb = b64d(self._arg(p, 2))
            port = int(self._arg(p, 3))
            net.connect(h, ipb, port)
            return "OK"
        if k == "send":
            h = int(self._arg(p, 1))
            data = b64d(self._arg(p, 2))
            to = None
            if len(p) >= 5:
                ipb = b64d(p[3])
                port = int(p[4])
                if len(ipb):
                    to = (ipb, port)
            n = net.send(h, data, to)
            rang = 1 if net.rang else 0
            net.rang = False
            return "OK %d %d" % (n, rang)
        if k == "recv":
            h = int(self._arg(p, 1))
            mx = int(self._arg(p, 2))
            peek = self._arg(p, 3) == "1"
            data, frm = net.recv(h, mx, peek)
            tok = "-"
            ftok = "-"
            fport = 0
            if frm is not None:
                ftok = b64e(frm[0])
                fport = frm[1]
            return "OK %d %s %s %d" % (len(data), b64e(data), ftok, fport)
        if k == "avail":
            return "OK %d" % net.avail(int(self._arg(p, 1)))
        if k == "udp":
            return "OK %d" % (1 if net.udp(int(self._arg(p, 1))) else 0)
        if k == "bind":
            h = int(self._arg(p, 1))
            ipb = b64d(self._arg(p, 2))
            port = int(self._arg(p, 3))
            net.bind(h, ipb, port)
            return "OK"
        if k == "share":
            net.share(int(self._arg(p, 1)))
            return "OK"
        if k == "name":
            h = int(self._arg(p, 1))
            peer = self._arg(p, 2) == "1"
            a = net.name(h, peer)
            if a is None:
                return "OK - 0"
            return "OK %s %d" % (b64e(a[0]), a[1])
        if k == "shut":
            net.shut(int(self._arg(p, 1)), int(self._arg(p, 2)))
            return "OK"
        if k == "poll":
            return "OK %d" % net.poll(int(self._arg(p, 1)))
        if k == "error":
            return "OK %d" % net.error(int(self._arg(p, 1)))
        if k == "close":
            net.close(int(self._arg(p, 1)))
            return "OK"
        return "ERR 22"

    def web_op(self, p):
        sub = self._arg(p, 1)
        w = self.web
        if sub == "lang":
            w.lang = untok(self._arg(p, 2))
            return "OK"
        if sub == "there":
            return "OK 1" if w.there() else "OK 0"
        if sub == "open":
            scale = self._arg(p, 2)
            folder = untok(self._arg(p, 3))
            return "OK 1" if w.open(scale, folder) else "OK 0"
        if sub == "page":
            return "OK 1" if w.tell("page " + self._arg(p, 2)) else "OK 0"
        if sub == "send":
            n = self._arg(p, 2)
            m = untok(self._arg(p, 3))
            return "OK 1" if w.tell("send " + n + " " + m) else "OK 0"
        if sub == "shut":
            return "OK 1" if w.tell("shut " + self._arg(p, 2)) else "OK 0"
        if sub == "quit":
            w.tell("quit")
            return "OK"
        if sub == "said":
            m = w.said()
            if m is None:
                return "OK 0 -"
            return "OK %d %s" % (m[0], b64t(m[1]))
        if sub == "kb":
            return "OK %d" % w.kb()
        return "ERR 22"

    def probe(self, url):
        """Check this computer's internet with curl."""
        exe = os.environ.get("CURL") or "curl"
        u = url or "https://example.com/"
        if not (u.startswith("http://") or u.startswith("https://")):
            u = "https://example.com/"
        t0 = time.monotonic()
        try:
            r = subprocess.run([exe, "-sS", "-m", "8", "-o", os.devnull, "-w", "%{http_code}", u],
                               capture_output=True, text=True, timeout=12,
                               creationflags=CREATE_NO_WINDOW if IS_WIN else 0)
            code = (r.stdout or "").strip()
            ok = r.returncode == 0 and code.isdigit() and int(code) > 0
            return {"ok": ok, "code": code if code.isdigit() else "0", "ms": int((time.monotonic() - t0) * 1000),
                    "error": (r.stderr or "").strip()[:200] if not ok else ""}
        except Exception as e:
            return {"ok": False, "code": "0", "ms": int((time.monotonic() - t0) * 1000), "error": str(e)[:200]}


# ---------------------------------------------------------------------------
# HTTP endpoint
# ---------------------------------------------------------------------------
class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "TinyWasmDroidHelper/1.0"
    timeout = 60

    def log_message(self, fmt, *args):
        pass

    def _cors(self, ok=True):
        self.send_header("Access-Control-Allow-Origin", "*" if ok else "null")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        self.send_header("Access-Control-Allow-Private-Network", "true")
        self.send_header("Access-Control-Max-Age", "600")
        self.send_header("Cache-Control", "no-store")

    def _send(self, code, body, ctype="text/plain; charset=utf-8", cors=True):
        b = body.encode("utf-8") if isinstance(body, str) else body
        self.send_response(code)
        self._cors(cors)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(b)))
        self.end_headers()
        try:
            self.wfile.write(b)
        except OSError:
            pass

    def _host_ok(self):
        # DNS rebinding guard: only the loopback names the helper listens on.
        h = (self.headers.get("Host") or "").strip().lower()
        if not h:
            return True
        if h.startswith("["):
            name = h[1:].split("]", 1)[0]
            return name == "::1" or name == "0:0:0:0:0:0:0:1"
        name = h.rsplit(":", 1)[0] if ":" in h else h
        return name in ("127.0.0.1", "localhost")

    def _origin_ok(self):
        origin = self.headers.get("Origin")
        if not origin:
            # Some clients send only Referer (often just the origin under
            # strict-origin-when-cross-origin).
            u = urllib.parse.urlparse(self.headers.get("Referer") or "")
            origin = u.scheme + "://" + u.netloc if u.scheme and u.netloc else None
        return BRIDGE.origin_ok(origin)

    def _guard(self):
        if not self._host_ok():
            self._send(403, "host not allowed\n", cors=False)
            return False
        if not self._origin_ok():
            origin = self.headers.get("Origin") or self.headers.get("Referer") or "<url>"
            self._send(403, ("origin not allowed: %s (start the helper with --allow-origin %s)\n" % (origin, origin)).encode("utf-8"), cors=False)
            return False
        return True

    def do_OPTIONS(self):
        if not self._host_ok():
            self._send(403, "host not allowed\n", cors=False)
            return
        if self._origin_ok():
            self.send_response(204)
            self._cors(True)
            self.send_header("Content-Length", "0")
            self.end_headers()
        else:
            self._send(403, "origin not allowed\n", cors=False)

    def do_GET(self):
        u = urllib.parse.urlparse(self.path)
        if u.path == "/health":
            if not self._guard():
                return
            self._send(200, json.dumps(BRIDGE.health()), "application/json; charset=utf-8")
            return
        if u.path == "/probe":
            if not self._guard():
                return
            q = urllib.parse.parse_qs(u.query)
            res = BRIDGE.probe((q.get("url") or [""])[0])
            self._send(200, json.dumps(res), "application/json; charset=utf-8")
            return
        self._send(404, "not found\n")

    def do_POST(self):
        u = urllib.parse.urlparse(self.path)
        try:
            n = int(self.headers.get("Content-Length") or "0")
        except ValueError:
            n = 0
        if n < 0 or n > (128 << 20):
            self._send(413, "too large\n")
            return
        data = self.rfile.read(n) if n else b""
        if not self._guard():
            return
        if u.path == "/host":
            try:
                data.decode("utf-8")
            except UnicodeDecodeError:
                self._send(200, "ERR 22\n")
                return
            res = BRIDGE.host(data)
            self._send(200, res + "\n")
            return
        if u.path == "/upload":
            q = urllib.parse.parse_qs(u.query)
            ok = BRIDGE.upload((q.get("path") or [""])[0], data)
            self._send(200, "OK\n" if ok else "ERR\n")
            return
        self._send(404, "not found\n")


BRIDGE = None


def default_dir():
    if IS_WIN:
        base = os.environ.get("LOCALAPPDATA") or os.path.expanduser("~")
    elif sys.platform == "darwin":
        base = os.path.join(os.path.expanduser("~"), "Library", "Application Support")
    else:
        base = os.environ.get("XDG_DATA_HOME") or os.path.join(os.path.expanduser("~"), ".local", "share")
    return os.path.join(base, "TinyWasmDroid", "helper")


def main(argv):
    global BRIDGE
    port = 8765
    data = os.environ.get("TINYWASM_HELPER_DATA") or default_dir()
    offline = False
    allow = []
    allow_any = False
    verbose = False
    i = 1
    while i < len(argv):
        a = argv[i]
        if a == "--port" and i + 1 < len(argv):
            port = int(argv[i + 1])
            i += 2
        elif a == "--data" and i + 1 < len(argv):
            data = argv[i + 1]
            i += 2
        elif a == "--offline":
            offline = True
            i += 1
        elif a == "--allow-origin" and i + 1 < len(argv):
            allow.append(argv[i + 1].rstrip("/"))
            i += 2
        elif a == "--allow-any-origin":
            allow_any = True
            i += 1
        elif a == "--verbose":
            verbose = True
            i += 1
        elif a in ("-h", "--help"):
            print(__doc__)
            return 0
        else:
            print("unknown option: " + a, flush=True)
            return 2
    env_allow = os.environ.get("TINYWASM_HELPER_ALLOW")
    if env_allow:
        allow.extend(x.strip().rstrip("/") for x in env_allow.split(",") if x.strip())
    device_dir = os.path.join(os.path.abspath(data), "device")
    try:
        os.makedirs(device_dir, exist_ok=True)
    except OSError as e:
        print("cannot create data folder %s: %s" % (device_dir, e), flush=True)
        return 1
    net = Net(on=not offline, offline=offline, verbose=verbose)
    web = WebHost(device_dir, lang=(os.environ.get("LANG") or "en-US").split(".")[0].replace("_", "-"), net_on=net.on, verbose=verbose)
    BRIDGE = Bridge(device_dir, net, web, allow_origins=allow, allow_any=allow_any, verbose=verbose)
    try:
        server = ThreadingHTTPServer(("127.0.0.1", port), Handler)
    except OSError as e:
        print("cannot listen on 127.0.0.1:%d: %s" % (port, e), flush=True)
        print("is another helper already running? Check: curl http://127.0.0.1:%d/health" % port, flush=True)
        return 1
    server.daemon_threads = True
    exe = find_browser()
    print("TinyWasmDroid host bridge", flush=True)
    print("  listening on http://127.0.0.1:%d" % port, flush=True)
    print("  device files: %s" % device_dir, flush=True)
    print("  network for apps: %s" % ("off (--offline)" if offline else "on"), flush=True)
    print("  web engine: %s" % (exe if exe else "no Chrome/Chromium/Edge found (WebView disabled)"), flush=True)
    print("  check: curl http://127.0.0.1:%d/health" % port, flush=True)
    print("  probe: curl http://127.0.0.1:%d/probe" % port, flush=True)
    print("  keep this window open while using the web app; Ctrl+C stops it.", flush=True)
    try:
        server.serve_forever(poll_interval=0.25)
    except KeyboardInterrupt:
        print("\nstopping...", flush=True)
    finally:
        try:
            web.shutdown()
        except Exception:
            pass
        try:
            server.server_close()
        except Exception:
            pass
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
