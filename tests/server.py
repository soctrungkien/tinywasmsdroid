"""A little web and datagram server for tests/suite, with and without TLS. Prints
its ports: plain, with TLS, with TLS for those who show a certificate, and the same
with a certificate of its own that has expired and that nobody has signed. The
certificate authority made for this run is at /ca.pem, who has come at /who, and
what an app shows there at /rsa.p12, /ec.p12 and /client.bks (certs.py)."""
import certs, http.server, socket, socketserver, ssl, struct, subprocess, sys, tempfile, threading
def authority(d):
    """ca.pem, and a certificate for this computer, as itself and apps call it, signed by it"""
    x = lambda *a: subprocess.run(['openssl', *a], cwd=d, check=True, capture_output=True)
    open(d + '/ca.cnf', 'w').write('[req]\ndistinguished_name=n\n[n]\n[ca]\nbasicConstraints=critical,CA:TRUE\nkeyUsage=critical,keyCertSign\nsubjectKeyIdentifier=hash\n[leaf]\nbasicConstraints=CA:FALSE\nsubjectAltName=DNS:localhost,IP:127.0.0.1,IP:10.0.2.2\nextendedKeyUsage=serverAuth\n')
    x('req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-keyout', 'ca.key', '-out', 'ca.pem', '-days', '30', '-subj', '/CN=Tinydroid test CA', '-config', 'ca.cnf', '-extensions', 'ca')
    x('req', '-newkey', 'ec', '-pkeyopt', 'ec_paramgen_curve:prime256v1', '-nodes', '-keyout', 'key.pem', '-out', 'leaf.csr', '-subj', '/CN=localhost', '-config', 'ca.cnf')
    x('x509', '-req', '-in', 'leaf.csr', '-CA', 'ca.pem', '-CAkey', 'ca.key', '-set_serial', '7', '-out', 'leaf.pem', '-days', '20', '-extfile', 'ca.cnf', '-extensions', 'leaf')
    return open(d + '/ca.pem', 'rb').read()
class H(http.server.BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    def say(s, b): s.send_response(200); s.send_header('Content-Length', str(len(b))); s.end_headers(); s.wfile.write(b)
    def cut(s): s.connection.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack('ii', 1, 0)); s.close_connection = True; socket.close(s.connection.detach()); return True # as when somebody pulls the plug
    def who(s): return f"{dict(x[0] for x in s.connection.getpeercert()['subject'])['commonName']} {s.connection.version()}".encode()
    def do_GET(s): s.path == '/cut' and s.cut() or s.say(b'hail from server' if s.path == '/hello' else str(n.server_address[1]).encode() if s.path == '/end' else CA if s.path == '/ca.pem' else open(D + s.path, 'rb').read() if s.path in ('/rsa.p12', '/ec.p12', '/client.bks') else s.connection.version().encode() if s.path == '/tls' else s.who() if s.path == '/who' else bytes(2 << 20)) if s.path != '/not-there' else (s.send_response(404), s.send_header('Content-Length', '0'), s.end_headers())
    def do_POST(s): s.say(s.rfile.read(int(s.headers['Content-Length'])))
    def log_message(s, *a): pass
class S(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    # (that one side does not like the certificate of the other is what some tests want)
    def handle_error(s, *a): isinstance(sys.exc_info()[1], ssl.SSLError) or super().handle_error(*a)
class E(socketserver.ThreadingTCPServer): daemon_threads = True
class N(socketserver.BaseRequestHandler):
    """Says with one letter who it is that comes, and later how that connection ended: "end X" waits for it."""
    ends, new = {}, threading.Condition()
    def handle(s):
        a = s.request.recv(100).decode()
        if a.startswith('end '):
            x = a.split(' ', 1)[1]
            with N.new: N.new.wait_for(lambda: x in N.ends, 3); s.request.sendall(N.ends.get(x, 'still there').encode())
            return
        s.request.sendall(b'!'); got = b''
        try:
            while (b := s.request.recv(100)): got += b
        except OSError as e: got += b' ' + type(e).__name__.encode()
        with N.new: N.ends[a] = 'ended ' + got.decode(); N.new.notify_all()
n = E(('127.0.0.1', 0), N); threading.Thread(target=n.serve_forever, daemon=True).start()
w = S(('127.0.0.1', 0), H); u = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); u.bind(('127.0.0.1', w.server_port))
def echo():
    while True: d, a = u.recvfrom(2000); u.sendto(b'pong ' + d, a)
threading.Thread(target=echo, daemon=True).start()
with tempfile.TemporaryDirectory() as d:
    D = d; CA = authority(d); certs.make(d)
    def tls(asks, *own):
        c = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); c.load_cert_chain(*own)
        if asks: c.verify_mode = ssl.CERT_REQUIRED; c.load_verify_locations(d + '/clients.pem')
        t = S(('127.0.0.1', 0), H); t.socket = c.wrap_socket(t.socket, server_side=True, do_handshake_on_connect=False)
        threading.Thread(target=t.serve_forever, daemon=True).start()
        return t.server_port
    leaf = d + '/leaf.pem', d + '/key.pem'
    print(w.server_port, tls(False, *leaf), tls(True, *leaf), tls(True, d + '/old.pem', d + '/old.key'), flush=True); w.serve_forever()
