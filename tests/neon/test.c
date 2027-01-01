// Decode a clip or a photo from a file, some times over, and say how long that took and what came out. The same source is built for this computer, too (neon.sh), and
// both have to say the same about the pictures.
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <pthread.h>
#include <unistd.h>
#include "dav1d/dav1d.h"
#include "wels/codec_api.h"
#include "webp/decode.h"

static double now(int clock) { struct timespec t; clock_gettime(clock, &t); return t.tv_sec * 1e3 + t.tv_nsec / 1e6; }
static uint64_t sum;
static void plane(const uint8_t *p, long stride, int w, int h) { for (; h-- > 0; p += stride) { int x = 0; for (; x + 8 <= w; x += 8) { uint64_t v; memcpy(&v, p + x, 8); sum = (sum ^ v) * 0x9e3779b97f4a7c15u; sum ^= sum >> 29; } for (; x < w; x++) sum = (sum ^ p[x]) * 0x100000001b3u; } }
static void nothing(const uint8_t *p, void *c) {}

static int took(Dav1dContext *c, int look) {
    Dav1dPicture p; int n = 0; memset(&p, 0, sizeof p);
    while (dav1d_get_picture(c, &p) == 0) { n++; if (look) { int z = p.p.bpc > 8 ? 2 : 1; for (int k = 0; k < 3; k++) plane(p.data[k], p.stride[k > 0], (k ? (p.p.w + 1) / 2 : p.p.w) * z, k ? (p.p.h + 1) / 2 : p.p.h); } dav1d_picture_unref(&p); }
    return n;
}
static int av1(const uint8_t *b, long len, int threads, int look) {
    Dav1dSettings s; Dav1dContext *c; int n = 0; long at = 32;
    dav1d_default_settings(&s); s.n_threads = threads; s.max_frame_delay = threads > 1 ? 2 : 1;
    if (dav1d_open(&c, &s)) return -1;
    while (at + 12 <= len) {
        uint32_t size; memcpy(&size, b + at, 4); at += 12; if (at + size > len) break;
        Dav1dData d; memset(&d, 0, sizeof d); dav1d_data_wrap(&d, b + at, size, nothing, 0); at += size;
        while (d.sz > 0) { int r = dav1d_send_data(c, &d); if (r < 0 && r != DAV1D_ERR(EAGAIN)) return -2; n += took(c, look); }
    }
    n += took(c, look); dav1d_close(&c); return n;
}
static int shown(uint8_t **p, SBufferInfo *i, int look) { if (i->iBufferStatus != 1) return 0; SSysMEMBuffer *m = &i->UsrData.sSystemBuffer; if (look) { plane(p[0], m->iStride[0], m->iWidth, m->iHeight); plane(p[1], m->iStride[1], m->iWidth / 2, m->iHeight / 2); plane(p[2], m->iStride[1], m->iWidth / 2, m->iHeight / 2); } return 1; }
static int avc(const uint8_t *b, long len, int threads, int look) {
    ISVCDecoder *d; SDecodingParam s; int n = 0; long at = 0; uint8_t *p[3]; SBufferInfo i;
    if (WelsCreateDecoder(&d)) return -1;
    memset(&s, 0, sizeof s); s.uiTargetDqLayer = 255; s.eEcActiveIdc = ERROR_CON_DISABLE; s.sVideoProperty.eVideoBsType = VIDEO_BITSTREAM_AVC;
    if (threads > 1) (*d)->SetOption(d, DECODER_OPTION_NUM_OF_THREADS, &threads);
    if ((*d)->Initialize(d, &s)) return -2;
    while (at < len) {
        long to = at + 3; while (to + 3 < len && (b[to] || b[to + 1] || b[to + 2] != 1)) to++; if (to + 3 >= len) to = len; else if (b[to - 1] == 0) to--;
        p[0] = p[1] = p[2] = 0; memset(&i, 0, sizeof i); if ((*d)->DecodeFrameNoDelay(d, b + at, to - at, p, &i)) return -3; n += shown(p, &i, look); at = to;
    }
    for (;;) { p[0] = p[1] = p[2] = 0; memset(&i, 0, sizeof i); (*d)->FlushFrame(d, p, &i); if (!shown(p, &i, look)) break; n++; }
    (*d)->Uninitialize(d); WelsDestroyDecoder(d); return n;
}
static int webp(const uint8_t *b, long len, int threads, int look) {
    int w, h; if (!WebPGetInfo(b, len, &w, &h)) return -1;
    for (int k = 0; k < 6; k++) { uint8_t *p = WebPDecodeRGBA(b, len, &w, &h); if (!p) return -2; if (look) plane(p, w * 4L, w * 4, h); WebPFree(p); }
    return 6;
}
// A feed: so many players, each with a decoder and a thread of its own, which has `per` threads itself. One plays half of the clip at 30 a second while the others wait with what they keep,
// then the next one does. The first one is released after its second turn, the others stay until everybody has rested for a while. Everybody has to see the same pictures as `av1`.
static uint64_t mix(uint64_t s, const uint8_t *p, long stride, int w, int h) { sum = s; plane(p, stride, w, h); return sum; }
static struct feed { const uint8_t *b; long len; int players, per, half; volatile int turn, over; } F;
static struct player { pthread_t t; Dav1dContext *c; long at; int n; uint64_t sum; double all, worst, first, late; } P[16];
static int show(struct player *p) {
    Dav1dPicture q; memset(&q, 0, sizeof q); if (dav1d_get_picture(p->c, &q)) return 0;
    int z = q.p.bpc > 8 ? 2 : 1; for (int k = 0; k < 3; k++) p->sum = mix(p->sum, q.data[k], q.stride[k > 0], (k ? (q.p.w + 1) / 2 : q.p.w) * z, k ? (q.p.h + 1) / 2 : q.p.h);
    dav1d_picture_unref(&q); p->n++; return 1;
}
static void picture(struct player *p) {
    int n = p->n;
    while (p->n == n && p->at + 12 <= F.len) {
        uint32_t size; memcpy(&size, F.b + p->at, 4); Dav1dData d; memset(&d, 0, sizeof d); dav1d_data_wrap(&d, F.b + p->at + 12, size, nothing, 0); p->at += 12 + size;
        while (d.sz > 0) { int r = dav1d_send_data(p->c, &d); if (r < 0 && r != DAV1D_ERR(EAGAIN)) return; show(p); }
    }
    while (p->n == n && show(p)) {}
}
static void *play(void *x) {
    struct player *p = x; int me = p - P;
    for (int round = 0; round < 2; round++) {
        while (F.turn != round * F.players + me) usleep(10000);
        double t = now(CLOCK_MONOTONIC);
        for (int k = 0; k < F.half; k++) {
            double a = now(CLOCK_MONOTONIC); picture(p); double b = now(CLOCK_MONOTONIC), d = b - a;
            p->all += d; if (d > p->worst) p->worst = d; if (k < 5 && round) p->first += d / 5; if (d > 33) p->late++;
            t += 1000 / 30.; if (b < t) usleep((t - b) * 1000);
        }
        if (round && !me) dav1d_close(&p->c);
        F.turn++;
    }
    return 0;
}
static void feed(const uint8_t *b, long len, int players, int per, char *out, int room) {
    F.b = b; F.len = len; F.players = players; F.per = per; F.turn = 0; { uint32_t v; memcpy(&v, b + 24, 4); F.half = v / 2; } memset(P, 0, sizeof P);
    for (int k = 0; k < players; k++) {
        Dav1dSettings s; dav1d_default_settings(&s); s.n_threads = per; s.max_frame_delay = per > 1 ? 2 : 1; P[k].at = 32;
        if (dav1d_open(&P[k].c, &s) || pthread_create(&P[k].t, 0, play, &P[k])) { snprintf(out, room, "no player %d", k); return; }
    }
    double all = 0, worst = 0, first = 0, late = 0; int n = 0, same = 1;
    for (int k = 0; k < players; k++) { pthread_join(P[k].t, 0); all += P[k].all; first += P[k].first / players; late += P[k].late; n += P[k].n; if (P[k].worst > worst) worst = P[k].worst; same &= P[k].sum == P[0].sum && P[k].n == P[0].n; }
#ifdef __ANDROID__
    usleep(8000000);
#endif
    for (int k = 1; k < players; k++) dav1d_close(&P[k].c);
    snprintf(out, room, "%d players: %d pictures, sum %016lx, %.2f ms each, %.1f at most, %.2f after a pause, %d late%s", players, P[0].n, (unsigned long)P[0].sum, all / n, worst, first, (int)late, same ? "" : ", NOT THE SAME");
}
// `times` passes; the first one looks at the pictures, the time is that of the others together
void test(const char *path, int threads, int times, char *out, int room) {
    FILE *f = fopen(path, "rb"); if (!f) { snprintf(out, room, "cannot open %s", path); return; }
    fseek(f, 0, SEEK_END); long len = ftell(f); fseek(f, 0, SEEK_SET); uint8_t *b = malloc(len + 64); memset(b + len, 0, 64); len = fread(b, 1, len, f); fclose(f);
    const char *e = strrchr(path, '.'); int (*how)(const uint8_t *, long, int, int) = !strcmp(e, ".ivf") ? av1 : !strcmp(e, ".264") ? avc : webp;
    // (negative: a feed with so many players, and `times` threads for each)
    if (threads < 0) { char o[300]; feed(b, len, -threads, times, o, sizeof o); snprintf(out, room, "%s %s", strrchr(path, '/') + 1, o); free(b); return; }
    sum = 0; double t0 = now(CLOCK_MONOTONIC); int n = how(b, len, threads, 1), m = 0; double t1 = now(CLOCK_MONOTONIC), c1 = now(CLOCK_PROCESS_CPUTIME_ID);
    for (int k = 1; k < times; k++) m += how(b, len, threads, 0);
    double t2 = now(CLOCK_MONOTONIC), c2 = now(CLOCK_PROCESS_CPUTIME_ID); free(b); if (!m) m = 1;
    snprintf(out, room, "%s %d threads: %d pictures, sum %016lx, first %.2f ms each, then %.2f ms each, %.2f ms of work", strrchr(path, '/') + 1, threads, n, (unsigned long)sum, (t1 - t0) / (n > 0 ? n : 1), (t2 - t1) / m, (c2 - c1) / m);
}
#ifdef __ANDROID__
#define JNI(ret, n, ...) ((ret (*)(void *, ##__VA_ARGS__))((void **)*env)[n])
void *Java_id_tinydroid_neon_Neon_test(void **env, void *cls, void *path, int threads, int times) {
    const char *p = JNI(const char *, 169, void *, void *)(env, path, 0); char o[400]; test(p, threads, times, o, sizeof o);
    JNI(void, 170, void *, const char *)(env, path, p); return JNI(void *, 167, const char *)(env, o);
}
#else
int main(int n, char **a) { char o[400]; for (int k = 3; k < n; k++) { test(a[k], atoi(a[1]), atoi(a[2]), o, sizeof o); puts(o); } return 0; }
#endif
