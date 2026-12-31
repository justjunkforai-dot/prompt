// The start of shell.dll: text, threads, the hidden window, and what the computer is up to.
#include "common.h"
#include "one.h"
#include <dbt.h>
#include <powrprof.h>
#include <uxtheme.h>

HINSTANCE self;
static JavaVM *java;
static jclass home;
static jmethodID event;
static HWND hidden;
static DWORD shell_thread;

extern "C" BOOL WINAPI DllMain(HINSTANCE dll, DWORD why, void *) { if (why == DLL_PROCESS_ATTACH) { self = dll; DisableThreadLibraryCalls(dll); } return TRUE; }

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *) {
    JNIEnv *env;
    java = vm;
    if (vm->GetEnv((void **)&env, JNI_VERSION_1_8) != JNI_OK) return JNI_ERR;
    jclass found = env->FindClass("com/transformer/anyformat/pc/ShellNative");
    if (!found) return JNI_ERR;
    home = (jclass)env->NewGlobalRef(found);
    event = env->GetStaticMethodID(home, "event", "(I[BJJ)V");
    return event ? JNI_VERSION_1_8 : JNI_ERR;
}

void tell(Event what, const string &text, long long a, long long b) {
    JNIEnv *env = nullptr;
    if (!java) return;
    if (java->GetEnv((void **)&env, JNI_VERSION_1_8) != JNI_OK) {
        // Windows calls from threads that come and go. Only our own one introduces itself to Java, and does so once.
        if (GetCurrentThreadId() != shell_thread) return on_shell_later([=] { tell(what, text, a, b); });
        if (java->AttachCurrentThreadAsDaemon((void **)&env, nullptr) != JNI_OK) return;
    }
    if (env->PushLocalFrame(4) != 0) return;
    env->CallStaticVoidMethod(home, event, (jint)what, bytes(env, text), (jlong)a, (jlong)b);
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->PopLocalFrame(nullptr);
}

// MARK: Text

wstring wide(const char *text, int size) {
    if (size < 0) size = (int)strlen(text);
    wstring out(MultiByteToWideChar(CP_UTF8, 0, text, size, nullptr, 0), 0);
    MultiByteToWideChar(CP_UTF8, 0, text, size, out.data(), (int)out.size());
    return out;
}
string narrow(const wchar_t *text, int size) {
    if (!text) return {};
    if (size < 0) size = (int)wcslen(text);
    string out(WideCharToMultiByte(CP_UTF8, 0, text, size, nullptr, 0, nullptr, nullptr), 0);
    WideCharToMultiByte(CP_UTF8, 0, text, size, out.data(), (int)out.size(), nullptr, nullptr);
    return out;
}
wstring long_path(const wstring &path) {
    if (path.size() < 240 || path.starts_with(L"\\\\?\\")) return path;
    return path.starts_with(L"\\\\") ? L"\\\\?\\UNC" + path.substr(1) : L"\\\\?\\" + path;
}
string text(JNIEnv *env, jbyteArray from) {
    if (!from) return {};
    string out(env->GetArrayLength(from), 0);
    env->GetByteArrayRegion(from, 0, (jsize)out.size(), (jbyte *)out.data());
    return out;
}
jbyteArray bytes(JNIEnv *env, const void *data, size_t size) {
    jbyteArray out = env->NewByteArray((jsize)size);
    if (out) env->SetByteArrayRegion(out, 0, (jsize)size, (const jbyte *)data);
    return out;
}
vector<string> texts(JNIEnv *env, jobjectArray from) {
    vector<string> out;
    for (jsize i = 0, n = from ? env->GetArrayLength(from) : 0; i < n; i++) { auto one = (jbyteArray)env->GetObjectArrayElement(from, i); out.push_back(text(env, one)); env->DeleteLocalRef(one); }
    return out;
}
vector<wstring> wtexts(JNIEnv *env, jobjectArray from) { vector<wstring> out; for (auto &one : texts(env, from)) out.push_back(wide(one)); return out; }
jobjectArray list(JNIEnv *env, const vector<string> &all) {
    jobjectArray out = env->NewObjectArray((jsize)all.size(), env->FindClass("[B"), nullptr);
    for (size_t i = 0; out && i < all.size(); i++) { jbyteArray one = bytes(env, all[i]); env->SetObjectArrayElement(out, (jsize)i, one); env->DeleteLocalRef(one); }
    return out;
}
string row(std::initializer_list<string> fields) { string out; for (auto &f : fields) { if (&f != fields.begin()) out += '\t'; out += f; } return out; }

// MARK: The hidden window

void do_job(LPARAM l) { auto job = (Job *)l; job->work(); if (job->done) SetEvent(job->done); else delete job; }

static LRESULT CALLBACK hear(HWND window, UINT message, WPARAM w, LPARAM l) {
    static UINT taskbar = RegisterWindowMessageW(L"TaskbarCreated");
    switch (message) {
    case WM_RUN: do_job(l); return 0;
    case WM_TRAY: tray_message(w, l); return 0;
    case WM_COPYDATA: {
        auto data = (COPYDATASTRUCT *)l;
        if (data->dwData == one::QUIT) tell(QUIT);
        else if (data->dwData == one::ARGUMENTS && data->lpData) tell(ARGUMENTS, string((const char *)data->lpData, data->cbData));
        else return FALSE;
        return TRUE;
    }
    case WM_SETTINGCHANGE: case WM_THEMECHANGED: case WM_DWMCOLORIZATIONCOLORCHANGED: tell(SETTINGS); return 0;
    case WM_DISPLAYCHANGE: tell(SCREENS); return 0;
    case WM_POWERBROADCAST: power_changed(); return TRUE;
    case WM_DEVICECHANGE: if (w == DBT_DEVICEARRIVAL || w == DBT_DEVICEREMOVECOMPLETE) { if (l && ((DEV_BROADCAST_HDR *)l)->dbch_devicetype == DBT_DEVTYP_VOLUME) tell(DRIVES); } return TRUE;
    case WM_CLIPBOARDUPDATE: tell(CLIPBOARD); return 0;
    case WM_QUERYENDSESSION: return TRUE;
    case WM_ENDSESSION: if (w) tell(SESSION_END); return 0;
    }
    if (message == taskbar && taskbar) { taskbar_created(); tray_again(); return 0; }
    return DefWindowProcW(window, message, w, l);
}

HWND listener() {
    static std::once_flag once;
    std::call_once(once, [] {
        HANDLE ready = CreateEventW(nullptr, TRUE, FALSE, nullptr);
        CloseHandle(CreateThread(nullptr, 1 << 20, [](void *ready) -> DWORD {
            shell_thread = GetCurrentThreadId();
            OleInitialize(nullptr);
            WNDCLASSW kind{}; kind.lpfnWndProc = hear; kind.hInstance = self; kind.lpszClassName = one::WINDOW;
            RegisterClassW(&kind);
            // Not one of the windows that only get messages: those don't hear what Windows tells everybody.
            hidden = CreateWindowExW(WS_EX_TOOLWINDOW, one::WINDOW, L"Transformer", WS_POPUP, 0, 0, 0, 0, nullptr, nullptr, self, nullptr);
            RegisterPowerSettingNotification(hidden, &GUID_ACDC_POWER_SOURCE, DEVICE_NOTIFY_WINDOW_HANDLE);
            static const GUID saving = {0xE00958C0, 0xC213, 0x4ACE, {0xAC, 0x77, 0xFE, 0xCC, 0xED, 0x2E, 0xEE, 0xA5}};
            RegisterPowerSettingNotification(hidden, &saving, DEVICE_NOTIFY_WINDOW_HANDLE);
            AddClipboardFormatListener(hidden);
            SetEvent(ready);
            for (MSG m; GetMessageW(&m, nullptr, 0, 0) > 0;) { TranslateMessage(&m); DispatchMessageW(&m); }
            return 0;
        }, ready, 0, nullptr));
        WaitForSingleObject(ready, 10000);
    });
    return hidden;
}
/// By a posted message and not a sent one: while a window answers a sent one, Windows lets it ask nobody else for anything.
static bool run_on(HWND window, const std::function<void()> &work) {
    if (GetWindowThreadProcessId(window, nullptr) == GetCurrentThreadId()) { work(); return true; }
    Job job{work, CreateEventW(nullptr, TRUE, FALSE, nullptr)};
    bool sent = PostMessageW(window, WM_RUN, 0, (LPARAM)&job);
    if (sent) WaitForSingleObject(job.done, INFINITE);
    CloseHandle(job.done);
    return sent;
}
void on_shell(const std::function<void()> &work) { run_on(listener(), work); }
void on_window_later(HWND window, std::function<void()> work) { auto job = new Job{std::move(work), nullptr}; if (!PostMessageW(window, WM_RUN, 0, (LPARAM)job)) delete job; }
void on_shell_later(std::function<void()> work) { on_window_later(listener(), std::move(work)); }
bool on_window(HWND window, const std::function<void()> &work) { return IsWindow(window) && run_on(window, work); }

// MARK: One app at a time

CALL(jboolean, first, jobjectArray arguments, jboolean alone) {
    vector<string> all = texts(env, arguments);
    if (alone && !one::first() && one::send(one::ARGUMENTS, one::pack(all))) return JNI_FALSE;
    listener();
    return JNI_TRUE;
}
CALL(jint, processOfListener) { DWORD id = 0; GetWindowThreadProcessId(listener(), &id); return (jint)id; }

// MARK: Who we are

CALL(void, identity, jbyteArray id) { SetCurrentProcessExplicitAppUserModelID(wtext(env, id).c_str()); }
/// The program that was started, for shortcuts and for Explorer.
CALL(jbyteArray, program) { return bytes(env, one::own_path()); }
CALL(jint, windowsBuild) { return (jint)build(); }
DWORD build() {
    static DWORD number = [] {
        // GetVersionEx says what the program that asks was made for. This one says what's true.
        auto ask = (LONG(WINAPI *)(OSVERSIONINFOW *))GetProcAddress(GetModuleHandleW(L"ntdll.dll"), "RtlGetVersion");
        OSVERSIONINFOW v{sizeof v}; if (ask) ask(&v); return v.dwBuildNumber;
    }();
    return number;
}

// MARK: Explorer and starting with Windows, see one.h

CALL(void, explorerMenu, jboolean on, jbyteArray label) { one::explorer(on, wtext(env, label)); }
CALL(jboolean, hasExplorerMenu) { return one::has_explorer(); }
CALL(void, openWith, jboolean on, jobjectArray endings) { one::open_with(on, wtexts(env, endings)); }
CALL(void, startWithWindows, jboolean on) { one::start_with_windows(on); }
CALL(jboolean, startsWithWindows) { return one::starts_with_windows(); }
CALL(void, registerIdentity, jbyteArray name, jbyteArray picture) { one::identity(wtext(env, name), wtext(env, picture)); }

// MARK: What the computer is up to

/// 0 nothing special, 1 a film or a presentation fills the screen, 2 a game does.
CALL(jint, busyScreen) {
    QUERY_USER_NOTIFICATION_STATE state;
    if (FAILED(SHQueryUserNotificationState(&state))) return 0;
    return state == QUNS_RUNNING_D3D_FULL_SCREEN ? 2 : state == QUNS_BUSY || state == QUNS_PRESENTATION_MODE ? 1 : 0;
}
static jlong power() { // bit 0: on battery, bit 1: saving, above that: how full, 255 for no battery
    SYSTEM_POWER_STATUS s; if (!GetSystemPowerStatus(&s)) return 255 << 2;
    bool none = s.BatteryFlag != 255 && (s.BatteryFlag & 128);
    return (s.ACLineStatus == 0 ? 1 : 0) | (s.SystemStatusFlag == 1 ? 2 : 0) | ((none ? 255 : s.BatteryLifePercent) << 2);
}
CALL(jlong, power) { return power(); }
void power_changed() { static jlong last = -1; jlong now = power(); if (now != last) tell(POWER, {}, last = now); }

static DWORD number(const wchar_t *key, const wchar_t *name, DWORD otherwise) {
    DWORD value = otherwise, size = sizeof value;
    return RegGetValueW(HKEY_CURRENT_USER, key, name, RRF_RT_REG_DWORD, nullptr, &value, &size) == ERROR_SUCCESS ? value : otherwise;
}
static const wchar_t *LOOKS = L"Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize";
bool dark_taskbar() { return !number(LOOKS, L"SystemUsesLightTheme", 0); }
/// Bits: 0 things may move, 1 see-through surfaces, 2 dark apps, 3 dark taskbar, 4 high contrast. From bit 8: the accent colour, red first. From bit 32: size of text in percent.
CALL(jlong, looks) {
    BOOL moves = TRUE; SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, &moves, 0);
    HIGHCONTRASTW contrast{sizeof contrast}; SystemParametersInfoW(SPI_GETHIGHCONTRAST, sizeof contrast, &contrast, 0);
    DWORD accent = number(L"Software\\Microsoft\\Windows\\DWM", L"AccentColor", 0xFFD47800); // blue first
    DWORD scale = number(L"Software\\Microsoft\\Accessibility", L"TextScaleFactor", 100);
    jlong colour = GetRValue(accent) << 16 | GetGValue(accent) << 8 | GetBValue(accent);
    return (moves ? 1 : 0) | (number(LOOKS, L"EnableTransparency", 1) ? 2 : 0) | (number(LOOKS, L"AppsUseLightTheme", 1) ? 0 : 4) | (dark_taskbar() ? 8 : 0)
        | (contrast.dwFlags & HCF_HIGHCONTRASTON ? 16 : 0) | colour << 8 | (jlong)scale << 32;
}
/// Keeps the screen on (a film), or only the computer (a long conversion). Windows shows the reason to who asks for it.
CALL(void, awake, jboolean screen, jboolean work) {
    static std::mutex lock; std::lock_guard guard(lock);
    static HANDLE wish = [] { REASON_CONTEXT why{}; why.Version = POWER_REQUEST_CONTEXT_VERSION; why.Flags = POWER_REQUEST_CONTEXT_SIMPLE_STRING; why.Reason.SimpleReasonString = (LPWSTR)L"Transformer is playing or working"; return PowerCreateRequest(&why); }();
    static bool has[2];
    auto set = [&](bool on, bool &before, POWER_REQUEST_TYPE type) { if (on != before) { if (on) PowerSetRequest(wish, type); else PowerClearRequest(wish, type); before = on; } };
    if (wish == INVALID_HANDLE_VALUE) return;
    set(screen, has[0], PowerRequestDisplayRequired); set(screen || work, has[1], PowerRequestSystemRequired);
}

// MARK: Pictures

HBITMAP bitmap(int width, int height, void **dots) {
    BITMAPV5HEADER head{}; head.bV5Size = sizeof head; head.bV5Width = width; head.bV5Height = -height; head.bV5Planes = 1; head.bV5BitCount = 32; head.bV5Compression = BI_BITFIELDS;
    head.bV5RedMask = 0xFF0000; head.bV5GreenMask = 0xFF00; head.bV5BlueMask = 0xFF; head.bV5AlphaMask = 0xFF000000;
    return CreateDIBSection(nullptr, (BITMAPINFO *)&head, DIB_RGB_COLORS, dots, nullptr, 0);
}
HICON icon_of(const jint *dots, int width, int height) {
    void *to; HBITMAP colour = bitmap(width, height, &to); if (!colour) return nullptr;
    memcpy(to, dots, (size_t)width * height * 4);
    vector<BYTE> none((size_t)((width + 15) / 16 * 2) * height); // what's see-through is in the picture itself
    HBITMAP mask = CreateBitmap(width, height, 1, 1, none.data());
    ICONINFO info{TRUE, 0, 0, mask, colour}; HICON out = CreateIconIndirect(&info);
    DeleteObject(mask); DeleteObject(colour);
    return out;
}
HICON icon_of(JNIEnv *env, jintArray dots, int width) {
    if (!dots || width <= 0) return nullptr;
    vector<jint> all(env->GetArrayLength(dots)); env->GetIntArrayRegion(dots, 0, (jsize)all.size(), all.data());
    return all.size() < (size_t)width * width ? nullptr : icon_of(all.data(), width, (int)(all.size() / width));
}
ComPtr<IWICImagingFactory> imaging() { ComPtr<IWICImagingFactory> out; CoCreateInstance(CLSID_WICImagingFactory, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&out)); return out; }
