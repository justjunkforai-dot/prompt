// Everything Kotlin can call. Text crosses as bytes, because Java's own idea of UTF-8 breaks names with emoji in them.
#include "../../Transformer/Native/engines.h"
#include "../../Transformer/Native/equalizer.h"
#include "../../Transformer/Native/sing.h"
#include <archive.h>
#include <archive_entry.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <locale.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#define CALL(type, name, ...) JNIEXPORT type JNICALL Java_com_transformer_anyformat_core_Native_##name(JNIEnv *env, jobject self, ##__VA_ARGS__)

char *tf_js_run(const char *code, int *failed);  // js.c

// MARK: Text

static char *text(JNIEnv *env, jbyteArray bytes) {
    if (!bytes) return NULL;
    jsize size = (*env)->GetArrayLength(env, bytes);
    char *out = malloc(size + 1);
    if (!out) return NULL;
    (*env)->GetByteArrayRegion(env, bytes, 0, size, (jbyte *)out);
    out[size] = 0;
    return out;
}

static jbyteArray bytes(JNIEnv *env, const char *s) {
    if (!s) return NULL;
    jsize size = (jsize)strlen(s);
    jbyteArray out = (*env)->NewByteArray(env, size);
    if (out) (*env)->SetByteArrayRegion(env, out, 0, size, (const jbyte *)s);
    return out;
}

/// A list of words that ends with NULL, as command lines do.
static char **words(JNIEnv *env, jobjectArray list, int *count) {
    *count = (*env)->GetArrayLength(env, list);
    char **out = calloc(*count + 1, sizeof *out);
    for (int i = 0; out && i < *count; i++) {
        jbyteArray one = (*env)->GetObjectArrayElement(env, list, i);
        out[i] = text(env, one);
        (*env)->DeleteLocalRef(env, one);
    }
    return out;
}

static void drop(char **list, char **used, int count) {  // the engines move the pointers of their list around
    for (int i = 0; i < count; i++) free(used[i]);
    free(used);
    free(list);
}

static char **copy(char **list, int count) {
    char **out = calloc(count + 1, sizeof *out);
    if (out) memcpy(out, list, count * sizeof *out);
    return out;
}

// MARK: Media

CALL(jbyteArray, probe, jbyteArray path) {
    char *p = text(env, path), line[512];
    AFMediaInfo info;
    int failed = af_media_probe(p, &info);
    free(p);
    if (failed) return NULL;
    snprintf(line, sizeof line, "%d\t%d\t%d\t%d\t%f\t%s\t%s\t%s", info.has_video, info.has_audio, info.width, info.height, info.duration, info.format, info.video_codec, info.audio_codec);
    return bytes(env, line);
}

CALL(jint, copySound, jbyteArray input, jbyteArray output) {
    char *in = text(env, input), *out = text(env, output);
    int result = af_copy_sound(in, out);
    free(in); free(out);
    return result;
}

CALL(jdouble, loudness, jbyteArray path) {
    char *p = text(env, path);
    double result = af_loudness(p);
    free(p);
    return result;
}

CALL(jbyteArray, pulse, jbyteArray path, jint room) {
    unsigned char *rows = malloc((size_t)room * 5);
    if (!rows) return NULL;
    char *p = text(env, path);
    int count = af_pulse(p, rows, room);
    free(p);
    jbyteArray out = count > 0 ? (*env)->NewByteArray(env, count * 5) : NULL;
    if (out) (*env)->SetByteArrayRegion(env, out, 0, count * 5, (jbyte *)rows);
    free(rows);
    return out;
}

CALL(jint, ffmpeg, jobjectArray arguments) {
    int count;
    char **argv = words(env, arguments, &count), **used = copy(argv, count);
    int status = af_ffmpeg_run(count, argv);
    drop(argv, used, count);
    return status;
}

CALL(void, ffmpegCancel) { af_ffmpeg_cancel(); }
CALL(jdouble, ffmpegPosition) { return af_ffmpeg_position(); }
CALL(jbyteArray, ffmpegError) {
    char line[1024] = "";
    af_ffmpeg_last_error(line, sizeof line);
    return bytes(env, line);
}

CALL(jint, sevenZip, jobjectArray arguments, jbyteArray log) {
    int count;
    char **argv = words(env, arguments, &count), **used = copy(argv, count), *path = text(env, log);
    int status = af_7z_run(count, argv, path);
    drop(argv, used, count);
    free(path);
    return status;
}

CALL(void, sevenZipCancel) { af_7z_cancel(); }

/// What a script prints. What went wrong comes with a 1 in front, everything else with a 0.
CALL(jbyteArray, js, jbyteArray code) {
    int failed = 0;
    char *source = text(env, code), *result = tf_js_run(source, &failed);
    free(source);
    size_t size = result ? strlen(result) : 0;
    jbyteArray out = (*env)->NewByteArray(env, (jsize)size + 1);
    jbyte mark = failed || !result;
    if (out) {
        (*env)->SetByteArrayRegion(env, out, 0, 1, &mark);
        if (result) (*env)->SetByteArrayRegion(env, out, 1, (jsize)size, (jbyte *)result);
    }
    free(result);
    return out;
}

// MARK: Sound

CALL(void, equalizer, jfloatArray decibels, jboolean on) {
    jfloat gains[TF_BANDS] = {0};
    (*env)->GetFloatArrayRegion(env, decibels, 0, TF_BANDS, gains);
    tf_equalizer_set(gains, on);
}
CALL(void, sing, jfloat voice) { tf_sing_set(voice); }
CALL(jlong, soundNew, jint rate, jint channels) { return (jlong)(intptr_t)tf_sound_new(rate, channels); }
CALL(jboolean, soundActive, jlong sound) { return tf_sound_active((Sound *)(intptr_t)sound) != 0; }
CALL(void, soundFree, jlong sound) { tf_sound_free((Sound *)(intptr_t)sound); }
/// `buffer` holds frames of floats, one channel after the other.
CALL(void, soundRun, jlong sound, jobject buffer, jint offset, jint frames) {
    char *start = (*env)->GetDirectBufferAddress(env, buffer);
    if (start) tf_sound_run((Sound *)(intptr_t)sound, (float *)(start + offset), frames);
}

// MARK: Archives

typedef struct { struct archive *a; struct archive_entry *entry; } Reader;

/// libarchive converts names through the C locale, which is ASCII until somebody changes it.
static void speak_utf8(void) {
    static int done;
    if (done) return;
    done = 1;
    if (!setlocale(LC_CTYPE, "C.UTF-8")) setlocale(LC_CTYPE, "en_US.UTF-8");
}

CALL(jlong, readNew) {
    speak_utf8();
    Reader *r = calloc(1, sizeof *r);
    if (!r || !(r->a = archive_read_new())) { free(r); return 0; }
    archive_read_support_filter_all(r->a);
    // Not "all": the mtree reader would accept ordinary text files.
    int (*formats[])(struct archive *) = {
        archive_read_support_format_zip, archive_read_support_format_7zip, archive_read_support_format_rar, archive_read_support_format_rar5,
        archive_read_support_format_tar, archive_read_support_format_gnutar, archive_read_support_format_cab, archive_read_support_format_iso9660,
        archive_read_support_format_lha, archive_read_support_format_cpio, archive_read_support_format_ar, archive_read_support_format_warc,
        archive_read_support_format_raw,
    };
    for (size_t i = 0; i < sizeof formats / sizeof *formats; i++) formats[i](r->a);
    return (jlong)(intptr_t)r;
}
#define READER Reader *r = (Reader *)(intptr_t)reader

CALL(jboolean, readOpen, jlong reader, jobjectArray paths) {
    READER;
    int count;
    char **names = words(env, paths, &count), **used = copy(names, count);
    int result = archive_read_open_filenames(r->a, (const char **)names, 65536);
    drop(names, used, count);
    return result == ARCHIVE_OK;
}
/// 1: there's an entry. 0: that was the last one. -1: something's wrong.
CALL(jint, readNext, jlong reader) {
    READER;
    int result = archive_read_next_header(r->a, &r->entry);
    return result == ARCHIVE_EOF ? 0 : result >= ARCHIVE_WARN && r->entry ? 1 : -1;
}
CALL(jboolean, readIsRaw, jlong reader) { READER; return archive_format(r->a) == ARCHIVE_FORMAT_RAW; }
CALL(jint, readFilters, jlong reader) { READER; return archive_filter_count(r->a); }
CALL(jlong, readPosition, jlong reader) { READER; return archive_filter_bytes(r->a, -1); }
CALL(jbyteArray, readError, jlong reader) { READER; return bytes(env, archive_error_string(r->a)); }
CALL(void, readFree, jlong reader) { READER; archive_read_free(r->a); free(r); }

CALL(jbyteArray, entryPath, jlong reader) {
    READER;
    const char *raw = archive_entry_pathname(r->entry);
    return bytes(env, raw ? raw : archive_entry_pathname_utf8(r->entry));
}
CALL(jbyteArray, entryHardlink, jlong reader) { READER; return bytes(env, archive_entry_hardlink(r->entry)); }
CALL(jlong, entrySize, jlong reader) { READER; return archive_entry_size_is_set(r->entry) ? archive_entry_size(r->entry) : -1; }
CALL(jint, entryType, jlong reader) { READER; return (jint)archive_entry_filetype(r->entry); }
CALL(jboolean, entryIsEncrypted, jlong reader) { READER; return archive_entry_is_encrypted(r->entry) != 0; }

static int asked(JNIEnv *env, jobject watcher, jlong bytes) {
    static jmethodID go;
    if (!watcher) return 1;
    if (!go) {
        jclass type = (*env)->FindClass(env, "com/transformer/anyformat/core/Native$Watcher");
        go = (*env)->GetMethodID(env, type, "go", "(J)Z");
    }
    jboolean yes = (*env)->CallBooleanMethod(env, watcher, go, bytes);
    return yes && !(*env)->ExceptionCheck(env);
}

/// Writes the entry into a file. 0: done. 1: the watcher said stop. -1: the archive is broken. -2: the file couldn't be written.
CALL(jint, readInto, jlong reader, jbyteArray path, jobject watcher) {
    READER;
    char *p = text(env, path);
    int file = open(p, O_CREAT | O_TRUNC | O_WRONLY | O_CLOEXEC, 0644), result = 0;
    free(p);
    if (file < 0) return -2;
    int64_t since = INT64_MAX, end = 0;
    for (;;) {
        const void *block;
        size_t size;
        int64_t offset;
        int status = archive_read_data_block(r->a, &block, &size, &offset);
        if (status == ARCHIVE_EOF) break;
        if (status < ARCHIVE_WARN) { result = -1; break; }
        if (since > 8 << 20) {
            since = 0;
            if (!asked(env, watcher, archive_filter_bytes(r->a, -1))) { result = 1; break; }
        }
        since += size;
        for (size_t done = 0; done < size;) {
            ssize_t n = pwrite(file, (const char *)block + done, size - done, offset + done);
            if (n < 0 && errno == EINTR) continue;
            if (n <= 0) { result = -2; break; }
            done += n;
        }
        if (result) break;
        if (offset + (int64_t)size > end) end = offset + size;
    }
    if (!result && archive_entry_size_is_set(r->entry) && archive_entry_size(r->entry) > end && ftruncate(file, archive_entry_size(r->entry))) result = -2;  // ends with a hole
    close(file);
    return result;
}

CALL(jlong, writeNew, jbyteArray path, jbyteArray format, jbyteArray filter) {
    speak_utf8();
    struct archive *a = archive_write_new();
    if (!a) return 0;
    char *p = text(env, path), *f = text(env, format), *z = text(env, filter);
    struct { const char *name; int (*set)(struct archive *); } formats[] = {
        {"zip", archive_write_set_format_zip}, {"7z", archive_write_set_format_7zip}, {"iso", archive_write_set_format_iso9660},
        {"cpio", archive_write_set_format_cpio_newc}, {"raw", archive_write_set_format_raw}, {"tar", archive_write_set_format_pax_restricted},
    }, filters[] = {
        {"gz", archive_write_add_filter_gzip}, {"bz2", archive_write_add_filter_bzip2}, {"xz", archive_write_add_filter_xz}, {"zst", archive_write_add_filter_zstd},
        {"lz", archive_write_add_filter_lzip}, {"lzma", archive_write_add_filter_lzma}, {"Z", archive_write_add_filter_compress},
    };
    int ok = ARCHIVE_FATAL;
    for (size_t i = 0; i < sizeof formats / sizeof *formats; i++) if (!strcmp(f, formats[i].name)) ok = formats[i].set(a);
    if (!strcmp(f, "zip")) archive_write_set_options(a, "zip:hdrcharset=UTF-8");
    for (size_t i = 0; i < sizeof filters / sizeof *filters; i++) if (!strcmp(z, filters[i].name) && ok >= ARCHIVE_WARN) ok = filters[i].set(a);
    if (ok >= ARCHIVE_WARN) ok = archive_write_open_filename(a, p);
    free(p); free(f); free(z);
    if (ok >= ARCHIVE_WARN) return (jlong)(intptr_t)a;
    archive_write_free(a);
    return 0;
}

/// Same answers as readInto. `source` is nil for folders.
CALL(jint, writeEntry, jlong writer, jbyteArray name, jlong size, jlong time, jbyteArray source, jobject watcher) {
    struct archive *a = (struct archive *)(intptr_t)writer;
    struct archive_entry *e = archive_entry_new();
    if (!e) return -1;
    char *n = text(env, name), *p = text(env, source);
    int file = p ? open(p, O_RDONLY | O_CLOEXEC) : -1, result = p && file < 0 ? -2 : 0;
    archive_entry_set_pathname_utf8(e, n);
    archive_entry_set_filetype(e, p ? AE_IFREG : AE_IFDIR);
    archive_entry_set_perm(e, p ? 0644 : 0755);
    archive_entry_set_size(e, size);
    archive_entry_set_mtime(e, time, 0);
    if (!result && archive_write_header(a, e) < ARCHIVE_WARN) result = -1;
    char *chunk = p && !result ? malloc(1 << 20) : NULL;
    while (chunk) {
        ssize_t got = read(file, chunk, 1 << 20);
        if (got < 0 && errno == EINTR) continue;
        if (got < 0) result = -2;
        if (got <= 0) break;
        if (archive_write_data(a, chunk, got) < 0) { result = -1; break; }
        if (!asked(env, watcher, got)) { result = 1; break; }
    }
    if (!result && archive_write_finish_entry(a) < ARCHIVE_WARN) result = -1;
    free(chunk); free(n); free(p);
    if (file >= 0) close(file);
    archive_entry_free(e);
    return result;
}
CALL(jbyteArray, writeError, jlong writer) { return bytes(env, archive_error_string((struct archive *)(intptr_t)writer)); }
CALL(jboolean, writeClose, jlong writer) { return archive_write_close((struct archive *)(intptr_t)writer) >= ARCHIVE_WARN; }
CALL(void, writeFree, jlong writer) { archive_write_free((struct archive *)(intptr_t)writer); }
