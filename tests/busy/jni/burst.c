// The native half of the scene "burst" (Burst.java), like the libraries of a social app: a thread that waits in epoll for a socket, takes packets out of it,
// deciphers them with the instructions for that and tells Java every few packets; and two that compute half a ms when it has something for them, and sleep on a futex.
typedef unsigned char u8; typedef unsigned int u32; typedef unsigned long u64; typedef long i64;
int pthread_create(u64 *, void *, void *(*)(void *), void *), socket(int, int, int), connect(int, void *, int), epoll_create1(int), epoll_ctl(int, int, int, void *), epoll_wait(int, void *, int, int), prctl(int, ...), fcntl(int, int, ...), *__errno(void), close(int);
i64 recvmsg(int, void *, int), syscall(long, ...); int clock_gettime(int, void *);
struct iov { void *p; u64 n; }; struct msg { void *name; u32 nl; struct iov *v; u64 n; void *c; u64 cn; int f; };
#define PACKET 4096
#define LINE 256
static u8 key[11][16] __attribute__((aligned(16))), keep[3][PACKET + 32] __attribute__((aligned(16)));
static void *vm, *cls, *heard; static int door, half, unit; static volatile int over;
static i64 now(void) { i64 t[2]; clock_gettime(1, t); return t[0] * 1000000000 + t[1]; }
// so many times the whole packet, AES-128
static void decipher(u8 *b, int times) {
    while (times-- > 0) for (int i = 0; i < PACKET; i += 64) {
        u8 *p = b + i;
        __asm__ volatile(".arch_extension aes\n ld1 {v0.16b-v3.16b}, [%0]\n mov x9, %1\n mov w10, #9\n"
            "1: ld1 {v4.16b}, [x9], #16\n aesd v0.16b, v4.16b\n aesimc v0.16b, v0.16b\n aesd v1.16b, v4.16b\n aesimc v1.16b, v1.16b\n aesd v2.16b, v4.16b\n aesimc v2.16b, v2.16b\n aesd v3.16b, v4.16b\n aesimc v3.16b, v3.16b\n subs w10, w10, #1\n b.ne 1b\n"
            "ld1 {v4.16b, v5.16b}, [x9]\n aesd v0.16b, v4.16b\n eor v0.16b, v0.16b, v5.16b\n aesd v1.16b, v4.16b\n eor v1.16b, v1.16b, v5.16b\n aesd v2.16b, v4.16b\n eor v2.16b, v2.16b, v5.16b\n aesd v3.16b, v4.16b\n eor v3.16b, v3.16b, v5.16b\n st1 {v0.16b-v3.16b}, [%0]\n"
            :: "r"(p), "r"(key) : "x9", "x10", "v0", "v1", "v2", "v3", "v4", "v5", "memory", "cc");
    }
}
// a queue for the two: how many jobs were ever put there and taken, and how long the oldest one waited
static volatile u32 put, taken, ready; static i64 since[LINE]; static volatile i64 packets, jobs, late, wait, worst;
static void *pool(void *x) {
    int k = (int)(i64)x; prctl(15, k ? "pool1" : "pool0");
    for (;;) {
        u32 t = taken, p = put;
        if (over) return 0;
        if (t == p) { syscall(98, &put, 128, p, 0, 0, 0); continue; }
        i64 at = since[t % LINE];
        if (!__sync_bool_compare_and_swap(&taken, t, t + 1)) continue;
        decipher(keep[1 + k], half);
        i64 w = now() - at; __sync_fetch_and_add(&jobs, 1); __sync_fetch_and_add(&wait, w); if (w > worst) worst = w;
        // (with two of them the last one may be done before the one before it; half a ms more or less is all the same)
        __sync_fetch_and_add(&ready, 1); syscall(98, &ready, 129, 99, 0, 0, 0);
    }
}
static void *net(void *x) {
    void **e = 0; ((int (**)(void *, void ***, void *))*(void **)vm)[4](vm, &e, 0);
    void (*call)(void **, void *, void *, ...) = ((void **)*e)[141];
    int s = socket(2, 1, 0), ep = epoll_create1(0), have = 0; i64 n = 0;
    struct { unsigned short f, port; u8 ip[4]; u8 z[8]; } a = { 2, (unsigned short)(door >> 8 & 255 | door << 8), { 127, 0, 0, 1 } };
    if (connect(s, &a, 16)) { packets = -1; return 0; }
    prctl(15, "network"); fcntl(s, 4, 04000);
    struct { u32 ev; u32 pad; u64 d; } ev = { 1, 0, 7 }, got[4]; epoll_ctl(ep, 1, s, &ev);
    while (!over) {
        if (epoll_wait(ep, got, 4, 500) <= 0) continue;
        for (;;) {
            struct iov v = { keep[0] + have, PACKET - have }; struct msg m = { 0, 0, &v, 1, 0, 0, 0 };
            i64 r = recvmsg(s, &m, 0x40);
            if (r == 0) { over = 1; break; }
            if (r < 0) break;
            if ((have += r) < PACKET) continue;
            have = 0;
            // from 0.3 to 1 ms
            i64 sent = *(i64 *)keep[0]; decipher(keep[0], unit * (3 + n * 5 % 8) / 10);
            i64 w = now() - sent; if (w > late) late = w;
            packets = ++n;
            { u32 at = __sync_fetch_and_add(&put, 1); since[at % LINE] = now(); } syscall(98, &put, 129, 1, 0, 0, 0);
            if (n % 4 == 0) call(e, cls, heard, (int)n);
        }
    }
    close(s); close(ep); ready += 1 << 20; syscall(98, &ready, 129, 99, 0, 0, 0); put++; syscall(98, &put, 129, 99, 0, 0, 0);
    ((int (**)(void *))*(void **)vm)[5](vm);
    return 0;
}
// how often a packet has to be deciphered so that it takes a ms; to be asked while nobody else does anything
int Java_id_tinydroid_busy_Burst_measure(void **e, void *c) {
    for (int i = 0; i < 176; i++) key[0][i] = i * 37;
    i64 best = 1l << 60; for (int i = 0; i < 40; i++) { i64 t = now(); decipher(keep[0], 40); t = now() - t; if (t < best) best = t; }
    return unit = 40000000 / best + 1;
}
void Java_id_tinydroid_busy_Burst_start(void **e, void *c, int port) {
    ((int (**)(void **, void **))*e)[219](e, &vm); cls = ((void *(**)(void **, void *))*e)[21](e, c);
    heard = ((void *(**)(void **, void *, const char *, const char *))*e)[113](e, c, "listen", "(I)V");
    door = port; half = unit / 2; u64 t;
    pthread_create(&t, 0, net, 0); pthread_create(&t, 0, pool, 0); pthread_create(&t, 0, pool, (void *)1);
}
void Java_id_tinydroid_busy_Burst_done(void **e, void *c) { over = 1; }
// What a picture needs is made by the two, and comes behind what they have to do already: the main thread waits until it is there.
void Java_id_tinydroid_busy_Burst_await(void **e, void *c) {
    u32 at = __sync_fetch_and_add(&put, 1), t; since[at % LINE] = now(); syscall(98, &put, 129, 1, 0, 0, 0);
    while (!over && (int)((t = ready) - at) <= 0) syscall(98, &ready, 128, t, 0, 0, 0);
}
// packets, jobs, the longest that a packet waited, and what a job waited on the average and at most (its own work included), since the last question
void Java_id_tinydroid_busy_Burst_results(void **e, void *c, void *a) {
    i64 v[5] = { packets, jobs, late, jobs ? wait / jobs : 0, worst }; late = worst = 0;
    ((void (**)(void **, void *, int, int, i64 *))*e)[212](e, a, 0, 5, v);
}
