/* A stand-in for the WebView2 runtime: Microsoft's own cannot run where this is tested. It is compiled against the official header, so
 * whoever calls a wrong function of an interface, or in a wrong order, is found out: every line with WRONG in its log is a mistake.
 * What it shows is a coloured window; what it knows of the DevTools protocol is just enough for tests/web.
 * See build.sh; the log goes to the file that WV2LOG names. */
#define CINTERFACE
#include <windows.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "WebView2.h"
static void out(const char *f, ...) { const char *p = getenv("WV2LOG"); FILE *o = fopen(p ? p : "wv2.log", "a"); if (!o) return; va_list a; va_start(a, f); vfprintf(o, f, a); va_end(a); fputc('\n', o); fclose(o); }
#define LOG(...) out(__VA_ARGS__)
#define WRONG(...) do { LOG("WRONG " __VA_ARGS__); } while (0)
static DWORD thread;
static void here(const char *w) { if (GetCurrentThreadId() != thread) WRONG("%s from another thread", w); }
static char *utf(LPCWSTR s) { int n = WideCharToMultiByte(CP_UTF8, 0, s, -1, 0, 0, 0, 0); char *r = malloc(n); WideCharToMultiByte(CP_UTF8, 0, s, -1, r, n, 0, 0); return r; }
static LPWSTR wid(const char *s) { int n = MultiByteToWideChar(CP_UTF8, 0, s, -1, 0, 0); LPWSTR r = CoTaskMemAlloc(n * 2); MultiByteToWideChar(CP_UTF8, 0, s, -1, r, n); return r; }
static HRESULT STDMETHODCALLTYPE nope(void *t) { WRONG("a function that nobody expected"); return E_NOTIMPL; }
static ULONG STDMETHODCALLTYPE up(void *t) { return InterlockedIncrement((LONG *)((void **)t + 1)); }
static ULONG STDMETHODCALLTYPE down(void *t) { LONG n = InterlockedDecrement((LONG *)((void **)t + 1)); if (n < 0) WRONG("released once too often"); return n; }
typedef struct { void **t; LONG refs; } Obj;
/* ---- the one page ---- */
typedef struct { Obj o; } Set; typedef struct { Obj o; } View;
typedef struct Ctl { Obj o; HWND w, parent; View *view; int closed, scaled, visible; } Ctl;
static Ctl *ctl; static HWND bell; static void *vview[200], *vctl[80], *vset[40], *venv[40];
static View view; static Set set; static Obj env;
static ICoreWebView2NavigationStartingEventHandler *onnav; static ICoreWebView2ScriptDialogOpeningEventHandler *ondlg; static ICoreWebView2NewWindowRequestedEventHandler *onwin; static ICoreWebView2ProcessFailedEventHandler *onfail; static ICoreWebView2AcceleratorKeyPressedEventHandler *onkey;
static struct { char name[64]; ICoreWebView2DevToolsProtocolEventReceivedEventHandler *h; } ev[32]; static int nev;
static char word[128], url[2048] = "about:blank", title[256], want[2048], *past[64]; static int npast, at, fetch, req; static char wantm[8] = "GET";
/* ---- later: everything comes back through messages, as it does from the real one ---- */
typedef struct Job { void (*f)(struct Job *); void *p; HRESULT r; char *a, *b; } Job;
static void later(void (*f)(Job *), void *p, HRESULT r, const char *a, const char *b) { Job *j = calloc(1, sizeof *j); j->f = f; j->p = p; j->r = r; j->a = a ? strdup(a) : 0; j->b = b ? strdup(b) : 0; PostMessageW(bell, WM_APP, 0, (LPARAM)j); }
/* ---- events of the protocol ---- */
typedef struct { Obj o; char *j; } Args;
static HRESULT STDMETHODCALLTYPE ajson(ICoreWebView2DevToolsProtocolEventReceivedEventArgs *t, LPWSTR *v) { *v = wid(((Args *)t)->j); return S_OK; }
static void fire(Job *j) { static void *t[8]; ICoreWebView2DevToolsProtocolEventReceivedEventArgsVtbl *v = (void *)t; for (int i = 0; i < 8; i++) t[i] = nope; v->AddRef = (void *)up; v->Release = (void *)down; v->get_ParameterObjectAsJson = ajson; Args a = { { t, 1 }, j->b };
    for (int i = 0; i < nev; i++) if (!strcmp(ev[i].name, j->a)) ev[i].h->lpVtbl->Invoke(ev[i].h, (void *)&view, (void *)&a); }
static void event(const char *n, const char *f, ...) { char b[8192]; va_list a; va_start(a, f); vsnprintf(b, sizeof b, f, a); va_end(a); later(fire, 0, 0, n, b); }
static void answered(Job *j) { ICoreWebView2CallDevToolsProtocolMethodCompletedHandler *h = j->p; LPWSTR w = wid(j->a); h->lpVtbl->Invoke(h, j->r, w); CoTaskMemFree(w); h->lpVtbl->Release(h); }
/* ---- navigation ---- */
typedef struct { Obj o; const char *u; BOOL cancel, hand; int kind; const char *m, *d; char *res; int accepted, deferred, done; UINT key; } NArgs;
static HRESULT STDMETHODCALLTYPE nuri(ICoreWebView2NavigationStartingEventArgs *t, LPWSTR *v) { *v = wid(((NArgs *)t)->u); return S_OK; }
static HRESULT STDMETHODCALLTYPE nhand(ICoreWebView2NavigationStartingEventArgs *t, BOOL *v) { *v = ((NArgs *)t)->hand; return S_OK; }
static HRESULT STDMETHODCALLTYPE nput(ICoreWebView2NavigationStartingEventArgs *t, BOOL v) { ((NArgs *)t)->cancel = v; return S_OK; }
static int starting(const char *u, int hand) { static void *t[16]; ICoreWebView2NavigationStartingEventArgsVtbl *v = (void *)t; for (int i = 0; i < 16; i++) t[i] = nope; v->AddRef = (void *)up; v->Release = (void *)down; v->get_Uri = nuri; v->get_IsUserInitiated = nhand; v->put_Cancel = nput; NArgs a = { { t, 1 }, u, 0, hand };
    if (onnav) onnav->lpVtbl->Invoke(onnav, (void *)&view, (void *)&a); else WRONG("nobody hears where pages go"); LOG("starting %s%s", u, a.cancel ? ": cancelled" : ""); return !a.cancel; }
static void commit(const char *u, const char *t, int add) { strcpy(url, u); strcpy(title, t); if (add) { npast = ++at; past[at] = strdup(u); npast++; }
    event("Page.frameNavigated", "{\"frame\":{\"id\":\"F1\",\"loaderId\":\"L\",\"url\":\"%s\",\"mimeType\":\"text/html\"},\"type\":\"Navigation\"}", u); event("Runtime.bindingCalled", "{\"name\":\"tinydroid_say\",\"payload\":\"t%s\",\"executionContextId\":2}", t);
    event("Page.domContentEventFired", "{\"timestamp\":1}"); event("Page.loadEventFired", "{\"timestamp\":1}"); event("Page.frameStoppedLoading", "{\"frameId\":\"F1\"}"); if (ctl) InvalidateRect(ctl->w, 0, 1); }
static int adding = 1;
static void go(Job *j) { strcpy(want, j->a); if (!starting(want, 0)) return; if (!fetch) { WRONG("documents are not looked at"); return; } event("Fetch.requestPaused", "{\"requestId\":\"R%d\",\"request\":{\"url\":\"%s\",\"method\":\"%s\",\"headers\":{\"A\":\"b\"}},\"frameId\":\"F1\",\"resourceType\":\"Document\"}", ++req, want, wantm); }
static int b64(const char *s, char *o) { int n = 0, v = 0, k = 0; for (; *s && *s != '='; s++) { int c = *s, x = c >= 'A' && c <= 'Z' ? c - 'A' : c >= 'a' && c <= 'z' ? c - 'a' + 26 : c >= '0' && c <= '9' ? c - '0' + 52 : c == '+' ? 62 : c == '/' ? 63 : -1; if (x < 0) continue; v = v << 6 | x; k += 6; if (k >= 8) { k -= 8; o[n++] = v >> k & 255; } } o[n] = 0; return n; }
/* the text of a field; \/ becomes / */
static char *field(const char *j, const char *k) { char q[64]; sprintf(q, "\"%s\":\"", k); const char *p = strstr(j, q); if (!p) return 0; p += strlen(q); char *r = malloc(strlen(p) + 1); int n = 0; for (; *p && *p != '"'; p++) { if (*p == '\\') { p++; if (*p == 'u') { r[n++] = '?'; p += 4; continue; } r[n++] = *p == 'n' ? '\n' : *p; } else r[n++] = *p; } r[n] = 0; return r; }
/* ---- dialogs ---- */
static HRESULT STDMETHODCALLTYPE done(ICoreWebView2Deferral *t) { NArgs *a = (NArgs *)((char *)t - 256); if (a->done++) WRONG("a dialog was ended twice"); LOG("dialog %s: %s %s", a->m, a->accepted ? "accepted" : "dismissed", a->res ? a->res : "-"); char b[4096]; if (a->kind == 2) { char *p = b; *p++ = '"'; for (const char *s = a->accepted && a->res ? a->res : ""; *s; s++) { if (*s == '"' || *s == '\\') *p++ = '\\'; *p++ = *s; } *p++ = '"'; *p = 0; } else strcpy(b, a->accepted ? "true" : "false"); char r[4400]; sprintf(r, "{\"result\":{\"type\":\"string\",\"value\":%s}}", b); if (a->u) { ICoreWebView2CallDevToolsProtocolMethodCompletedHandler *h = (void *)a->u; later(answered, h, S_OK, r, 0); a->u = 0; } return S_OK; }
static HRESULT STDMETHODCALLTYPE duri(void *t, LPWSTR *v) { *v = wid(url); return S_OK; }
static HRESULT STDMETHODCALLTYPE dkind(void *t, COREWEBVIEW2_SCRIPT_DIALOG_KIND *v) { *v = ((NArgs *)t)->kind; return S_OK; }
static HRESULT STDMETHODCALLTYPE dmsg(void *t, LPWSTR *v) { *v = wid(((NArgs *)t)->m); return S_OK; }
static HRESULT STDMETHODCALLTYPE ddef(void *t, LPWSTR *v) { *v = wid(((NArgs *)t)->d); return S_OK; }
static HRESULT STDMETHODCALLTYPE dacc(void *t) { ((NArgs *)t)->accepted = 1; return S_OK; }
static HRESULT STDMETHODCALLTYPE dres(void *t, LPCWSTR v) { if (((NArgs *)t)->accepted) WRONG("text after Accept"); ((NArgs *)t)->res = utf(v); return S_OK; }
static HRESULT STDMETHODCALLTYPE ddefer(void *t, ICoreWebView2Deferral **d) { static void *vt[4]; vt[0] = nope; vt[1] = up; vt[2] = down; vt[3] = done; Obj *o = (Obj *)((char *)t + 256); o->t = vt; o->refs = 1; ((NArgs *)t)->deferred = 1; *d = (void *)o; return S_OK; }
static void ask(Job *j) { static void *t[16]; ICoreWebView2ScriptDialogOpeningEventArgsVtbl *v = (void *)t; for (int i = 0; i < 16; i++) t[i] = nope; v->AddRef = (void *)up; v->Release = (void *)down; v->get_Uri = (void *)duri; v->get_Kind = (void *)dkind; v->get_Message = (void *)dmsg; v->get_DefaultText = (void *)ddef; v->Accept = (void *)dacc; v->put_ResultText = (void *)dres; v->GetDeferral = (void *)ddefer;
    NArgs *a = calloc(1, 512); a->o.t = t; a->o.refs = 1; a->kind = j->r; a->m = strdup(j->a); a->d = strdup(j->b); a->u = j->p; if (!ondlg) { WRONG("nobody hears dialogs"); return; } ondlg->lpVtbl->Invoke(ondlg, (void *)&view, (void *)a); if (!a->deferred) WRONG("a dialog without a deferral"); }
/* ---- a picture: two colours, as PNG without packing ---- */
static unsigned crc(unsigned c, const unsigned char *b, int n) { c = ~c; while (n--) { c ^= *b++; for (int i = 0; i < 8; i++) c = c >> 1 ^ (c & 1 ? 0xedb88320u : 0); } return ~c; }
static void be(unsigned char *p, unsigned v) { p[0] = v >> 24; p[1] = v >> 16; p[2] = v >> 8; p[3] = v; }
static unsigned char *chunk(unsigned char *p, const char *k, const unsigned char *d, int n) { be(p, n); memcpy(p + 4, k, 4); if (n) memmove(p + 8, d, n); be(p + 8 + n, crc(0, p + 4, n + 4)); return p + 12 + n; }
static char *shot(int w, int h) { int row = (w + 7) / 8 + 1, n = row * h; unsigned char *raw = malloc(n + n / 60000 * 5 + 64), *z = raw, *px = calloc(1, n); for (int y = 0; y < h; y++) for (int x = 1; x < row; x++) px[y * row + x] = (y / 40 + x / 5) & 1 ? 255 : 0;
    *z++ = 0x78; *z++ = 1; unsigned a = 1, b = 0; for (int i = 0; i < n; i++) { a = (a + px[i]) % 65521; b = (b + a) % 65521; } for (int i = 0; i < n; i += 60000) { int k = n - i < 60000 ? n - i : 60000; *z++ = i + k >= n; *z++ = k; *z++ = k >> 8; *z++ = ~k; *z++ = ~k >> 8; memcpy(z, px + i, k); z += k; } be(z, b << 16 | a); z += 4;
    unsigned char *o = malloc(z - raw + 200), *p = o, hd[13], pal[6] = { 0x20, 0x60, 0xc0, 0xe0, 0xf0, 0xff }; memcpy(p, "\x89PNG\r\n\x1a\n", 8); p += 8; be(hd, w); be(hd + 4, h); hd[8] = 1; hd[9] = 3; hd[10] = hd[11] = hd[12] = 0; p = chunk(p, "IHDR", hd, 13); p = chunk(p, "PLTE", pal, 6); p = chunk(p, "IDAT", raw, z - raw); p = chunk(p, "IEND", 0, 0);
    int m = p - o; char *s = malloc(m * 4 / 3 + 64), *q = s + sprintf(s, "{\"data\":\""); static const char T[] = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"; for (int i = 0; i < m; i += 3) { unsigned v = o[i] << 16 | (i + 1 < m ? o[i + 1] << 8 : 0) | (i + 2 < m ? o[i + 2] : 0); *q++ = T[v >> 18]; *q++ = T[v >> 12 & 63]; *q++ = i + 1 < m ? T[v >> 6 & 63] : '='; *q++ = i + 2 < m ? T[v & 63] : '='; } strcpy(q, "\"}"); free(raw); free(px); free(o); return s; }
/* ---- the view ---- */
static HRESULT STDMETHODCALLTYPE call(ICoreWebView2_19 *t, LPCWSTR name, LPCWSTR params, ICoreWebView2CallDevToolsProtocolMethodCompletedHandler *h) {
    here("CallDevToolsProtocolMethod"); if (!ctl || ctl->closed) WRONG("a call after Close"); char *m = utf(name), *p = utf(params), *r = 0; HRESULT hr = S_OK; if (*p != '{') WRONG("%s without parameters", m); if (strcmp(m, "Page.addScriptToEvaluateOnNewDocument")) LOG("call %s %.300s", m, p); else LOG("call %s", m); if (h) h->lpVtbl->AddRef(h);
#define IS(x) !strcmp(m, x)
    char b[8192]; strcpy(b, "{}");
    if (IS("Page.getFrameTree")) strcpy(b, "{\"frameTree\":{\"frame\":{\"id\":\"F1\",\"url\":\"about:blank\"}}}");
    else if (IS("Fetch.enable")) fetch = 1;
    else if (IS("Page.addScriptToEvaluateOnNewDocument")) { char *w = strstr(p, "tinydroid:"); if (w && strstr(p, "window.prompt")) sscanf(w, "%127[^\"\\]", word); strcpy(b, "{\"identifier\":\"1\"}"); }
    else if (IS("Page.navigate")) { char *u = field(p, "url"); strcpy(b, "{\"frameId\":\"F1\",\"loaderId\":\"L\"}"); adding = 1; later(go, 0, 0, u, 0); }
    else if (IS("Page.reload")) { adding = 0; later(go, 0, 0, url, 0); }
    else if (IS("Fetch.fulfillRequest")) { char *x = field(p, "body"), *d = malloc(strlen(x) + 1), n[256] = ""; b64(x, d); char *q = strstr(d, "<title>"); if (q) sscanf(q + 7, "%255[^<]", n); LOG("page with %d bytes: %s", (int)strlen(d), n); commit(want, n, adding); }
    else if (IS("Fetch.continueRequest")) { static int answered; if (!answered) { answered = 1; event("Fetch.requestPaused", "{\"requestId\":\"R%d\",\"request\":{\"url\":\"%s\",\"method\":\"GET\",\"headers\":{}},\"frameId\":\"F1\",\"resourceType\":\"Document\",\"responseStatusCode\":200,\"responseHeaders\":[{\"name\":\"content-type\",\"value\":\"text/html\"}]}", req, want); } else { answered = 0; commit(want, "From the network", adding); } }
    else if (IS("Page.getNavigationHistory")) { int n = sprintf(b, "{\"currentIndex\":%d,\"entries\":[{\"id\":0,\"url\":\"about:blank\",\"title\":\"\"}", at); for (int i = 1; i < npast; i++) n += sprintf(b + n, ",{\"id\":%d,\"url\":\"%s\",\"title\":\"x\"}", i, past[i]); strcpy(b + n, "]}"); }
    else if (IS("Page.navigateToHistoryEntry")) { int i = 0; sscanf(strstr(p, "entryId\":") + 9, "%d", &i); at = i; adding = 0; later(go, 0, 0, past[i], 0); }
    else if (IS("Network.getAllCookies")) sprintf(b, "{\"cookies\":[{\"name\":\"sid\",\"value\":\"9\",\"domain\":\"signin.example\",\"path\":\"/\",\"expires\":-1,\"httpOnly\":false,\"secure\":false,\"session\":true}]}");
    else if (IS("Page.captureScreenshot")) { RECT q; GetClientRect(ctl->w, &q); r = shot(q.right > 0 ? q.right : 16, q.bottom > 0 ? q.bottom : 16); }
    else if (IS("Runtime.evaluate")) { char *e = field(p, "expression"); int kind = strstr(e, "alert(") ? 0 : strstr(e, "confirm(") ? 1 : strstr(e, "prompt(") ? 2 : -1;
        if (!strncmp(e, "bridge.", sizeof "bridge." - 1)) { char g[256], f[64] = "", a[128] = ""; sscanf(e, "bridge.%63[^(](%127[^)]", f, a); for (char *c = a; *c; c++) if (*c == '\'') *c = '"'; sprintf(g, "%sbridge.%s", word, f); char d[160]; sprintf(d, "[%s]", a); later(ask, h, 2, g, d); return S_OK; }
        if (kind >= 0) { later(ask, h, kind, "hello", kind == 2 ? "start" : ""); return S_OK; }
        if (!strcmp(e, "1+1")) strcpy(b, "{\"result\":{\"type\":\"number\",\"value\":2}}"); else if (!strcmp(e, "document.title")) sprintf(b, "{\"result\":{\"type\":\"string\",\"value\":\"%s\"}}", title); else if (!strcmp(e, "wrong(")) strcpy(b, "{\"result\":{\"type\":\"object\"},\"exceptionDetails\":{\"text\":\"x\"}}"); else strcpy(b, "{\"result\":{\"type\":\"undefined\"}}"); }
    else if (IS("Page.startScreencast") || IS("Page.handleJavaScriptDialog")) WRONG("%s has no business here", m);
    else if (strncmp(m, "Emulation.", 10) && strncmp(m, "Input.", 6) && strncmp(m, "Network.", 8) && strcmp(m, "Page.enable") && strcmp(m, "Runtime.enable") && strcmp(m, "Runtime.addBinding") && strcmp(m, "Page.setInterceptFileChooserDialog") && strcmp(m, "Page.setWebLifecycleState") && strcmp(m, "Page.removeScriptToEvaluateOnNewDocument") && strcmp(m, "Fetch.failRequest") && strcmp(m, "DOM.setFileInputFiles")) { strcpy(b, "{\"code\":-32601,\"message\":\"not found\"}"); hr = E_INVALIDARG; WRONG("%s is unknown", m); }
    if (h) later(answered, h, hr, r ? r : b, 0); free(m); free(p); return S_OK; }
static HRESULT STDMETHODCALLTYPE recadd(void *t, ICoreWebView2DevToolsProtocolEventReceivedEventHandler *h, EventRegistrationToken *k) { char *n = *(char **)((Obj *)t + 1); strcpy(ev[nev].name, n); h->lpVtbl->AddRef(h); ev[nev++].h = h; k->value = nev; return S_OK; }
static HRESULT STDMETHODCALLTYPE receiver(ICoreWebView2_19 *t, LPCWSTR name, ICoreWebView2DevToolsProtocolEventReceiver **r) { static void *v[8]; v[0] = v[4] = nope; v[1] = up; v[2] = down; v[3] = recadd; struct { Obj o; char *n; } *o = calloc(1, 64); o->o.t = v; o->o.refs = 1; o->n = utf(name); *r = (void *)o; return S_OK; }
static int is(REFIID a, const GUID *b) { return !memcmp(a, b, 16); }
#define ID(n, a, b, c, ...) static const GUID n = { a, b, c, { __VA_ARGS__ } }
ID(GCtl, 0x4d00c0d1, 0x9434, 0x4eb6, 0x80, 0x78, 0x86, 0x97, 0xa5, 0x60, 0x33, 0x4f); ID(GCtl3, 0xf9614724, 0x5d2b, 0x41dc, 0xae, 0xf7, 0x73, 0xd6, 0x2b, 0x51, 0x54, 0x3b); ID(GView19, 0x6921f954, 0x79b0, 0x437f, 0xa9, 0x97, 0xc8, 0x58, 0x11, 0x89, 0x7c, 0x68); ID(GOpt, 0x2fde08a8, 0x1e9a, 0x4766, 0x8c, 0x05, 0x95, 0xa9, 0xce, 0xb9, 0xd1, 0xc5); ID(GUnk, 0, 0, 0, 0xc0, 0, 0, 0, 0, 0, 0, 0x46);
static HRESULT STDMETHODCALLTYPE qview(void *t, REFIID i, void **o) { if (is(i, &GView19) || is(i, &GUnk)) { up(t); *o = t; return S_OK; } LOG("view: an interface that is not there"); *o = 0; return E_NOINTERFACE; }
static HRESULT STDMETHODCALLTYPE qctl(void *t, REFIID i, void **o) { if (is(i, &GCtl3) || is(i, &GCtl) || is(i, &GUnk)) { up(t); *o = t; return S_OK; } LOG("controller: an interface that is not there"); *o = 0; return E_NOINTERFACE; }
#define ADD(n, T, var) static HRESULT STDMETHODCALLTYPE n(void *t, T *h, EventRegistrationToken *k) { T *c = 0; HRESULT r = h->lpVtbl->QueryInterface(h, &GUnk, (void **)&c); if (r || (void *)c != (void *)h) WRONG(#n ": a handler that does not know itself"); h->lpVtbl->Release(h); h->lpVtbl->AddRef(h); var = h; k->value = 1; return S_OK; }
ADD(addnav, ICoreWebView2NavigationStartingEventHandler, onnav) static ICoreWebView2NavigationStartingEventHandler *onframe; ADD(addframe, ICoreWebView2NavigationStartingEventHandler, onframe) ADD(adddlg, ICoreWebView2ScriptDialogOpeningEventHandler, ondlg) ADD(addwin, ICoreWebView2NewWindowRequestedEventHandler, onwin) ADD(addfail, ICoreWebView2ProcessFailedEventHandler, onfail) ADD(addkey, ICoreWebView2AcceleratorKeyPressedEventHandler, onkey)
static HRESULT STDMETHODCALLTYPE setput(void *t, BOOL v) { return S_OK; }
static HRESULT STDMETHODCALLTYPE setdlg(void *t, BOOL v) { LOG("own dialogs %s", v ? "on" : "off"); return S_OK; }
static HRESULT STDMETHODCALLTYPE getset(void *t, ICoreWebView2Settings **s) { up(&set); *s = (void *)&set; return S_OK; }
static HRESULT STDMETHODCALLTYPE pid(void *t, UINT32 *v) { *v = GetCurrentProcessId() == 0; char *e = getenv("WV2PID"); *v = e ? atoi(e) : 0; return S_OK; }
static HRESULT STDMETHODCALLTYPE level(void *t, COREWEBVIEW2_MEMORY_USAGE_TARGET_LEVEL v) { LOG("memory level %d", v); return S_OK; }
/* ---- the controller ---- */
static HRESULT STDMETHODCALLTYPE bounds(void *t, RECT r) { here("put_Bounds"); LOG("bounds %ld %ld %ld %ld", r.left, r.top, r.right, r.bottom); if (r.right <= r.left || r.bottom <= r.top) WRONG("empty bounds"); MoveWindow(((Ctl *)t)->w, r.left, r.top, r.right - r.left, r.bottom - r.top, 1); return S_OK; }
static HRESULT STDMETHODCALLTYPE visible(void *t, BOOL v) { LOG("visible %d", v); ((Ctl *)t)->visible = v; ShowWindow(((Ctl *)t)->w, v ? SW_SHOWNA : SW_HIDE); return S_OK; }
static double zoom; static HRESULT STDMETHODCALLTYPE scale(void *t, double v) { LOG("scale %g", v); if (v < 0.2 || v > 8) WRONG("a strange scale"); zoom = v; return S_OK; }
static HRESULT STDMETHODCALLTYPE detect(void *t, BOOL v) { LOG("monitor scale %s", v ? "followed" : "ignored"); return S_OK; }
static HRESULT STDMETHODCALLTYPE moved(void *t) { return S_OK; }
static HRESULT STDMETHODCALLTYPE closing(void *t) { Ctl *c = t; LOG("closed"); if (c->closed++) WRONG("closed twice"); DestroyWindow(c->w); nev = 0; onnav = 0; ondlg = 0; onwin = 0; onkey = 0; onfail = 0; onframe = 0; npast = at = 0; strcpy(url, "about:blank"); return S_OK; }
static HRESULT STDMETHODCALLTYPE getview(void *t, ICoreWebView2 **v) { up(&view); *v = (void *)&view; return S_OK; }
static void key(int kind, UINT k, LPARAM l);
static HRESULT STDMETHODCALLTYPE kkind(void *t, COREWEBVIEW2_KEY_EVENT_KIND *v) { *v = ((NArgs *)t)->kind; return S_OK; } static HRESULT STDMETHODCALLTYPE kkey(void *t, UINT *v) { *v = ((NArgs *)t)->key; return S_OK; } static HRESULT STDMETHODCALLTYPE kl(void *t, INT *v) { *v = 1; return S_OK; } static HRESULT STDMETHODCALLTYPE kput(void *t, BOOL v) { ((NArgs *)t)->cancel = v; return S_OK; }
static void key(int kind, UINT k, LPARAM l) { static void *t[16]; ICoreWebView2AcceleratorKeyPressedEventArgsVtbl *v = (void *)t; for (int i = 0; i < 16; i++) t[i] = nope; v->get_KeyEventKind = (void *)kkind; v->get_VirtualKey = (void *)kkey; v->get_KeyEventLParam = (void *)kl; v->put_Handled = (void *)kput; NArgs a = { { t, 1 } }; a.kind = kind; a.key = k; if (onkey) onkey->lpVtbl->Invoke(onkey, (void *)ctl, (void *)&a); LOG("key %x %s", k, a.cancel ? "taken" : "for the page"); }
static HRESULT STDMETHODCALLTYPE wuri(void *t, LPWSTR *v) { *v = wid(((NArgs *)t)->u); return S_OK; } static HRESULT STDMETHODCALLTYPE whand(void *t, BOOL *v) { *v = 1; return S_OK; } static HRESULT STDMETHODCALLTYPE wput(void *t, BOOL v) { ((NArgs *)t)->cancel = v; return S_OK; }
static void popup(const char *u) { static void *t[16]; ICoreWebView2NewWindowRequestedEventArgsVtbl *v = (void *)t; for (int i = 0; i < 16; i++) t[i] = nope; v->get_Uri = (void *)wuri; v->get_IsUserInitiated = (void *)whand; v->put_Handled = (void *)wput; NArgs a = { { t, 1 }, u }; if (onwin) onwin->lpVtbl->Invoke(onwin, (void *)&view, (void *)&a); LOG("window %s: %s", u, a.cancel ? "taken" : "nobody"); if (!a.cancel) WRONG("a window of its own"); }
static LRESULT CALLBACK proc(HWND w, UINT m, WPARAM a, LPARAM l) {
    if (m == WM_APP) { Job *j = (Job *)l; j->f(j); free(j->a); free(j->b); free(j); return 0; }
    if (m == WM_PAINT && w != bell) { PAINTSTRUCT p; HDC d = BeginPaint(w, &p); RECT r; GetClientRect(w, &r); HBRUSH b = CreateSolidBrush(0x90d060); FillRect(d, &r, b); DeleteObject(b); char s[3000]; sprintf(s, "WebView2 stand-in\n%s\n%s\nscale %g, %ld x %ld", title, url, zoom, r.right, r.bottom); SetBkMode(d, 1); r.left += 10; r.top += 10; LPWSTR t = wid(s); DrawTextW(d, t, -1, &r, DT_WORDBREAK); CoTaskMemFree(t); FrameRect(d, &r, GetStockObject(BLACK_BRUSH)); EndPaint(w, &p); return 0; }
    if (m == WM_LBUTTONDOWN) { LOG("clicked at %d %d", (short)l, (short)(l >> 16)); SetFocus(w); if ((short)(l >> 16) > 200) starting("app123://authorize?code=42", 1); else event("Runtime.bindingCalled", "{\"name\":\"tinydroid_say\",\"payload\":\"ftext \",\"executionContextId\":2}"); return 0; }
    if (m == WM_RBUTTONDOWN) { popup("https://signin.example/fresh"); return 0; }
    if (m == WM_KEYDOWN || m == WM_KEYUP) { key(m == WM_KEYUP, a, l); return 0; }
    return DefWindowProcW(w, m, a, l); }
static void madectl(Job *j) { ICoreWebView2CreateCoreWebView2ControllerCompletedHandler *h = j->p; char *e = getenv("WV2FAIL"); if (e && !strcmp(e, "controller")) { h->lpVtbl->Invoke(h, 0x8007139f, 0); h->lpVtbl->Release(h); return; }
    ctl->w = CreateWindowExW(0, L"WV2Standin", L"", WS_CHILD, 0, 0, 10, 10, ctl->parent, 0, 0, 0); if (!ctl->w) WRONG("no window: %lu", GetLastError()); up(ctl); h->lpVtbl->Invoke(h, S_OK, (void *)ctl); h->lpVtbl->Release(h); if (down(ctl) < 1) WRONG("nobody has kept the controller"); }
static HRESULT STDMETHODCALLTYPE newctl(ICoreWebView2Environment *t, HWND w, ICoreWebView2CreateCoreWebView2ControllerCompletedHandler *h) { here("CreateCoreWebView2Controller"); LOG("controller in %p", w); if (!IsWindow(w)) WRONG("no such window"); ctl = calloc(1, sizeof *ctl); ctl->o.t = vctl; ctl->parent = w; h->lpVtbl->AddRef(h); later(madectl, h, 0, 0, 0); return S_OK; }
static HRESULT STDMETHODCALLTYPE version(ICoreWebView2Environment *t, LPWSTR *v) { *v = wid("141.0.3537.71 dev"); return S_OK; }
static void madeenv(Job *j) { ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler *h = j->p; char *e = getenv("WV2FAIL"); if (e && !strcmp(e, "environment")) h->lpVtbl->Invoke(h, 0x80070490, 0); else h->lpVtbl->Invoke(h, S_OK, (void *)&env); h->lpVtbl->Release(h); }
__declspec(dllexport) HRESULT STDMETHODCALLTYPE CreateWebViewEnvironmentWithOptionsInternal(BOOLEAN check, int kind, PCWSTR dir, IUnknown *o, ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler *h) {
    thread = GetCurrentThreadId(); char *d = utf(dir); LOG("environment %d %d %s", check, kind, d); if (GetFileAttributesW(dir) == INVALID_FILE_ATTRIBUTES) WRONG("the folder is not there"); APTTYPE a; APTTYPEQUALIFIER q; if (CoGetApartmentType(&a, &q) || a != APTTYPE_STA && a != APTTYPE_MAINSTA) WRONG("not a thread for COM with messages: %d", a);
    char *e = getenv("WV2FAIL"); if (e && !strcmp(e, "start")) return 0x80004005;
    if (o) { ICoreWebView2EnvironmentOptions *p = 0; if (o->lpVtbl->QueryInterface(o, &GOpt, (void **)&p) || !p) WRONG("options without their interface"); else { LPWSTR s = 0; p->lpVtbl->get_AdditionalBrowserArguments(p, &s); if (s) { char *u = utf(s); LOG("arguments %s", u); if (strstr(u, "no-sandbox") || strstr(u, "ignore-certificate")) WRONG("protection switched off"); CoTaskMemFree(s); } else WRONG("no arguments"); s = 0; p->lpVtbl->get_Language(p, &s); if (s) { LOG("language %ls", s); CoTaskMemFree(s); } s = 0; p->lpVtbl->get_TargetCompatibleBrowserVersion(p, &s); if (s) { LOG("version at least %ls", s); CoTaskMemFree(s); } BOOL b = 5; p->lpVtbl->get_AllowSingleSignOnUsingOSPrimaryAccount(p, &b); LOG("single sign-on %d", b); void *x = &p; if (p->lpVtbl->QueryInterface(p, &GCtl, &x) != E_NOINTERFACE || x) WRONG("options that say yes to everything"); p->lpVtbl->Release(p); } }
    WNDCLASSW c = { .lpfnWndProc = proc, .hInstance = GetModuleHandleW(0), .lpszClassName = L"WV2Standin", .hCursor = LoadCursorW(0, (LPCWSTR)IDC_ARROW) }; RegisterClassW(&c); if (!bell) bell = CreateWindowExW(0, L"WV2Standin", L"", 0, 0, 0, 0, 0, HWND_MESSAGE, 0, 0, 0);
    for (int i = 0; i < 200; i++) vview[i] = nope; for (int i = 0; i < 80; i++) vctl[i] = nope; for (int i = 0; i < 40; i++) vset[i] = venv[i] = nope;
    ICoreWebView2_19Vtbl *v = (void *)vview; v->QueryInterface = (void *)qview; v->AddRef = (void *)up; v->Release = (void *)down; v->get_Settings = (void *)getset; v->add_NavigationStarting = (void *)addnav; v->add_FrameNavigationStarting = (void *)addframe; v->add_ScriptDialogOpening = (void *)adddlg; v->add_ProcessFailed = (void *)addfail; v->add_NewWindowRequested = (void *)addwin; v->CallDevToolsProtocolMethod = call; v->GetDevToolsProtocolEventReceiver = receiver; v->get_BrowserProcessId = (void *)pid; v->put_MemoryUsageTargetLevel = (void *)level;
    ICoreWebView2Controller3Vtbl *k = (void *)vctl; k->QueryInterface = (void *)qctl; k->AddRef = (void *)up; k->Release = (void *)down; k->put_Bounds = (void *)bounds; k->put_IsVisible = (void *)visible; k->Close = (void *)closing; k->get_CoreWebView2 = (void *)getview; k->add_AcceleratorKeyPressed = (void *)addkey; k->put_RasterizationScale = (void *)scale; k->put_ShouldDetectMonitorScaleChanges = (void *)detect; k->NotifyParentWindowPositionChanged = (void *)moved;
    ICoreWebView2SettingsVtbl *s = (void *)vset; s->AddRef = (void *)up; s->Release = (void *)down; s->put_IsWebMessageEnabled = (void *)setput; s->put_AreDefaultScriptDialogsEnabled = (void *)setdlg; s->put_IsStatusBarEnabled = (void *)setput; s->put_AreDevToolsEnabled = (void *)setput; s->put_AreDefaultContextMenusEnabled = (void *)setput; s->put_AreHostObjectsAllowed = (void *)setput; s->put_IsZoomControlEnabled = (void *)setput;
    ICoreWebView2EnvironmentVtbl *n = (void *)venv; n->AddRef = (void *)up; n->Release = (void *)down; n->CreateCoreWebView2Controller = newctl; n->get_BrowserVersionString = version;
    view.o.t = vview; view.o.refs = 1; set.o.t = vset; set.o.refs = 1; env.t = venv; env.refs = 1; h->lpVtbl->AddRef(h); later(madeenv, h, 0, 0, 0); return S_OK; }
