// What the engines and jni.c expect from a Unix, for Windows. Put in front of every C file with -include, so that the shared ones stay as they are.
// Paths are UTF-8 on this side and may be longer than 260 characters.
#ifndef TRANSFORMER_COMPAT_H
#define TRANSFORMER_COMPAT_H
#ifdef _WIN32
#include <fcntl.h>
#include <io.h>
#include <locale.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/types.h>
#include <unistd.h>
#include <wchar.h>

#ifndef O_CLOEXEC
#define O_CLOEXEC _O_NOINHERIT
#endif

/// The path as Windows wants it. Free it. NULL when it isn't UTF-8.
wchar_t *tf_wide(const char *path);
FILE *tf_fopen(const char *path, const char *mode);
int tf_open(const char *path, int flags, ...);
ssize_t tf_pwrite(int file, const void *data, size_t size, int64_t place);
int tf_ftruncate(int file, int64_t size);
char *tf_setlocale(int what, const char *name);

#ifndef TRANSFORMER_COMPAT_INSIDE
#define fopen(path, mode) tf_fopen(path, mode)
#define open(...) tf_open(__VA_ARGS__)
#define pwrite(file, data, size, place) tf_pwrite(file, data, size, place)
#define ftruncate(file, size) tf_ftruncate(file, size)
#define setlocale(what, name) tf_setlocale(what, name)
// libarchive takes narrow paths for whatever the C library is set to. These hand it wide ones.
#define archive_read_open_filenames tf_archive_read_open_filenames
#define archive_write_open_filename tf_archive_write_open_filename
#endif
#endif
#endif
