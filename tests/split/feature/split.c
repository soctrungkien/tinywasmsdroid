// what native code finds in the parts of an app: through the asset manager, and as games do it, in the files themselves
#include <stddef.h>
typedef struct AAssetManager AAssetManager; typedef struct AAsset AAsset; typedef struct AAssetDir AAssetDir;
AAssetManager *AAssetManager_fromJava(void *env, void *obj);
AAsset *AAssetManager_open(AAssetManager *, const char *, int); int AAsset_read(AAsset *, void *, size_t); long AAsset_getLength64(AAsset *); long AAsset_seek64(AAsset *, long, int); const void *AAsset_getBuffer(AAsset *); void AAsset_close(AAsset *); int AAsset_openFileDescriptor64(AAsset *, long *, long *);
AAssetDir *AAssetManager_openDir(AAssetManager *, const char *); const char *AAssetDir_getNextFileName(AAssetDir *); void AAssetDir_close(AAssetDir *);
int open(const char *, int, ...); long pread64(int, void *, size_t, long); int close(int); void *mmap64(void *, size_t, int, int, int, long); int munmap(void *, size_t);

int Java_id_tinydroid_split_Split_three(void *env, void *cls) { return 3; }
static const char *text(void *env, void *s) { return (*(const char *(***)(void *, void *, void *))env)[169](env, s, 0); }
static long sum(const unsigned char *p, long n) { long s = 0; while (n-- > 0) s = s * 31 + *p++ & 0xffffffff; return s; }
/// A file by the asset manager: 0 read piece by piece, 1 as one block, 2 through a descriptor (what is packed has none), 3 mapped into memory
long Java_id_tinydroid_split_Split_content(void *env, void *cls, void *am, void *name, int how) {
    AAsset *a = AAssetManager_open(AAssetManager_fromJava(env, am), text(env, name), how ? 3 : 2);
    if (!a) return -1;
    long n = AAsset_getLength64(a), at = 0, r = -2;
    if (how == 0) { static unsigned char b[1000]; int k; r = 0; while ((k = AAsset_read(a, b, sizeof b)) > 0) for (int i = 0; i < k; i++) r = r * 31 + b[i] & 0xffffffff; if (AAsset_seek64(a, 0, 0) != 0) r = -3; }
    else if (how == 1) { const void *p = AAsset_getBuffer(a); if (p) r = sum(p, n); }
    else {
        int fd = AAsset_openFileDescriptor64(a, &at, &n);
        if (fd < 0) r = -4;
        else if (how == 2) { static unsigned char b[70000]; long k = pread64(fd, b, n < (long)sizeof b ? n : sizeof b, at); r = k == n ? sum(b, n) : -5; close(fd); }
        else { long off = at & 4095; unsigned char *p = mmap64(0, n + off, 1, 2, fd, at - off); close(fd); if (p == (void *)-1) r = -6; else { r = sum(p + off, n); munmap(p, n + off); } }
    }
    AAsset_close(a);
    return r;
}
/// How many files there are in a folder
int Java_id_tinydroid_split_Split_many(void *env, void *cls, void *am, void *name) { AAssetDir *d = AAssetManager_openDir(AAssetManager_fromJava(env, am), text(env, name)); int n = 0; while (AAssetDir_getNextFileName(d)) n++; AAssetDir_close(d); return n; }
/// The first bytes of a file that native code opens by its path
long Java_id_tinydroid_split_Split_files(void *env, void *cls, void *path) { int fd = open(text(env, path), 0); unsigned b = 0; if (fd < 0) return -1; pread64(fd, &b, 4, 0); close(fd); return b; }
