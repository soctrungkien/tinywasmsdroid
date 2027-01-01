"""lives.py <package.apk>...: each app (under development, android:debuggable) is opened, used at random (roam.rs), sent home, opened again and turned, CYCLES (2) times in each of LIVES (2) lives on one
device; every life but the last one is ended with -9 in the middle of what it does. Prints what went wrong, and how much the screen differs (in per cent of its pixels)
after coming back and after two turns: a page that is lost or empty is seen that way. From outside: BIN, SYS, O (logs, pictures, a sheet of them), SEED,
NET=1 (with a network; nothing is typed in any case)"""
import os, re, shutil, signal, subprocess, sys, time
from PIL import Image, ImageChops
E = os.environ; BIN = E.get('BIN', 'target/quick/tinydroid'); SYS = E.get('SYS', 'image'); O = os.path.abspath(E.get('O', 'target/lives')); SEED = int(E.get('SEED', 1)); CYCLES = int(E.get('CYCLES', 2)); LIVES = int(E.get('LIVES', 2))
BAD = re.compile(rb'uncaught in|FATAL EXC|Crash\(|panicked|Fatal signal|^heap|stood still for [0-9]{4,}|does not answer|verify:|state not restored|missing: ')
PRESS = [{}, {'TINYDROID_STRICT_HEAP': '1'}, {}, {'TINYDROID_STEPS': '300'}, {}, {'TINYDROID_SLICE': '100'}, {}, {'BUDGET': '20'}]
def differ(a, b):
    """Per cent of the pixels below the status bar that are not the same; None: one is missing or the device was held another way"""
    try: x, y = (Image.open(p).convert('RGB') for p in (a, b))
    except OSError: return None
    if x.size != y.size: return None
    box = (0, 60, *x.size); d = ImageChops.difference(x.crop(box), y.crop(box)).convert('L').point(lambda v: 255 if v > 24 else 0); return round(100 * d.histogram()[255] / (d.width * d.height))
def app(k, apk):
    p = os.path.basename(apk)[:-4]; d = f'{O}/{p}.{SEED}'; shutil.rmtree(d, ignore_errors=True); os.makedirs(d); press = PRESS[(k + SEED) % len(PRESS)]; out = []; pics = []
    for life in range(1, LIVES + 1):
        s = [f'wait {6000 if life == 1 else 4000}', f'shot {d}/{life}.0.png']
        for c in range(1, CYCLES + 1):
            n = SEED * 1000 + life * 10 + c; q = f'{d}/{life}.{c}'
            s += [f'roam 10 {n} {p} mute', f'app {p}', 'wait 1500', f'shot {q}a.png', 'key 3', 'wait 1200', f'app {p}', 'wait 3000', f'shot {q}b.png', 'rotate 1', 'wait 1200', f'shot {q}t.png', 'rotate 0', 'wait 1200', f'shot {q}c.png']
            pics.append((f'{life}.{c}', q))
        s += [f'roam 200 {n + 5} {p} mute'] if life < LIVES else ['wait 500', 'mem end']
        log = f'{d}/{life}.log'; a = [BIN, apk, '--sys', SYS, '--data', f'{d}/data', '--no-adb', '--locale', 'id-ID', '--log', '4', *(['--net'] if E.get('NET') else []), *(['--budget', press['BUDGET']] if 'BUDGET' in press else []), '--script', '; '.join(s)]
        q = subprocess.Popen(a, stdout=open(log, 'wb'), stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL, env=E | {k: v for k, v in press.items() if k != 'BUDGET'}); t = time.time()
        # the last life ends by itself; the others in the middle of the long random use
        while q.poll() is None and time.time() - t < 120:
            time.sleep(.3)
            if life < LIVES and f'roam {(n + 5) * 1000}:'.encode() in open(log, 'rb').read(): time.sleep(1 + (n % 7) * .3); q.kill(); break
        else:
            if q.poll() is None: q.send_signal(signal.SIGKILL); out.append(f'life {life}: not through after 120 s')
            elif life < LIVES or q.returncode: out.append(f'life {life}: exit {q.returncode}')
        q.wait(); b = open(log, 'rb').read(); l = b.split(b'\n'); m = [x.decode(errors='replace')[:230] for x in l if BAD.search(x)]
        out += [f'life {life}: {x}' for x in dict.fromkeys(m)][:12]
        r = re.findall(rb'mem end: rss (\d+)', b); out += [f'{int(r[-1]) >> 10} MB at the end'] if r else []
    # after home and back, and after two turns
    for n, q in pics: v = [differ(f'{q}a.png', f'{q}{x}.png') for x in 'bc']; out.append(f'{n}: back {v[0]}, turned {v[1]}') if any(x is None or x > 3 for x in v) else None
    x = [f'{q}{i}.png' for n, q in pics for i in 'abtc']; x = [i for i in x if os.path.exists(i)]
    if x: subprocess.run(['montage', '-label', '%f', *x, '-tile', '8x', '-geometry', '240x240+3+3', f'{d}/sheet.png'], capture_output=True)
    print(f'== {p} {press or ""}\n' + '\n'.join(f'   {i}' for i in out), flush=True)
os.makedirs(O, exist_ok=True)
for k, x in enumerate(sys.argv[1:]): app(k, x)
