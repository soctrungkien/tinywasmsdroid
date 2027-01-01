// Programs that native code starts, and terminals. No NDK needed: what it uses of Android's libc is declared here.
typedef unsigned long u64;
struct action { int flags; void (*fn)(int); u64 mask; void (*restorer)(void); };
struct time { long s, ns; };
struct termios { unsigned i, o, c, l; unsigned char line, key[19]; };
struct size { unsigned short rows, cols, x, y; };
int fork(void), vfork(void) __attribute__((returns_twice)), execve(const char *, char *const *, char *const *), execlp(const char *, const char *, ...), waitpid(int, int *, int), kill(int, int), pipe(int *), dup2(int, int), close(int), usleep(unsigned), system(const char *);
int open(const char *, int, ...), chdir(const char *), setsid(void), getpid(void), sigaction(int, const struct action *, struct action *), ioctl(int, int, ...), isatty(int), tcgetattr(int, struct termios *), tcsetattr(int, int, const struct termios *);
int posix_openpt(int), grantpt(int), unlockpt(int), ptsname_r(int, char *, u64), pclose(void *), strcmp(const char *, const char *), strncmp(const char *, const char *, u64), memcmp(const void *, const void *, u64), clock_gettime(int, struct time *);
int posix_spawnp(int *, const char *, const void *, const void *, char *const *, char *const *), ptrace(int, ...), pthread_create(long *, void *, void *(*)(void *), void *), pthread_join(long, void **);
long read(int, void *, u64), write(int, const void *, u64); u64 strlen(const char *); char *strstr(const char *, const char *), *getcwd(char *, u64); void *popen(const char *, const char *); char *fgets(char *, int, void *); void _exit(int); int *__errno(void); extern char **environ;
#define OK(x) do { n++; if (!(x)) return -n; } while (0)
int printf(const char *, ...), __cxa_atexit(void (*)(void *), void *, void *); void exit(int), abort(void), *calloc(u64, u64);
static volatile int rang;
static void bell(int s) { rang++; }
static int all(int fd, char *b, int n) { int k = 0, r; while (k < n - 1 && (r = read(fd, b + k, n - 1 - k)) > 0) k += r; b[k] = 0; return k; }
/** Reads until this has come. */
static int come(int fd, char *b, int n, const char *what) { int k = 0; b[0] = 0; while (k < n - 1 && !strstr(b, what)) { int r = read(fd, b + k, n - 1 - k); if (r <= 0) return 0; k += r; b[k] = 0; } return 1; }
static char *mine[] = { "ONE=five", 0 }; static volatile int own;
static void tidy(void *x) { ++*(int *)x; }
static int children(void) {
    int n = 0, p[2], s = 0, pid; char b[512], here[256]; volatile int kept = 7; struct action a = { 0, bell }, was;
    getcwd(here, sizeof here); int me = getpid(); rang = 0; sigaction(17, &a, &was);
    // the usual way: a pipe, another folder and environment; what the child does to its variables, descriptors and handlers is nothing to the parent
    pipe(p); pid = fork();
    if (pid == 0) { kept = 8; struct action no = { 0, (void (*)(int))0 }; sigaction(17, &no, 0); setsid(); dup2(p[1], 1); close(p[0]); close(p[1]); chdir("/system"); char *av[] = { "sh", "-c", "pwd; echo $ONE; exit 3", 0 }, *ev[] = { "ONE=two three", 0 }; execve("/system/bin/sh", av, ev); _exit(127); }
    OK(pid > 0 && kept == 7 && getpid() == me); close(p[1]);
    all(p[0], b, sizeof b); close(p[0]); OK(!strcmp(b, "/system\ntwo three\n")); getcwd(b, sizeof b); OK(!strcmp(b, here));
    OK(waitpid(pid, &s, 0) == pid && s == 3 << 8); OK(waitpid(pid, &s, 0) == -1 && *__errno() == 10);
    for (int i = 0; i < 5000 && !rang; i++) usleep(1000); OK(rang == 1);
    // a program that is not there, and a child that is none
    pid = fork(); if (pid == 0) { execlp("not-there", "not-there", (char *)0); _exit(*__errno() == 2 ? 44 : 1); } OK(waitpid(-1, &s, 0) == pid && s == 44 << 8);
    pid = vfork(); if (pid == 0) _exit(5); OK(waitpid(pid, &s, 0) == pid && s == 5 << 8);
    // what is left for the end of the app is not done at the end of a child, but what the child has printed comes out
    volatile int *done = calloc(1, 4); __cxa_atexit(tidy, (void *)done, 0); pipe(p); pid = fork(); if (pid == 0) { dup2(p[1], 1); execlp("not-there", "not-there", (char *)0); printf("not there"); exit(45); }
    close(p[1]); all(p[0], b, sizeof b); close(p[0]); OK(waitpid(pid, &s, 0) == pid && s == 45 << 8); OK(!*done && !strcmp(b, "not there"));
    pid = fork(); if (pid == 0) abort(); OK(waitpid(pid, &s, 0) == pid && s == 6);
    // one that goes on until somebody ends it
    pid = fork(); if (pid == 0) { execlp("sleep", "sleep", "100", (char *)0); _exit(127); }
    OK(waitpid(pid, &s, 1) == 0); OK(kill(pid, 0) == 0); OK(kill(pid, 15) == 0 && waitpid(pid, &s, 0) == pid && s == 15);
    // a child that wants to live beside its parent: there is none, and the parent hears so
    kept = 9; pid = fork(); if (pid == 0) { kept = 10; ptrace(0); usleep(1000); _exit(0); } OK(pid == -1 && *__errno() == 11 && kept == 9);
    // variables, also those of libc, stay as they were
    own = 5; char **e = environ; pid = fork(); if (pid == 0) { own = 6; environ = mine; execlp("sh", "sh", "-c", "[ $ONE = five ]", (char *)0); _exit(1); } OK(waitpid(pid, &s, 0) == pid && s == 0 && environ == e && own == 5);
    // what libc makes of it
    OK(system("exit 6") == 6 << 8); void *f = popen("echo one; echo two", "r"); OK(f && fgets(b, sizeof b, f) && !strcmp(b, "one\n") && fgets(b, sizeof b, f) && !strcmp(b, "two\n")); OK(pclose(f) == 0);
    char *av[] = { "true", 0 }; OK(posix_spawnp(&pid, "true", 0, 0, av, environ) == 0 && waitpid(pid, &s, 0) == pid && s == 0);
    sigaction(17, &was, 0);
    return n;
}
int Java_id_tinydroid_suite_Parts_children(void *env, void *cls) { return children(); }
/** A file with two samples of sound, written with libmediandk */
int Java_id_tinydroid_suite_Parts_muxer(void *env, void *cls, int fd) {
    int n = 0; struct { int off, size; long us; unsigned flags; } i = { 1, 4, 0, 1 }; void *dlopen(const char *, int), *dlsym(void *, const char *), *l = dlopen("libmediandk.so", 2);
#define FN(r, name, ...) r (*name)(__VA_ARGS__) = (r (*)(__VA_ARGS__))dlsym(l, #name)
    FN(void *, AMediaMuxer_new, int, int); FN(long, AMediaMuxer_addTrack, void *, void *); FN(int, AMediaMuxer_start, void *); FN(int, AMediaMuxer_stop, void *); FN(int, AMediaMuxer_delete, void *); FN(int, AMediaMuxer_writeSampleData, void *, u64, const void *, const void *);
    FN(void *, AMediaFormat_new, void); FN(void, AMediaFormat_setString, void *, const char *, const char *); FN(void, AMediaFormat_setInt32, void *, const char *, int); FN(void, AMediaFormat_setBuffer, void *, const char *, const void *, u64); FN(int, AMediaFormat_delete, void *);
    void *f = AMediaFormat_new(), *m = AMediaMuxer_new(fd, 0); OK(f && m); AMediaFormat_setString(f, "mime", "audio/mp4a-latm"); AMediaFormat_setInt32(f, "sample-rate", 44100); AMediaFormat_setInt32(f, "channel-count", 2); AMediaFormat_setBuffer(f, "csd-0", "\x12\x10", 2);
    OK(AMediaMuxer_addTrack(m, f) == 0); OK(AMediaMuxer_start(m) == 0); OK(AMediaMuxer_writeSampleData(m, 0, "xsatu", &i) == 0); i.us = 23220; OK(AMediaMuxer_writeSampleData(m, 0, "xdua!", &i) == 0); OK(AMediaMuxer_stop(m) == 0); OK(AMediaMuxer_delete(m) == 0); AMediaFormat_delete(f);
    return n;
}
int futimens(int, const struct time *), utimensat(int, const char *, const struct time *, int), flock(int, int);
static volatile int have; static void *second(void *x) { int r = flock((int)(long)x, 2); have = 1; return (void *)(long)r; }
/** When a file was changed, and who has locked it: `a` and `b` are the same file, opened twice. */
int Java_id_tinydroid_suite_Parts_files(void *env, void *cls, int a, int b) {
    int n = 0; struct time t[2] = { { 1000, 0 }, { 1500000000, 250000000 } }; long h; void *r; OK(futimens(a, t) == 0);
    OK(flock(a, 2) == 0); OK(flock(b, 2 | 4) == -1 && *__errno() == 11); OK(flock(a, 1) == 0 && flock(b, 1 | 4) == 0); OK(flock(a, 2 | 4) == -1); OK(flock(b, 8) == 0 && flock(a, 2 | 4) == 0);
    have = 0; pthread_create(&h, 0, second, (void *)(long)b); usleep(20000); OK(!have); flock(a, 8); pthread_join(h, &r); OK(have && r == 0); OK(utimensat(-100, "/not/there", t, 0) == -1 && *__errno() == 2);
    return n;
}
static void *worker(void *x) { return (void *)(long)children(); }
int Java_id_tinydroid_suite_Parts_childrenElsewhere(void *env, void *cls) { long t; void *r; pthread_create(&t, 0, worker, 0); pthread_join(t, &r); return (int)(long)r; }
static char *prog(void) {
    static char dir[256]; extern int dladdr(const void *, void *); struct { const char *file; void *base; const char *sym; void *at; } i; if (!dladdr((void *)children, &i)) return "";
    int k = strlen(i.file); for (; i.file[k - 1] != '/'; k--) { } for (int j = 0; j < k; j++) dir[j] = i.file[j]; for (int j = 0; j < 14; j++) dir[k + j] = "libprogram.so"[j]; return dir;
}
/** A program of the app: its output, its exit code */
int Java_id_tinydroid_suite_Parts_program(void *env, void *cls) {
    int n = 0, p[2], q[2], s; char b[256], *dir = prog(); OK(dir[0]);
    pipe(p); pipe(q); int pid = fork(); if (pid == 0) { dup2(p[0], 0); dup2(q[1], 1); close(p[0]); close(p[1]); close(q[0]); close(q[1]); char *av[] = { dir, "copy", 0 }; execve(dir, av, environ); _exit(127); }
    close(p[0]); close(q[1]); write(p[1], "halo", 4); close(p[1]); OK(all(q[0], b, sizeof b) == 4 && !memcmp(b, "i`mn", 4)); close(q[0]); OK(waitpid(pid, &s, 0) == pid && s == 0);
    pid = fork(); if (pid == 0) { char *av[] = { dir, "again", 0 }; execve(dir, av, environ); _exit(127); } OK(waitpid(pid, &s, 0) == pid && s == 5 << 8);
    return n;
}
int Java_id_tinydroid_suite_Parts_terminal(void *env, void *cls) {
    int n = 0, s; char name[64], b[4096]; struct size z = { 25, 80 }, y = { 0 }; struct termios t;
    int m = posix_openpt(2); OK(m >= 0 && grantpt(m) == 0 && unlockpt(m) == 0 && ptsname_r(m, name, sizeof name) == 0 && !strncmp(name, "/dev/pts/", 9)); OK(isatty(m) && ioctl(m, 0x5414, &z) == 0);
    // both ends here: lines, what was typed is shown, and without lines each key at once
    int k = open(name, 2); OK(k >= 0 && isatty(k) && ioctl(k, 0x5413, &y) == 0 && y.cols == 80); write(m, "abc\x7f\r", 5); OK(read(k, b, 10) == 3 && !memcmp(b, "ab\n", 3)); OK(come(m, b, sizeof b, "\r\n"));
    OK(tcgetattr(k, &t) == 0 && t.l & 2); t.l &= ~(2 | 8); OK(tcsetattr(k, 0, &t) == 0); write(m, "x", 1); OK(read(k, b, 10) == 1 && b[0] == 'x'); t.l |= 2 | 8; tcsetattr(k, 0, &t); close(k);
    // a shell in it
    int pid = fork(); if (pid == 0) { setsid(); k = open(name, 2); for (int i = 0; i < 3; i++) dup2(k, i); close(m); char *av[] = { "-", 0 }, *ev[] = { "PATH=/system/bin", 0 }; execve("/system/bin/sh", av, ev); _exit(127); } OK(pid > 0);
    OK(come(m, b, sizeof b, "$ ")); write(m, "echo $COLUMNS; [ -t 0 ] && echo ter''minal\r", 43); OK(come(m, b, sizeof b, "terminal")); OK(strstr(b, "\n80\r\n"));
    write(m, "sleep 50\r", 9); usleep(50000); write(m, "\x03", 1); OK(come(m, b, sizeof b, "^C")); write(m, "exit 9\r", 7); OK(waitpid(pid, &s, 0) == pid && s == 9 << 8);
    while (read(m, b, sizeof b) > 0) { } OK(*__errno() == 5); close(m);
    // a program of the app in it, and one that this starts: a line, a key by itself, Ctrl-C, and the window gets another size
    m = posix_openpt(2); ptsname_r(m, name, sizeof name); ioctl(m, 0x5414, &z); pid = fork(); if (pid == 0) { setsid(); k = open(name, 2); for (int i = 0; i < 3; i++) dup2(k, i); close(k); close(m); char *av[] = { prog(), "layar", "two", 0 }; execve(av[0], av, environ); _exit(127); }
    OK(come(m, b, sizeof b, "<1 25 80>\r\n")); write(m, "abc\x7f\r", 5); OK(come(m, b, sizeof b, "key?\r\n") && strstr(b, "[ab]")); write(m, "x", 1); OK(come(m, b, sizeof b, "<1 25 80>\r\n") && strstr(b, "(1 x)"));
    write(m, "cd\r", 3); OK(come(m, b, sizeof b, "wait\r\n") && strstr(b, "[cd]")); write(m, "\x03", 1); OK(come(m, b, sizeof b, "wait\r\n") && strstr(b, "rang 2 80") && strstr(b, "own 3")); z.cols = 100; ioctl(m, 0x5414, &z); OK(come(m, b, sizeof b, "rang 28 100")); OK(waitpid(pid, &s, 0) == pid && s == 3 << 8); close(m);
    // the window closes, and the program in it hears so
    m = posix_openpt(2); ptsname_r(m, name, sizeof name); pid = fork(); if (pid == 0) { k = open(name, 2); for (int i = 0; i < 3; i++) dup2(k, i); close(k); close(m); execlp("cat", "cat", (char *)0); _exit(127); }
    write(m, "ya\r", 3); OK(come(m, b, sizeof b, "ya\r\nya")); close(m); OK(waitpid(pid, &s, 0) == pid && s == 1);
    return n;
}
