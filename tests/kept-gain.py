#!/usr/bin/env python3
"""kept-gain.py [app...]: what could be won at most if translated Java code were there from the first moment: how much of the
work of the app's main thread is translating, interpreting (without looking for classes and methods, which translated code has to do as well), and going to and fro
between the two. Three times: until the first picture, in the first ten seconds, and in the worst pictures while it goes on: our own apps are used, released ones only looked at. Each app is started with
the same data RUNS times (3); only the last one counts, so that what the starts before have learned (dj/warm.rs) is there already.
Needs a build that knows its lines: CARGO_PROFILE_QUICK_DEBUG=1 cargo build --profile quick -p tinydroid --target-dir target/dbg
From outside: BIN, SYS, O (logs and data), RUNS, ENV ("K=V K=V", for the last start)"""
import os, re, subprocess, sys, shutil, collections
os.chdir(os.path.dirname(os.path.abspath(__file__)) + "/..")
E = os.environ.get
BIN, SYS, O, RUNS = E("BIN", "target/dbg/quick/tinydroid"), E("SYS", "image"), E("O", "/tmp/kept"), int(E("RUNS", "3"))
A = os.path.expanduser("~/apps")
up, down = "swipe 360 1000 360 300 120; wait 700", "swipe 360 400 360 1100 120; wait 700"
FLINGS = "; ".join([up] * 6 + [down] * 6 + [up, down] * 4)
def scene(c, k): return ["--open", f"/data/app/base.apk intent:#Intent;action=android.intent.action.MAIN;component=id.tinydroid.{c};S.{k};end"]
APPS = {n: (f"{A}/{p}.apk", [], "wait 8000") for n, p in dict(element="4/im.vector.app", ankidroid="4/com.ichi2.anki", appmanager="4/io.github.muntashirakon.AppManager",
    fairemail="4/eu.faircode.email", mastodon="1/org.joinmastodon.android", tusky="1/com.keylesspalace.tusky", k9="1/com.fsck.k9", wikipedia="1/org.wikipedia", feeder="1/com.nononsenseapps.feeder", calendar="3/org.fossify.calendar").items()}
APPS.update(shimmer=("target/feed.apk", scene("feed/.Feed", "scene=0"), "wait 8000"), compose=("target/feed.apk", scene("feed/.Feed", "scene=1"), "wait 8000"),
    feed=("target/feed.apk", scene("feed/.Feed", "scene=2"), FLINGS), large=("target/large.apk", scene("large/.Large", "area=12"), FLINGS), area=("target/large.apk", scene("large/.Large", "area=60"), FLINGS))

def start(n, r, last):
    apk, more, use = APPS[n]
    env = dict(os.environ, MUTE="1", TINYDROID_CLOCK="work", TINYDROID_CPU=f"{O}/{n}.{r}.cpu")
    if last: env.update(kv.split("=", 1) for kv in E("ENV", "").split())
    s = f"cpu on; jank on; start 10000; wait 1; jank off start; jank on; {use}; jank off use; cpu off; jit; mem"
    with open(f"{O}/{n}.{r}.log", "w") as f:
        return subprocess.run(["timeout", "150", BIN, apk, *more, "--sys", SYS, "--data", f"{O}/{n}.d", "--no-adb", "--log", "3", "--size", "720x1280", "--script", s], stdout=f, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL, env=env).returncode

def names(ad):
    """address: the functions there, those inlined first, the one that the machine calls last"""
    o = subprocess.run(["addr2line", "-f", "-i", "-C", "-a", "-e", BIN], input="\n".join("0x" + a for a in ad), capture_output=True, text=True).stdout.split("\n")
    m, c, i = {}, None, 0
    while i < len(o):
        if o[i].startswith("0x"): c = m.setdefault("%x" % int(o[i], 16), []); i += 1
        elif o[i] and c is not None: c.append(o[i]); i += 2
        else: i += 1
    return m
LINK = re.compile(r"::(ask|resolve|select|find|sig_hash|define|analyse|load|init)")
def kind(s, m):
    fr = [m.get("%x" % int(a, 16), ["??"]) for a in s[2:]]
    every = [x for f in fr for x in f]
    if any("dj::warm::ahead" in x for x in every): return "pause"
    if any("dj::translate" in x or "dj::gen::" in x for x in every): return "translate"
    here = fr[0] if fr else ["??"]
    if here[-1].startswith("tinydroid_core::interp::exec"): return "link" if any(LINK.search(x) for x in here[:-1]) else "interp"
    if here[-1].startswith("tinydroid_core::dj::") and not re.search(r"dj::(one|miss|leaf|native|obj|arr|isa|fits|dirty|hash|lock|unlock)", here[-1]): return "fro"
    return "other"

def look(n):
    d = f"{O}/{n}.d"; shutil.rmtree(d, ignore_errors=True)
    if not os.path.exists(APPS[n][0]): return f"{n}: no {APPS[n][0]}"
    for r in range(1, RUNS + 1):
        c = start(n, r, r == RUNS)
        t = open(f"{O}/{n}.{r}.log", errors="replace").read()
        if c or re.search("FATAL|panicked", t): return f"{n}: start {r} failed ({c}), see {O}/{n}.{r}.log"
    l = [x.split() for x in open(f"{O}/{n}.{RUNS}.cpu")]
    m = names(sorted({a for s in l for a in s[1:]}))
    # number of the picture, thread, what
    v, was, phase = [], 0, 0
    for s in l:
        p, th, _ = s[0][1:].split("."); p = int(p)
        if p < was: phase = 1
        was = p
        v.append((phase, p, int(th), kind(s[1:], m)))
    out = []
    main = [x for x in v if x[2] == 1]
    def line(what, l):
        c = collections.Counter(x[3] for x in l); t = sum(c.values()) - c["pause"]
        if t: out.append(f"{n:10} {what:14} {t / 4:7.0f} ms: translate {c['translate'] * 100 / t:4.1f} %, interpret {c['interp'] * 100 / t:4.1f} %, to and fro {c['fro'] * 100 / t:4.1f} %, together {(c['translate'] + c['interp'] + c['fro']) * 100 / t:4.1f} %; linking {c['link'] * 100 / t:4.1f} %")
        return c
    line("first picture", [x for x in main if x[0] == 0 and x[1] == 0])
    line("first 10 s", [x for x in main if x[0] == 0])
    use = [x for x in main if x[0] == 1 and x[3] != "pause"]
    line("used", use)
    each = collections.Counter(x[1] for x in use); k = max(5, len(each) // 20)
    bad = {p for p, _ in each.most_common(k)}
    line(f"worst {k}", [x for x in use if x[1] in bad])
    j = re.findall(r"java: (\d+) methods translated.*? in (\d+) ms \((\d+) KiB in use", t)
    q = re.findall(r"start: first picture after \d+ ms with (\d+) ms.*", t)
    out.append(f"{n:10} methods, ms, KiB: {' '.join(j[-1]) if j else '-'}; work until the first picture {q}, samples {len(l)}, main {len(main)}; private {re.findall(r'private dirty (\d+)', t)} KiB; other threads: " + str(dict(collections.Counter(x[3] for x in v if x[2] != 1))))
    return "\n".join(out)

if __name__ == "__main__":
    os.makedirs(O, exist_ok=True)
    for n in sys.argv[1:] or list(APPS): print(look(n), flush=True)
