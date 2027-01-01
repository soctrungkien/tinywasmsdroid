// needs: libandroid.so
// Names only libandroid as what it needs, as some libraries of Flutter plugins do: libc comes with it.
unsigned long strlen(const char *);
void *ALooper_forThread(void);
int Java_id_tinydroid_suite_Native_keep(void *env, void *cls) { volatile const char *s = "seven77"; ALooper_forThread(); return (int)strlen((const char *)s); }

// An event is read once more after it has been given back, as some games do with one that the system keeps for itself.
int AInputQueue_getEvent(void *, void **), AInputQueue_preDispatchEvent(void *, void *), AInputEvent_getType(void *), AKeyEvent_getKeyCode(void *);
void AInputQueue_finishEvent(void *, void *, int);
int Java_id_tinydroid_suite_Native_givenBack(void *env, void *cls, void *queue) {
    int n = 0;
    for (void *e; AInputQueue_getEvent(queue, &e) >= 0;) {
        if (!AInputQueue_preDispatchEvent(queue, e)) AInputQueue_finishEvent(queue, e, 1);
        n = n * 1000 + AInputEvent_getType(e) * 100 + AKeyEvent_getKeyCode(e);
    }
    return n;
}

// In Android 11 the manager of assets begins with a mutex, and some libraries take it themselves. 0 if it is free, else what the system says (16: somebody has it).
void *AAssetManager_fromJava(void *, void *); int pthread_mutex_trylock(void *), pthread_mutex_unlock(void *);
int Java_id_tinydroid_suite_Native_lockAssets(void *env, void *cls, void *assets) { void *m = AAssetManager_fromJava(env, assets); int r = pthread_mutex_trylock(m); return r ? r : pthread_mutex_unlock(m); }
