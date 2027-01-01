// libmediandk, on a thread that Java knows nothing of: a video taken apart and decoded, each picture lighter than the one before.
typedef unsigned char u8; typedef unsigned u32; typedef long i64;
typedef struct { int off, size; i64 us; u32 flags; } info;
void *dlopen(const char *, int), *dlsym(void *, const char *);
int strcmp(const char *, const char *), strncmp(const char *, const char *, unsigned long);
int pthread_create(void *, void *, void *(*)(void *), void *), pthread_join(long, void **);
#define F(ret, name, ...) ret (*name)(__VA_ARGS__) = dlsym(m, #name); if (!name) return (void *)(1000l + __LINE__)
#define K(name) const char *name = *(const char **)dlsym(m, "AMEDIAFORMAT_KEY_" #name)
#define OK(x) do { if (!(x)) return (void *)(long)__LINE__; } while (0)
static struct { int fd; i64 off, len; } in;
static void *work(void *x) {
    void *m = dlopen("libmediandk.so", 2); OK(m);
    F(void *, AMediaExtractor_new, void); F(int, AMediaExtractor_setDataSourceFd, void *, int, i64, i64); F(unsigned long, AMediaExtractor_getTrackCount, void *); F(void *, AMediaExtractor_getTrackFormat, void *, unsigned long);
    F(int, AMediaExtractor_selectTrack, void *, unsigned long); F(i64, AMediaExtractor_readSampleData, void *, u8 *, unsigned long); F(i64, AMediaExtractor_getSampleTime, void *); F(_Bool, AMediaExtractor_advance, void *); F(int, AMediaExtractor_delete, void *); F(int, AMediaExtractor_seekTo, void *, i64, int);
    F(void *, AMediaFormat_new, void); F(_Bool, AMediaFormat_getInt32, void *, const char *, int *); F(_Bool, AMediaFormat_getInt64, void *, const char *, i64 *); F(_Bool, AMediaFormat_getString, void *, const char *, const char **); F(_Bool, AMediaFormat_getBuffer, void *, const char *, void **, unsigned long *);
    F(void, AMediaFormat_setInt32, void *, const char *, int); F(void, AMediaFormat_setFloat, void *, const char *, float); F(_Bool, AMediaFormat_getFloat, void *, const char *, float *); F(void, AMediaFormat_setString, void *, const char *, const char *); F(int, AMediaFormat_delete, void *); F(const char *, AMediaFormat_toString, void *);
    F(void *, AMediaCodec_createDecoderByType, const char *); F(void *, AMediaCodec_createCodecByName, const char *); F(int, AMediaCodec_getName, void *, char **); F(void, AMediaCodec_releaseName, void *, char *); F(int, AMediaCodec_configure, void *, void *, void *, void *, u32); F(int, AMediaCodec_start, void *); F(int, AMediaCodec_stop, void *); F(int, AMediaCodec_delete, void *);
    F(i64, AMediaCodec_dequeueInputBuffer, void *, i64); F(u8 *, AMediaCodec_getInputBuffer, void *, unsigned long, unsigned long *); F(int, AMediaCodec_queueInputBuffer, void *, unsigned long, i64, unsigned long, unsigned long, u32);
    F(i64, AMediaCodec_dequeueOutputBuffer, void *, info *, i64); F(u8 *, AMediaCodec_getOutputBuffer, void *, unsigned long, unsigned long *); F(int, AMediaCodec_releaseOutputBuffer, void *, unsigned long, _Bool); F(void *, AMediaCodec_getOutputFormat, void *);
    K(MIME); K(WIDTH); K(HEIGHT); K(DURATION); K(CSD_0); K(FRAME_RATE); K(ROTATION); K(BIT_RATE);
    OK(!strcmp(MIME, "mime") && !strcmp(CSD_0, "csd-0") && !strcmp(DURATION, "durationUs") && !strcmp(FRAME_RATE, "frame-rate") && !strcmp(BIT_RATE, "bitrate"));
    // a format of one's own
    void *f = AMediaFormat_new(); int w = 0, h = 0, turn = 0; float r = 0; const char *t = 0; i64 us = 0; OK(f);
    AMediaFormat_setInt32(f, WIDTH, 7); AMediaFormat_setFloat(f, FRAME_RATE, 29.5f); AMediaFormat_setString(f, MIME, "video/avc"); OK(AMediaFormat_getInt32(f, WIDTH, &w) && w == 7); OK(!AMediaFormat_getInt32(f, HEIGHT, &h)); OK(!AMediaFormat_getInt64(f, WIDTH, &us));
    OK(AMediaFormat_getFloat(f, FRAME_RATE, &r) && r == 29.5f); OK(AMediaFormat_getString(f, MIME, &t) && !strcmp(t, "video/avc")); OK(AMediaFormat_toString(f)[0]); OK(AMediaFormat_delete(f) == 0);
    void *e = AMediaExtractor_new(); OK(AMediaExtractor_setDataSourceFd(e, in.fd, in.off, in.len) == 0); OK(AMediaExtractor_getTrackCount(e) == 1);
    f = AMediaExtractor_getTrackFormat(e, 0); OK(f); OK(AMediaFormat_getInt32(f, WIDTH, &w) && AMediaFormat_getInt32(f, HEIGHT, &h) && w == 80 && h == 48); OK(AMediaFormat_getInt32(f, ROTATION, &turn) && (turn == 90 || turn == 270)); OK(AMediaFormat_getInt64(f, DURATION, &us) && us > 2900000);
    void *p = 0; unsigned long n = 0; OK(AMediaFormat_getBuffer(f, CSD_0, &p, &n) && n > 8 && ((u8 *)p)[3] == 1); OK(AMediaExtractor_selectTrack(e, 0) == 0);
    OK(!AMediaCodec_createCodecByName("OMX.not.there")); OK(AMediaFormat_getString(f, MIME, &t)); void *c = AMediaCodec_createDecoderByType(t); OK(c); char *name = 0; OK(AMediaCodec_getName(c, &name) == 0 && !strncmp(name, "OMX.", 4)); AMediaCodec_releaseName(c, name);
    OK(AMediaCodec_configure(c, f, 0, 0, 0) == 0); OK(AMediaCodec_start(c) == 0); OK(AMediaFormat_delete(f) == 0);
    int got = 0, end = 0, last = -1; i64 before = -1;
    for (int k = 0; k < 2000 && !end; k++) {
        i64 i = AMediaCodec_dequeueInputBuffer(c, 2000);
        if (i >= 0) { u8 *b = AMediaCodec_getInputBuffer(c, i, &n); OK(b && n > 100); i64 z = AMediaExtractor_readSampleData(e, b, n), at = AMediaExtractor_getSampleTime(e); OK(AMediaCodec_queueInputBuffer(c, i, 0, z < 0 ? 0 : z, z < 0 ? 0 : at, z < 0 ? 4 : 0) == 0); if (z >= 0) AMediaExtractor_advance(e); }
        info o; i = AMediaCodec_dequeueOutputBuffer(c, &o, 2000);
        if (i == -2) { f = AMediaCodec_getOutputFormat(c); OK(AMediaFormat_getInt32(f, WIDTH, &w) && w == 80); AMediaFormat_delete(f); }
        if (i < 0) continue;
        if (o.size > 0) { u8 *b = AMediaCodec_getOutputBuffer(c, i, &n); OK(b && n == 80 * 48 * 3 / 2 && o.size == (int)n); int y = b[80 * 24 + 60]; OK(b[80 * 24 + 10] < 24); OK(y > last); OK(o.us > before); last = y; before = o.us; got++; }
        end = o.flags & 4; OK(AMediaCodec_releaseOutputBuffer(c, i, 0) == 0);
    }
    OK(got == 30); OK(AMediaCodec_stop(c) == 0); OK(AMediaCodec_delete(c) == 0); OK(AMediaExtractor_seekTo(e, 1500000, 0) == 0 && AMediaExtractor_getSampleTime(e) == 1000000); OK(AMediaExtractor_delete(e) == 0);
    return 0;
}
// The same video into an AImageReader: a listener hears of each picture, and it is there as three planes and as a hardware buffer
static volatile int heard; static void hear(void *x, void *r) { if (*(int *)x == 7) heard++; }
int usleep(u32);
static void *pictures(void *x) {
    void *m = dlopen("libmediandk.so", 2); OK(m);
    F(void *, AMediaExtractor_new, void); F(int, AMediaExtractor_setDataSourceFd, void *, int, i64, i64); F(void *, AMediaExtractor_getTrackFormat, void *, unsigned long); F(int, AMediaExtractor_selectTrack, void *, unsigned long);
    F(i64, AMediaExtractor_readSampleData, void *, u8 *, unsigned long); F(i64, AMediaExtractor_getSampleTime, void *); F(_Bool, AMediaExtractor_advance, void *); F(int, AMediaExtractor_delete, void *);
    F(void *, AMediaCodec_createDecoderByType, const char *); F(int, AMediaCodec_configure, void *, void *, void *, void *, u32); F(int, AMediaCodec_start, void *); F(int, AMediaCodec_delete, void *); F(int, AMediaFormat_delete, void *);
    F(i64, AMediaCodec_dequeueInputBuffer, void *, i64); F(u8 *, AMediaCodec_getInputBuffer, void *, unsigned long, unsigned long *); F(int, AMediaCodec_queueInputBuffer, void *, unsigned long, i64, unsigned long, unsigned long, u32);
    F(i64, AMediaCodec_dequeueOutputBuffer, void *, info *, i64); F(int, AMediaCodec_releaseOutputBuffer, void *, unsigned long, _Bool);
    F(int, AImageReader_newWithUsage, int, int, int, unsigned long, int, void **); F(int, AImageReader_getWindow, void *, void **); F(int, AImageReader_setImageListener, void *, void *); F(int, AImageReader_acquireNextImage, void *, void **); F(void, AImageReader_delete, void *);
    F(int, AImage_getWidth, void *, int *); F(int, AImage_getNumberOfPlanes, void *, int *); F(int, AImage_getPlaneRowStride, void *, int, int *); F(int, AImage_getPlaneData, void *, int, u8 **, int *); F(int, AImage_getHardwareBuffer, void *, void **); F(void, AImage_delete, void *);
    void *r = 0, *w = 0, *p = (void *)1; int seven = 7, got = 0, last = -1, fed = 0; struct { void *x; void *f; } l = { &seven, hear }; heard = 0;
    OK(AImageReader_newWithUsage(80, 48, 0x23, 3, 3, &r) == 0 && r); OK(AImageReader_getWindow(r, &w) == 0 && w); OK(AImageReader_setImageListener(r, &l) == 0); OK(AImageReader_acquireNextImage(r, &p) == -30001 && !p);
    void *e = AMediaExtractor_new(); OK(AMediaExtractor_setDataSourceFd(e, in.fd, in.off, in.len) == 0); void *f = AMediaExtractor_getTrackFormat(e, 0); AMediaExtractor_selectTrack(e, 0);
    void *c = AMediaCodec_createDecoderByType("video/avc"); OK(c && AMediaCodec_configure(c, f, w, 0, 0) == 0 && AMediaCodec_start(c) == 0); AMediaFormat_delete(f);
    for (int k = 0; k < 4000 && got < 10; k++) {
        i64 i = AMediaCodec_dequeueInputBuffer(c, 1000);
        if (i >= 0) { unsigned long n; u8 *b = AMediaCodec_getInputBuffer(c, i, &n); i64 z = AMediaExtractor_readSampleData(e, b, n), at = AMediaExtractor_getSampleTime(e); AMediaCodec_queueInputBuffer(c, i, 0, z < 0 ? 0 : z, z < 0 ? 0 : at, z < 0 ? 4 : 0); AMediaExtractor_advance(e); }
        info o; i = AMediaCodec_dequeueOutputBuffer(c, &o, 1000);
        if (i >= 0) { AMediaCodec_releaseOutputBuffer(c, i, o.size > 0); fed++; }
        while (AImageReader_acquireNextImage(r, &p) == 0) {
            int n = 0, row = 0, len = 0; u8 *y = 0; void *h = 0; OK(AImage_getWidth(p, &n) == 0 && n == 80); OK(AImage_getNumberOfPlanes(p, &n) == 0 && n == 3); OK(AImage_getPlaneRowStride(p, 0, &row) == 0 && row >= 80);
            OK(AImage_getPlaneData(p, 0, &y, &len) == 0 && len >= row * 47 + 80); OK(y[row * 24 + 60] > last); last = y[row * 24 + 60]; OK(AImage_getHardwareBuffer(p, &h) == 0 && h); AImage_delete(p); got++;
        }
    }
    OK(got == 10); for (int k = 0; k < 200 && !heard; k++) usleep(5000);
    OK(heard); AMediaCodec_delete(c); AMediaExtractor_delete(e); AImageReader_delete(r); return 0;
}
/** 0, or the line that is wrong */
int Java_id_tinydroid_suite_Sound_ndk(void **env, void *cls, int fd, i64 off, i64 len) { in.fd = fd; in.off = off; in.len = len; long t; void *r = (void *)1; if (pthread_create(&t, 0, work, 0)) return -1; pthread_join(t, &r); return (int)(long)r; }
int Java_id_tinydroid_suite_Sound_pictureNdk(void **env, void *cls, int fd, i64 off, i64 len) { in.fd = fd; in.off = off; in.len = len; long t; void *r = (void *)1; if (pthread_create(&t, 0, pictures, 0)) return -1; pthread_join(t, &r); return (int)(long)r; }
