// Opens a new file, as an app's own library does.
int open(const char *, int, ...), close(int);
long write(int, const void *, unsigned long);
int Java_id_tinydroid_slow_Slow_openNative(void **env, void *cls, void *s) {
    const char *(*get)(void **, void *, char *) = ((void **)*env)[169];
    void (*rel)(void **, void *, const char *) = ((void **)*env)[170];
    const char *p = get(env, s, 0);
    int f = open(p, 0301, 0600), ok = f >= 0 && write(f, "x", 1) == 1;
    close(f); f = open(p, 0); ok &= f >= 0; close(f);
    rel(env, s, p);
    return ok;
}
