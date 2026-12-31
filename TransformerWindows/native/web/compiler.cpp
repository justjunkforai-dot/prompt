// Microsoft's part of this (WebView2LoaderStatic.lib) was made with another compiler, which expects these from its own library.
#include <windows.h>
#include <climits>
#include <cstdlib>
#include <intrin.h>

extern "C" {
    /** Something nobody can guess, put behind what lies on the stack. If it's another one at the end, somebody wrote too far. */
    __attribute__((used)) UINT64 __security_cookie = 0x2B992DDFA232ull;
    // The answer of the function that's just ending lies in a register, so nothing but rcx may be touched here.
    __asm__(".globl __security_check_cookie\n__security_check_cookie:\n\tcmpq __security_cookie(%rip), %rcx\n\tjne 1f\n\tret\n1:\tmovl $2, %ecx\n\tint $0x29\n");

    // Things that are made when somebody needs them for the first time, and only once, even if two come at the same moment.
    static SRWLOCK door = SRWLOCK_INIT; static CONDITION_VARIABLE bell = CONDITION_VARIABLE_INIT; static int newest = INT_MIN;
    __attribute__((used)) __declspec(thread) int _Init_thread_epoch = INT_MIN;
    void _Init_thread_header(int *state) {
        AcquireSRWLockExclusive(&door);
        while (*state == -1) SleepConditionVariableSRW(&bell, &door, INFINITE, 0);
        if (*state == 0) *state = -1; else _Init_thread_epoch = newest;
        ReleaseSRWLockExclusive(&door);
    }
    void _Init_thread_footer(int *state) {
        AcquireSRWLockExclusive(&door); *state = ++newest; _Init_thread_epoch = newest; ReleaseSRWLockExclusive(&door);
        WakeAllConditionVariable(&bell);
    }
}
// "new" and "delete" under the names that compiler gives them.
__attribute__((used)) void *newQuietly(size_t size, const void *) __asm__("??2@YAPEAX_KAEBUnothrow_t@std@@@Z"); void *newQuietly(size_t size, const void *) { return malloc(size); }
__attribute__((used)) void *newRow(size_t size) __asm__("??_U@YAPEAX_K@Z"); void *newRow(size_t size) { void *made = malloc(size); if (!made) abort(); return made; }
__attribute__((used)) void deleteOne(void *what, size_t) __asm__("??3@YAXPEAX_K@Z"); void deleteOne(void *what, size_t) { free(what); }
__attribute__((used)) void deleteRow(void *what) __asm__("??_V@YAXPEAX@Z"); void deleteRow(void *what) { free(what); }
extern const char quietly __asm__("?nothrow@std@@3Unothrow_t@1@B"); __attribute__((used)) const char quietly = 0;

/** Before anything of Microsoft's part runs. */
void makeCookie() { LARGE_INTEGER now; QueryPerformanceCounter(&now); __security_cookie = (__security_cookie ^ __rdtsc() ^ UINT64(now.QuadPart) << 16 ^ UINT64(GetCurrentProcessId()) << 24 ^ reinterpret_cast<UINT64>(&now)) & 0xFFFFFFFFFFFFull; }
