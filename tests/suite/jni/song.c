// OpenSL ES from native code, as games use it: players for a part of an open file and for a path.
// The interfaces of OpenSL ES are tables of functions; only the places that are used here are named.
typedef unsigned u32;
typedef struct { int p[10]; } mutex;
typedef struct { unsigned count; int r[3]; } sem;
struct time { long s, ns; };
typedef u32 (**tab)();
int sem_init(sem *, int, unsigned), sem_post(sem *), sem_timedwait(sem *, const struct time *), clock_gettime(int, struct time *), usleep(unsigned);
void *dlopen(const char *, int), *dlsym(void *, const char *);

static sem done;
static void event(void *p, void *context, u32 what) { if (what & 1) sem_post(&done); }
static int play(tab *engine, tab *mix, void *source, void *type, void *lib, int ms) {
    void *src[2] = { source, type }; struct { u32 kind; void *mix; } out = { 4, mix }; void *sink[2] = { &out, 0 };
    void *ids[2] = { *(void **)dlsym(lib, "SL_IID_PLAY"), *(void **)dlsym(lib, "SL_IID_SEEK") }; u32 need[2] = { 1, 1 };
    tab *o = 0, *p = 0, *s = 0; u32 length = 0, at = 0;
    if ((*engine)[2](engine, &o, src, sink, 2, ids, need) != 0 || !o) return 1;
    if ((*o)[0](o, 0) != 0) return 2;
    if ((*o)[3](o, ids[0], &p) != 0 || (*o)[3](o, ids[1], &s) != 0) return 3;
    if ((*p)[2](p, &length) != 0 || (int)length < ms - 60 || (int)length > ms + 60) return 4;
    sem_init(&done, 0, 0); (*p)[4](p, event, 0); (*p)[5](p, 1);
    if ((*p)[0](p, 3) != 0) return 5;
    struct time a, b, till; clock_gettime(1, &a); clock_gettime(0, &till); till.s += 5;
    usleep(200000); (*p)[3](p, &at); if (at < 80 || at > 400) return 6;
    if (sem_timedwait(&done, &till) != 0) return 7;
    clock_gettime(1, &b); long t = (b.s - a.s) * 1000 + (b.ns - a.ns) / 1000000; if (t < ms - 150 || t > ms + 500) return 8;
    // the last quarter again, and then without an end
    (*p)[0](p, 1); if ((*s)[0](s, ms * 3 / 4, 1) != 0) return 9;
    (*p)[0](p, 3); clock_gettime(0, &till); till.s += 5; if (sem_timedwait(&done, &till) != 0) return 10;
    (*p)[0](p, 1); (*s)[1](s, 1, 0, 0xffffffff); (*s)[0](s, 0, 1); (*p)[0](p, 3); usleep(ms * 1300); u32 state = 0; (*p)[1](p, &state); if (state != 3) return 11;
    (*p)[0](p, 1); (*o)[6](o);
    return 0;
}
// The same file once more, but into buffers of our own: that is how engines get at the samples of their sounds.
static short room[4][2048]; static int full, loud;
static void filled(tab *q, void *context) { short *b = room[full++ & 3]; for (int i = 0; i < 2048; i++) if (b[i] > 500 || b[i] < -500) loud++; (*q)[0](q, b, (u32)sizeof room[0]); }
static int decode(tab *engine, void *source, void *type, void *lib, int ms) {
    void *src[2] = { source, type }; struct { u32 kind, n; } out = { 0x800007bd, 4 }; u32 pcm[7] = { 2, 2, 44100000, 16, 16, 3, 2 }; void *sink[2] = { &out, pcm };
    void *ids[3] = { *(void **)dlsym(lib, "SL_IID_ANDROIDSIMPLEBUFFERQUEUE"), *(void **)dlsym(lib, "SL_IID_PREFETCHSTATUS"), *(void **)dlsym(lib, "SL_IID_METADATAEXTRACTION") }; u32 need[3] = { 1, 1, 1 };
    tab *o = 0, *p = 0, *q = 0, *f = 0, *m = 0; u32 state = 0, n = 0, rate = 0, ch = 0;
    if ((*engine)[2](engine, &o, src, sink, 3, ids, need) != 0 || !o || (*o)[0](o, 0) != 0) return 20;
    if ((*o)[3](o, *(void **)dlsym(lib, "SL_IID_PLAY"), &p) != 0 || (*o)[3](o, ids[0], &q) != 0 || (*o)[3](o, ids[1], &f) != 0 || (*o)[3](o, ids[2], &m) != 0) return 21;
    (*p)[0](p, 2); if ((*f)[0](f, &state) != 0 || state != 2) return 22;
    if ((*m)[0](m, &n) != 0 || n == 0) return 23;
    for (u32 i = 0; i < n; i++) {
        char k[96]; u32 v[16], a = 0, b = 0;
        if ((*m)[1](m, i, &a) != 0 || a > sizeof k || (*m)[2](m, i, a, k) != 0 || (*m)[3](m, i, &b) != 0 || b > sizeof v || (*m)[4](m, i, b, v) != 0) return 24;
        // AndroidPcmFormatNumChannels, AndroidPcmFormatSampleRate
        if (k[40] == 'N') ch = v[6]; else if (k[40] == 'S') rate = v[6];
    }
    if (ch < 1 || ch > 2 || rate < 8000 || rate > 48000) return 25;
    full = loud = 0; sem_init(&done, 0, 0); (*p)[4](p, event, 0); (*p)[5](p, 1); (*q)[3](q, filled, 0);
    for (int i = 0; i < 4; i++) if ((*q)[0](q, room[i], (u32)sizeof room[0]) != 0) return 26;
    struct time till; clock_gettime(0, &till); till.s += 5; (*p)[0](p, 3);
    if (sem_timedwait(&done, &till) != 0) return 27;
    long t = full * 2048L / ch * 1000 / rate;
    (*p)[0](p, 1); (*o)[6](o);
    return t < ms - 60 || t > ms + 120 ? 28 : loud == 0 ? 29 : 0;
}
int Java_id_tinydroid_suite_Native_song(void **env, void *c, int fd, long off, long len, void *path, int ms) {
    void *lib = dlopen("libOpenSLES.so", 2); if (!lib) return 100;
    u32 (*create)() = dlsym(lib, "slCreateEngine"); tab *o = 0, *e = 0, *mix = 0;
    if (create(&o, 0, 0, 0, 0, 0) != 0 || (*o)[0](o, 0) != 0 || (*o)[3](o, *(void **)dlsym(lib, "SL_IID_ENGINE"), &e) != 0) return 101;
    if ((*e)[7](e, &mix, 0, 0, 0) != 0 || (*mix)[0](mix, 0) != 0) return 102;
    struct { u32 kind; int fd; long off, len; } part = { 0x800007bc, fd, off, len }; struct { u32 kind; const char *type; u32 box; } any = { 1, 0, 1 };
    struct { u32 kind; const char *path; } file = { 1, path ? ((const char *(*)(void *, void *, void *))((void **)*env)[169])(env, path, 0) : 0 };
    int r = play(e, mix, path ? (void *)&file : (void *)&part, &any, lib, ms);
    if (r == 0) r = decode(e, path ? (void *)&file : (void *)&part, &any, lib, ms);
    (*mix)[6](mix); (*o)[6](o);
    return r;
}
