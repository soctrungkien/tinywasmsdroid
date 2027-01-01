/* A stand-in for chrome.exe under Wine, where the real one does not live: it takes the two pipes from descriptors 3 and 4 of its C library,
 * as Chrome does, and hands everything over to relay.py, which has the Chromium of this Linux computer do the work.
 * Build: zig cc -target x86_64-windows-gnu -O1 -o chrome.exe relay.c -lws2_32 */
#define _WIN32_WINNT 0x0a00
#include <winsock2.h>
#include <windows.h>
#include <io.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
static HANDLE in, out; static SOCKET s;
static DWORD WINAPI there(void *p) {
    static char b[65536]; DWORD n;
    while (ReadFile(in, b, sizeof b, &n, 0) && n) for (DWORD i = 0; i < n;) { int k = send(s, b + i, n - i, 0); if (k <= 0) ExitProcess(3); i += k; }
    shutdown(s, SD_SEND);
    return 0;
}
int main(int argc, char **argv) {
    in = (HANDLE)_get_osfhandle(3); out = (HANDLE)_get_osfhandle(4);
    if (in == INVALID_HANDLE_VALUE || out == INVALID_HANDLE_VALUE) { fprintf(stderr, "chrome.exe: no pipes in descriptors 3 and 4\n"); return 2; }
    WSADATA d; WSAStartup(0x202, &d);
    struct sockaddr_in a = { AF_INET, htons(atoi(getenv("RELAY"))) }; a.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    s = socket(AF_INET, SOCK_STREAM, 0);
    if (connect(s, (void *)&a, sizeof a)) { fprintf(stderr, "chrome.exe: nobody at the other end\n"); return 2; }
    for (int i = 1; i < argc; i++) send(s, argv[i], strlen(argv[i]) + 1, 0);
    send(s, "\0", 1, 0);
    CreateThread(0, 0, there, 0, 0, 0);
    static char b[65536]; int n; DWORD k;
    while ((n = recv(s, b, sizeof b, 0)) > 0) for (int i = 0; i < n; i += k) if (!WriteFile(out, b + i, n - i, &k, 0)) return 0;
    return 0;
}
