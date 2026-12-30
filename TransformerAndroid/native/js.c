// Runs the small scripts some sites hide their addresses behind. iPhones have JavaScriptCore for that; here it's QuickJS.
#include <quickjs.h>
#include <stdlib.h>
#include <string.h>

typedef struct { char *data; size_t used, room; } Printed;

static void put(Printed *p, const char *s, size_t size) {
    if (p->used + size + 1 > p->room) {
        size_t room = (p->used + size + 1) * 2;
        char *more = realloc(p->data, room);
        if (!more) return;
        p->data = more;
        p->room = room;
    }
    memcpy(p->data + p->used, s, size);
    p->data[p->used += size] = 0;
}

static JSValue print(JSContext *js, JSValueConst self, int count, JSValueConst *values) {
    Printed *p = JS_GetContextOpaque(js);
    if (p->used) put(p, "\n", 1);
    for (int i = 0; i < count; i++) {
        size_t size;
        const char *s = JS_ToCStringLen(js, &size, values[i]);
        if (!s) return JS_EXCEPTION;
        if (i) put(p, " ", 1);
        put(p, s, size);
        JS_FreeCString(js, s);
    }
    return JS_UNDEFINED;
}
static JSValue ignore(JSContext *js, JSValueConst self, int count, JSValueConst *values) { return JS_UNDEFINED; }

/// Returns what was printed with console.log, or what went wrong when `failed` is set. Free it. Needs a thread with 16 MB of stack.
char *tf_js_run(const char *code, int *failed) {
    Printed printed = {0};
    put(&printed, "", 0);
    *failed = 1;
    JSRuntime *runtime = JS_NewRuntime();
    JSContext *js = runtime ? JS_NewContext(runtime) : NULL;
    if (!js) { if (runtime) JS_FreeRuntime(runtime); return printed.data; }
    JS_SetMaxStackSize(runtime, 12 << 20);
    JS_SetContextOpaque(js, &printed);
    JSValue global = JS_GetGlobalObject(js), console = JS_NewObject(js);
    JS_SetPropertyStr(js, console, "log", JS_NewCFunction(js, print, "log", 1));
    const char *quiet[] = {"info", "warn", "error", "debug"};
    for (int i = 0; i < 4; i++) JS_SetPropertyStr(js, console, quiet[i], JS_NewCFunction(js, ignore, quiet[i], 1));
    JS_SetPropertyStr(js, global, "console", console);
    JS_FreeValue(js, global);
    JSValue result = JS_Eval(js, code, strlen(code), "page", JS_EVAL_TYPE_GLOBAL);
    int bad = JS_IsException(result);
    JS_FreeValue(js, result);
    JSContext *other;
    while (!bad) {
        int more = JS_ExecutePendingJob(runtime, &other);
        if (more <= 0) { bad = more < 0; break; }
    }
    if (bad) {
        JSValue error = JS_GetException(js);
        const char *s = JS_ToCString(js, error);
        printed.used = 0;
        put(&printed, s ? s : "failed", s ? strlen(s) : 6);
        if (s) JS_FreeCString(js, s);
        JS_FreeValue(js, error);
    }
    *failed = bad;
    JS_FreeContext(js);
    JS_FreeRuntime(runtime);
    return printed.data;
}
