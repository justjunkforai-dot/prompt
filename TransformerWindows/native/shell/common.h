// What the parts of shell.dll share. Everything here answers with "didn't work" instead of falling over: Windows is asked for favours, and it may say no.
#pragma once
#define NOMINMAX
// The toolchain's header describes this one twice under C++, because its "boolean" is a byte too.
#define ____FIReference_1_BYTE_INTERFACE_DEFINED__
#define STRICT_TYPED_ITEMIDS
#include <windows.h>
#include <windowsx.h>
#include <jni.h>
#include <shlobj.h>
#include <shobjidl.h>
#include <shellapi.h>
#include <shlwapi.h>
#include <propkey.h>
#include <propvarutil.h>
#include <wincodec.h>
#include <roapi.h>
#include <winstring.h>
#include <inspectable.h>
#include <asyncinfo.h>
#include <wrl/client.h>
#include <algorithm>
#include <atomic>
#include <functional>
#include <map>
#include <mutex>
#include <string>
#include <vector>

using Microsoft::WRL::ComPtr;
using std::string; using std::vector; using std::wstring;

#define CALL(type, name, ...) extern "C" JNIEXPORT type JNICALL Java_com_transformer_anyformat_pc_ShellNative_##name(JNIEnv *env, jobject, ##__VA_ARGS__)

// MARK: Things that happen. The numbers are the same as in ShellNative.kt.
enum Event {
    ARGUMENTS = 1, QUIT, SETTINGS, SCREENS, POWER, DRIVES, CLIPBOARD, SESSION_END,
    MEDIA_BUTTON = 20, MEDIA_SEEK, MEDIA_SHUFFLE, MEDIA_REPEAT, MEDIA_SPEED,
    THUMB = 30, TRAY, TRAY_MENU, TOAST, TOAST_GONE,
    VOLUME = 40, DEVICES,
    WINDOW_MOVED = 50, BAR_BUTTON,
};
/// Tells Kotlin. From any thread; it arrives there on the thread for windows.
void tell(Event what, const string &text = {}, long long a = 0, long long b = 0);

// MARK: Text. Windows wants 16 bits, everything else is UTF-8.
wstring wide(const char *text, int size = -1);
inline wstring wide(const string &text) { return wide(text.data(), (int)text.size()); }
string narrow(const wchar_t *text, int size = -1);
inline string narrow(const wstring &text) { return narrow(text.data(), (int)text.size()); }
/// Path with the prefix that allows more than 260 letters. For the plain functions of Windows, not for Explorer's.
wstring long_path(const wstring &path);

string text(JNIEnv *env, jbyteArray bytes);
inline wstring wtext(JNIEnv *env, jbyteArray bytes) { return wide(text(env, bytes)); }
jbyteArray bytes(JNIEnv *env, const void *data, size_t size);
inline jbyteArray bytes(JNIEnv *env, const string &s) { return bytes(env, s.data(), s.size()); }
inline jbyteArray bytes(JNIEnv *env, const wstring &s) { return bytes(env, narrow(s)); }
vector<string> texts(JNIEnv *env, jobjectArray list);
vector<wstring> wtexts(JNIEnv *env, jobjectArray list);
jobjectArray list(JNIEnv *env, const vector<string> &all);
/// Fields of one line: names of files and devices never have a tab in them.
string row(std::initializer_list<string> fields);

// MARK: Threads
extern HINSTANCE self;
/// The hidden window. It belongs to a thread of its own that lives as long as the app: Windows' taskbar, media buttons and dialogs want to talk to one that listens.
HWND listener();
/// Does it on that thread and waits. Never call this from a window procedure.
void on_shell(const std::function<void()> &work);
/// Does it there later.
void on_shell_later(std::function<void()> work);
/// Does it on the thread the window belongs to, and waits.
bool on_window(HWND window, const std::function<void()> &work);
/// The main button of the mouse, whichever that is.
bool is_pressed();
void on_window_later(HWND window, std::function<void()> work);
/// Something to do, posted to a window. Whoever waits owns it; nobody waits when there's no "done".
struct Job { std::function<void()> work; HANDLE done; };
void do_job(LPARAM job);
constexpr UINT WM_RUN = WM_APP + 71, WM_TRAY = WM_APP + 72;

/// COM for the length of a call, on threads that belong to Java.
struct Com {
    HRESULT started;
    explicit Com(bool apartment = false) { started = CoInitializeEx(nullptr, (apartment ? COINIT_APARTMENTTHREADED : COINIT_MULTITHREADED) | COINIT_DISABLE_OLE1DDE); }
    ~Com() { if (SUCCEEDED(started)) CoUninitialize(); }
};
struct Memory { void *p = nullptr; ~Memory() { CoTaskMemFree(p); } };

// MARK: Windows Runtime
struct HText {
    HSTRING h = nullptr;
    HText() = default;
    explicit HText(const wstring &s) { WindowsCreateString(s.c_str(), (UINT32)s.size(), &h); }
    ~HText() { WindowsDeleteString(h); }
    HText(const HText &) = delete;
    operator HSTRING() const { return h; }
    HSTRING *operator&() { WindowsDeleteString(h); h = nullptr; return &h; }
    wstring str() const { UINT32 n; const wchar_t *p = WindowsGetStringRawBuffer(h, &n); return wstring(p, n); }
};
template <class T> ComPtr<T> factory(const wchar_t *name) { ComPtr<T> out; HText n{name}; if (FAILED(RoGetActivationFactory(n, __uuidof(T), (void **)out.GetAddressOf()))) out.Reset(); return out; }
template <class T> ComPtr<T> make(const wchar_t *name) { ComPtr<IInspectable> any; ComPtr<T> out; HText n{name}; if (SUCCEEDED(RoActivateInstance(n, &any))) any.As(&out); return out; }
/// Waits for something that takes a while. Only on a thread of its own.
template <class T> bool wait(T *operation, DWORD limit) {
    ComPtr<IAsyncInfo> info; AsyncStatus status = Started;
    if (!operation || FAILED(operation->QueryInterface(__uuidof(IAsyncInfo), (void **)info.GetAddressOf()))) return false;
    for (ULONGLONG start = GetTickCount64(); SUCCEEDED(info->get_Status(&status)) && status == Started; Sleep(5)) if (GetTickCount64() - start > limit) { info->Cancel(); return false; }
    return status == Completed;
}
/// Turns a function into something Windows can call when an event happens.
template <class I, class A, class B, class F> struct Listener final : I {
    std::atomic<ULONG> count{1}; F work;
    explicit Listener(F f) : work(std::move(f)) {}
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID id, void **out) override {
        if (id == __uuidof(I) || id == IID_IUnknown || id == IID_IAgileObject) { *out = this; AddRef(); return S_OK; }
        *out = nullptr; return E_NOINTERFACE;
    }
    ULONG STDMETHODCALLTYPE AddRef() override { return ++count; }
    ULONG STDMETHODCALLTYPE Release() override { ULONG n = --count; if (!n) delete this; return n; }
    HRESULT STDMETHODCALLTYPE Invoke(A a, B b) override { work(a, b); return S_OK; }
};
template <class I, class A, class B, class F> ComPtr<I> listen(F f) { ComPtr<I> out; out.Attach(new Listener<I, A, B, F>(std::move(f))); return out; }

// MARK: Pictures
/// 32 bits a dot as Java has them (not premultiplied) → an icon.
HICON icon_of(const jint *dots, int width, int height);
HICON icon_of(JNIEnv *env, jintArray dots, int width);
/// A picture for GDI from the top to the bottom, 4 bytes a dot.
HBITMAP bitmap(int width, int height, void **dots);
ComPtr<IWICImagingFactory> imaging();

// MARK: Between the parts
void window_forget(HWND window);
bool taskbar_message(HWND window, UINT message, WPARAM w, LPARAM l);
void taskbar_created();
void tray_message(WPARAM w, LPARAM l);
void tray_again();
bool dark_taskbar();
void power_changed();
/// The build number of Windows: 17763 is 1809, 22000 the first Windows 11, 22621 the one with new backgrounds.
DWORD build();
