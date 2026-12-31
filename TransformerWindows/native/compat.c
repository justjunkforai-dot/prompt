#define TRANSFORMER_COMPAT_INSIDE
#include "compat.h"
#ifdef _WIN32
#include <archive.h>
#include <errno.h>
#include <stdarg.h>
#include <windows.h>

wchar_t *tf_wide(const char *path) {
    int size = path ? MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, path, -1, NULL, 0) : 0;
    wchar_t *wide = size > 0 ? malloc(size * sizeof *wide) : NULL;
    if (!wide) { errno = EINVAL; return NULL; }
    MultiByteToWideChar(CP_UTF8, 0, path, -1, wide, size);
    // Short ones stay as they are. Long ones need the whole path and a mark in front, or Windows stops at 260.
    if (size < 248 || !wcsncmp(wide, L"\\\\?\\", 4) || !wcsncmp(wide, L"\\\\.\\", 4)) return wide;
    DWORD most = GetFullPathNameW(wide, 0, NULL, NULL);
    wchar_t *whole = most ? malloc((most + 8) * sizeof *whole) : NULL;
    if (!whole) return wide;
    int share = !wcsncmp(wide, L"\\\\", 2);
    wcscpy(whole, share ? L"\\\\?\\UNC" : L"\\\\?\\");
    int start = (int)wcslen(whole) - (share ? 1 : 0);  // "\\server" loses one of its two strokes
    wchar_t kept = whole[start];
    DWORD got = GetFullPathNameW(wide, most, whole + start, NULL);
    if (!got || got >= most) { free(whole); return wide; }
    if (share) whole[start] = kept;
    free(wide);
    return whole;
}

FILE *tf_fopen(const char *path, const char *mode) {
    wchar_t *wide = tf_wide(path), how[16] = {0};
    if (!wide) return NULL;
    for (int i = 0; i < 14 && mode[i]; i++) how[i] = (unsigned char)mode[i];
    wcscat(how, L"N");  // child processes don't get it
    FILE *file = _wfopen(wide, how);
    free(wide);
    return file;
}

int tf_open(const char *path, int flags, ...) {
    int mode = 0;
    if (flags & _O_CREAT) { va_list list; va_start(list, flags); mode = va_arg(list, int); va_end(list); }
    wchar_t *wide = tf_wide(path);
    if (!wide) return -1;
    int file = _wopen(wide, flags | _O_BINARY | _O_NOINHERIT, mode & 0200 || !(flags & _O_CREAT) ? _S_IREAD | _S_IWRITE : _S_IREAD);
    free(wide);
    return file;
}

ssize_t tf_pwrite(int file, const void *data, size_t size, int64_t place) {
    OVERLAPPED where = {0};
    where.Offset = (DWORD)place;
    where.OffsetHigh = (DWORD)(place >> 32);
    DWORD done = 0;
    if (WriteFile((HANDLE)_get_osfhandle(file), data, size > 1 << 30 ? 1 << 30 : (DWORD)size, &done, &where)) return done;
    errno = GetLastError() == ERROR_DISK_FULL ? ENOSPC : EIO;
    return -1;
}

int tf_ftruncate(int file, int64_t size) { return _chsize_s(file, size) ? -1 : 0; }

/// The locale belongs to the whole process, and nothing in here needs it: names are UTF-8 by themselves (see build-deps.sh).
char *tf_setlocale(int what, const char *name) { (void)what; return (char *)name; }

int archive_read_open_filenames_w(struct archive *, const wchar_t **, size_t);  // it's there, but no header tells
int tf_archive_read_open_filenames(struct archive *a, const char **paths, size_t block);
int tf_archive_read_open_filenames(struct archive *a, const char **paths, size_t block) {
    int count = 0, result = ARCHIVE_FATAL, ok = 1;
    while (paths[count]) count++;
    const wchar_t **wide = calloc(count + 1, sizeof *wide);
    for (int i = 0; wide && i < count; i++) ok &= (wide[i] = tf_wide(paths[i])) != NULL;
    if (wide && ok && count) result = archive_read_open_filenames_w(a, wide, block);
    else archive_set_error(a, EINVAL, "This isn't the name of a file.");
    for (int i = 0; wide && i < count; i++) free((void *)wide[i]);
    free(wide);
    return result;
}

int tf_archive_write_open_filename(struct archive *a, const char *path);
int tf_archive_write_open_filename(struct archive *a, const char *path) {
    wchar_t *wide = tf_wide(path);
    int result = wide ? archive_write_open_filename_w(a, wide) : ARCHIVE_FATAL;
    free(wide);
    return result;
}
#endif
