// Runs the link downloader and the music finder (Downloader/*.py) on the built-in Python.
#include "engines.h"
#include <CommonCrypto/CommonCryptor.h>
#include <JavaScriptCore/JavaScriptCore.h>
#include <Python/Python.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>

static tf_progress_callback on_progress;
static tf_ffmpeg_callback on_ffmpeg;
#define SLOTS 16
static atomic_int cancelled[SLOTS];

// MARK: The `_transformer` module

static PyObject *host_progress(PyObject *self, PyObject *args) {
    int slot; double fraction; const char *text;
    if (!PyArg_ParseTuple(args, "ids", &slot, &fraction, &text)) return NULL;
    if (on_progress) on_progress(slot, fraction, text);
    Py_RETURN_NONE;
}

static PyObject *host_cancelled(PyObject *self, PyObject *args) {
    int slot;
    if (!PyArg_ParseTuple(args, "i", &slot)) return NULL;
    return PyBool_FromLong(atomic_load(&cancelled[slot & (SLOTS - 1)]));
}

static PyObject *host_aes_cbc(PyObject *self, PyObject *args) {
    Py_buffer data, key, iv;
    if (!PyArg_ParseTuple(args, "y*y*y*", &data, &key, &iv)) return NULL;
    PyObject *out = NULL;
    size_t moved = 0;
    if (iv.len != 16 || data.len % 16) PyErr_SetString(PyExc_ValueError, "bad AES input");
    else if ((out = PyBytes_FromStringAndSize(NULL, data.len))) {
        CCCryptorStatus status;
        char *target = PyBytes_AS_STRING(out);
        Py_BEGIN_ALLOW_THREADS
        status = CCCrypt(kCCDecrypt, kCCAlgorithmAES, 0, key.buf, key.len, iv.buf, data.buf, data.len, target, data.len, &moved);
        Py_END_ALLOW_THREADS
        if (status != kCCSuccess) { Py_CLEAR(out); PyErr_SetString(PyExc_ValueError, "AES failed"); }
    }
    PyBuffer_Release(&data); PyBuffer_Release(&key); PyBuffer_Release(&iv);
    return out;
}

static char *copy_js_string(JSStringRef s) {
    size_t size = JSStringGetMaximumUTF8CStringSize(s);
    char *out = malloc(size);
    if (out) JSStringGetUTF8CString(s, out, size);
    return out;
}

/// Runs a script and returns what it printed with console.log.
static PyObject *host_js(PyObject *self, PyObject *args) {
    const char *code;
    if (!PyArg_ParseTuple(args, "s", &code)) return NULL;
    char *text = NULL;
    int failed = 0;
    Py_BEGIN_ALLOW_THREADS
    JSGlobalContextRef js = JSGlobalContextCreate(NULL);
    JSValueRef error = NULL;
    JSStringRef setup = JSStringCreateWithUTF8CString(
        "var __out = []; var console = { log: (...a) => { __out.push(a.join(' ')) } };"
        "console.info = console.warn = console.error = console.debug = () => {}; var globalThis = this;");
    JSEvaluateScript(js, setup, NULL, NULL, 1, &error);
    JSStringRelease(setup);
    JSStringRef script = JSStringCreateWithUTF8CString(code);
    if (!error) JSEvaluateScript(js, script, NULL, NULL, 1, &error);
    JSStringRelease(script);
    JSValueRef result = NULL;
    if (!error) {
        JSStringRef collect = JSStringCreateWithUTF8CString("__out.join('\\n')");
        result = JSEvaluateScript(js, collect, NULL, NULL, 1, &error);
        JSStringRelease(collect);
    }
    failed = error != NULL;
    JSStringRef string = JSValueToStringCopy(js, failed ? error : result, NULL);
    if (string) { text = copy_js_string(string); JSStringRelease(string); }
    JSGlobalContextRelease(js);
    Py_END_ALLOW_THREADS
    PyObject *out = NULL;
    if (failed || !text) PyErr_Format(PyExc_RuntimeError, "JavaScript: %.300s", text ? text : "failed");
    else out = PyUnicode_DecodeUTF8(text, strlen(text), "replace");
    free(text);
    return out;
}

static PyObject *host_ffmpeg(PyObject *self, PyObject *args) {
    PyObject *list;
    if (!PyArg_ParseTuple(args, "O!", &PyList_Type, &list)) return NULL;
    Py_ssize_t count = PyList_GET_SIZE(list);
    char **argv = calloc(count + 1, sizeof *argv);
    if (!argv) return PyErr_NoMemory();
    int ok = 1;
    for (Py_ssize_t i = 0; i < count && ok; i++) {
        const char *s = PyUnicode_AsUTF8(PyList_GET_ITEM(list, i));
        ok = s && (argv[i] = strdup(s));
    }
    int status = 1;
    if (ok && on_ffmpeg) {
        Py_BEGIN_ALLOW_THREADS
        status = on_ffmpeg((int)count, argv);
        Py_END_ALLOW_THREADS
    }
    for (Py_ssize_t i = 0; i < count; i++) free(argv[i]);
    free(argv);
    return ok ? PyLong_FromLong(status) : NULL;
}

static PyMethodDef methods[] = {
    {"progress", host_progress, METH_VARARGS, NULL}, {"cancelled", host_cancelled, METH_VARARGS, NULL},
    {"aes_cbc", host_aes_cbc, METH_VARARGS, NULL},   {"js", host_js, METH_VARARGS, NULL},
    {"ffmpeg", host_ffmpeg, METH_VARARGS, NULL},     {NULL, NULL, 0, NULL},
};
static struct PyModuleDef module = {PyModuleDef_HEAD_INIT, "_transformer", NULL, -1, methods, NULL, NULL, NULL, NULL};
static PyObject *make_module(void) { return PyModule_Create(&module); }

// MARK: Starting and calling

static char *failure(const char *stage, PyStatus status) {
    char *out = NULL;
    asprintf(&out, "%s: %s", stage, status.err_msg ? status.err_msg : "unknown error");
    return out;
}

char *tf_python_start(const char *executable, const char *home, const char *bytecode, const char *const *paths, int count,
                      tf_progress_callback progress, tf_ffmpeg_callback ffmpeg) {
    on_progress = progress;
    on_ffmpeg = ffmpeg;
    PyImport_AppendInittab("_transformer", make_module);

    PyPreConfig early;
    PyPreConfig_InitIsolatedConfig(&early);
    early.utf8_mode = 1;
    PyStatus status = Py_PreInitialize(&early);
    if (PyStatus_Exception(status)) return failure("Python couldn't prepare", status);

    PyConfig config;
    PyConfig_InitIsolatedConfig(&config);
    config.install_signal_handlers = 0;
    config.buffered_stdio = 0;
    config.write_bytecode = 1;  // makes every start after the first one quick
    config.site_import = 0;
    status = PyConfig_SetBytesString(&config, &config.home, home);
    if (!PyStatus_Exception(status)) status = PyConfig_SetBytesString(&config, &config.pycache_prefix, bytecode);
    if (!PyStatus_Exception(status)) status = PyConfig_SetBytesString(&config, &config.executable, executable);
    config.module_search_paths_set = 1;
    for (int i = 0; i < count && !PyStatus_Exception(status); i++) {
        wchar_t *path = Py_DecodeLocale(paths[i], NULL);
        status = path ? PyWideStringList_Append(&config.module_search_paths, path) : PyStatus_NoMemory();
        PyMem_RawFree(path);
    }
    if (!PyStatus_Exception(status)) status = Py_InitializeFromConfig(&config);
    PyConfig_Clear(&config);
    if (PyStatus_Exception(status)) return failure("Python couldn't start", status);
    PyEval_SaveThread();  // calls take the lock themselves, from any thread
    return NULL;
}

/// What went wrong, as text. The exception is cleared.
static char *exception_text(void) {
    PyObject *error = PyErr_GetRaisedException(), *traceback = NULL, *lines = NULL, *joined = NULL, *empty = NULL;
    char *out = NULL;
    if (error && (traceback = PyImport_ImportModule("traceback")) && (lines = PyObject_CallMethod(traceback, "format_exception", "O", error))
        && (empty = PyUnicode_FromString("")) && (joined = PyUnicode_Join(empty, lines))) {
        const char *s = PyUnicode_AsUTF8(joined);
        if (s) out = strdup(s);
    }
    Py_XDECREF(error); Py_XDECREF(traceback); Py_XDECREF(lines); Py_XDECREF(joined); Py_XDECREF(empty);
    PyErr_Clear();
    return out ? out : strdup("unknown error");
}

char *tf_python_call(const char *name, const char *argument, int *failed) {
    PyGILState_STATE lock = PyGILState_Ensure();
    char *out = NULL;
    PyObject *grab = PyImport_ImportModule("grab");
    PyObject *result = grab ? PyObject_CallMethod(grab, "call", "ss", name, argument) : NULL;
    const char *text = result ? PyUnicode_AsUTF8(result) : NULL;
    *failed = text == NULL;
    out = text ? strdup(text) : exception_text();
    Py_XDECREF(result);
    Py_XDECREF(grab);
    PyGILState_Release(lock);
    return out;
}

void tf_python_cancel(int slot, int on) { atomic_store(&cancelled[slot & (SLOTS - 1)], on); }
