"""What the tests of client certificates need, made anew for each run of server.py, so that no key lies in the repository: a key of each kind as PKCS12, both in a key store of
Android (BKS), who has signed their certificates (clients.pem), and a server's certificate that nobody has signed and that has expired long ago (old.pem). The key store is written
here from the description of its format, so that Android's own code reads what somebody else has written."""
import hashlib, hmac, os, struct, subprocess
WORD = 'changeit'
def x(d, *a, i=None): return subprocess.run(['openssl', *a], cwd=d, check=True, input=i, capture_output=True).stdout
def derive(what, salt, rounds, n):
    """The key (1), what it begins with (2) or the key of the seal (3), out of the password: PKCS #12, appendix B"""
    p, v = (WORD + '\0').encode('utf-16-be'), 64; fill = lambda b: (b * v)[:v * -(-len(b) // v)]; i, out = fill(salt) + fill(p), b''
    while len(out) < n:
        a = bytes([what]) * v + i
        for _ in range(rounds): a = hashlib.sha1(a).digest()
        out += a; b = int.from_bytes((a * v)[:v], 'big') + 1
        i = b''.join(((int.from_bytes(i[k:k + v], 'big') + b) % (1 << 8 * v)).to_bytes(v, 'big') for k in range(0, len(i), v))
    return out[:n]
def store(keys, certs):
    text = lambda s: struct.pack('>H', len(s)) + s.encode(); data = lambda b: struct.pack('>i', len(b)) + b
    cert = lambda c: text('X.509') + data(c); head = lambda kind, name, chain: bytes([kind]) + text(name) + struct.pack('>qi', 1600000000000, len(chain)) + b''.join(map(cert, chain))
    o = b''
    for name, kind, key, chain in keys:
        s, n = os.urandom(20), 1500; plain = b'\0' + text('PKCS#8') + text(kind) + data(key)
        o += head(4, name, chain) + data(data(s) + struct.pack('>i', n) + x('.', 'enc', '-des-ede3-cbc', '-K', derive(1, s, n, 24).hex(), '-iv', derive(2, s, n, 8).hex(), i=plain))
    for name, c in certs: o += head(1, name, []) + cert(c)
    s, n = os.urandom(20), 1500; o += b'\0'
    return struct.pack('>i', 2) + data(s) + struct.pack('>i', n) + o + hmac.new(derive(3, s, n, 20), o, 'sha1').digest()
def make(d):
    """All of it, into this folder"""
    w = lambda f, b: open(d + '/' + f, 'wb').write(b); r = lambda f: open(d + '/' + f, 'rb').read(); o = lambda *a: x(d, *a); der = lambda f, *a: o(*a, '-in', f, '-outform', 'DER')
    w('c', b'[req]\ndistinguished_name=n\n[n]\n[ca]\nbasicConstraints=critical,CA:TRUE\nkeyUsage=critical,keyCertSign\n[me]\nbasicConstraints=CA:FALSE\nextendedKeyUsage=clientAuth\n'
        b'[old]\nsubjectAltName=DNS:localhost,IP:127.0.0.1,IP:10.0.2.2\n[a]\ndefault_ca=b\n[b]\ndatabase=index\nserial=serial\nnew_certs_dir=.\ndefault_md=sha256\npolicy=p\n[p]\ncommonName=supplied\n')
    o('req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-keyout', 'clients.key', '-out', 'clients.pem', '-days', '30', '-subj', '/CN=Tinydroid clients', '-config', 'c', '-extensions', 'ca')
    keys = []
    for name, kind, how in [('rsa', 'RSA', ['rsa:2048']), ('ec', 'EC', ['ec', '-pkeyopt', 'ec_paramgen_curve:prime256v1'])]:
        o('req', '-newkey', *how, '-nodes', '-keyout', name + '.key', '-out', 'me.csr', '-subj', f'/CN=client with {name}', '-config', 'c')
        o('x509', '-req', '-in', 'me.csr', '-CA', 'clients.pem', '-CAkey', 'clients.key', '-set_serial', str(len(keys) + 5), '-out', name + '.pem', '-days', '20', '-extfile', 'c', '-extensions', 'me')
        # (triple DES and SHA-1: what Android 11 can read)
        o('pkcs12', '-export', '-keypbe', 'PBE-SHA1-3DES', '-certpbe', 'PBE-SHA1-3DES', '-macalg', 'sha1', '-inkey', name + '.key', '-in', name + '.pem', '-certfile', 'clients.pem', '-name', name, '-passout', 'pass:' + WORD, '-out', name + '.p12')
        keys.append((name, kind, der(name + '.key', 'pkcs8', '-topk8', '-nocrypt'), [der(name + '.pem', 'x509'), der('clients.pem', 'x509')]))
    # one that was good for a day of the year 2001
    w('index', b''); w('serial', b'09\n'); o('req', '-newkey', 'rsa:2048', '-nodes', '-keyout', 'old.key', '-out', 'old.csr', '-subj', '/CN=localhost', '-config', 'c')
    o('ca', '-batch', '-notext', '-config', 'c', '-name', 'b', '-selfsign', '-keyfile', 'old.key', '-in', 'old.csr', '-out', 'old.pem', '-startdate', '010101000000Z', '-enddate', '010102000000Z', '-extensions', 'old')
    w('client.bks', store(keys, [('old', der('old.pem', 'x509'))]))
