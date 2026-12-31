// The small tools behind main.cpp: JSON lines, texts, files for documents, and what the web engine calls back.
#pragma once
#ifndef UNICODE
#define UNICODE
#endif
#define NOMINMAX
#include <windows.h>
#include <dwmapi.h>
#include <shellapi.h>
#include <shlwapi.h>
#include <objidl.h>
#include <oaidl.h>
#include <eventtoken.h>
#include <algorithm>
#include <functional>
#include <map>
#include <memory>
#include <string>
#include <vector>
// The engine's interfaces carry their numbers the way Microsoft's compiler writes them. Clang can read that, once it's asked directly.
#undef __uuidof
#include <wrl/client.h>
#undef MIDL_INTERFACE
#define MIDL_INTERFACE(number) struct __declspec(uuid(number)) __declspec(novtable)
#include "WebView2.h"
using Microsoft::WRL::ComPtr;

inline constexpr wchar_t DOCUMENT[] = L"https://document.transformer/";

/** Text that the engine hands over, to be given back. */
struct Text { LPWSTR p = nullptr; Text() = default; Text(const Text &) = delete; ~Text() { CoTaskMemFree(p); } LPWSTR *operator&() { return &p; } std::wstring str() const { return p ? p : L""; } };
std::string utf8(const std::wstring &text);
std::wstring wide(const std::string &text);
inline bool starts(const std::wstring &text, const std::wstring &with) { return text.size() >= with.size() && _wcsnicmp(text.c_str(), with.c_str(), with.size()) == 0; }
std::wstring host(const std::wstring &address);
std::wstring problem(HRESULT result);
bool looksLikeMedia(const std::wstring &address, const std::wstring &type);
std::string base64(IStream *stream);
/** The file an address of a document stands for, when it lies in the folder. Otherwise nothing. */
ComPtr<IStream> fileFor(const std::wstring &address, const std::wstring &folder, std::wstring &type);

/** One line from the app: names with plain values. */
struct Message {
    std::map<std::string, std::string> parts;
    bool read(const std::string &line);
    bool has(const char *name) const { return parts.count(name); }
    std::string operator[](const char *name) const { auto found = parts.find(name); return found == parts.end() ? "" : found->second; }
    std::wstring text(const char *name) const { return wide((*this)[name]); }
    int number(const char *name, int otherwise = 0) const { return has(name) ? int(strtod((*this)[name].c_str(), nullptr)) : otherwise; }
    double real(const char *name, double otherwise) const { return has(name) ? strtod((*this)[name].c_str(), nullptr) : otherwise; }
    bool is(const char *name) const { return (*this)[name] == "true"; }
};
/** One line to the app. */
struct Line {
    std::string text;
    Line() = default;
    explicit Line(const char *event, int view = 0) { (*this)("event", std::string(event)); if (view) (*this)("view", view); }
    Line &raw(const char *name, const std::string &value) { text += (text.empty() ? "\"" : ",\"") + std::string(name) + "\":" + value; return *this; }
    Line &operator()(const char *name, const std::string &value);
    Line &operator()(const char *name, const std::wstring &value) { return (*this)(name, utf8(value)); }
    Line &operator()(const char *name, int value) { return raw(name, std::to_string(value)); }
    Line &operator()(const char *name, double value);
    Line &operator()(const char *name, bool value) { return raw(name, value ? "true" : "false"); }
    std::string whole() const { return "{" + text + "}"; }
};
void say(const Line &line);
inline void answer(int id, const std::string &json) { if (id) say(Line()("answer", id).raw("result", json)); }
inline void refuse(int id, const std::wstring &why) { if (id) say(Line()("answer", id)("error", why)); }

/** A page and the window it's in. Numbers below 0 are small windows that a page has opened. */
struct View {
    int number = 0;
    HWND window = nullptr, parent = nullptr, root = nullptr, keys = nullptr;
    bool isApart = false, isSmall = false, isShown = false, hasPage = false, wantsFocus = false, isClear = false;
    double scale = 1;
    std::wstring folder;
    ComPtr<ICoreWebView2Controller> control; ComPtr<ICoreWebView2> page;
    std::vector<Message> waiting;
    /** Not only for taking pictures of. */
    bool isSeen() const { return root || isApart; }
};
std::shared_ptr<View> find(int number);
void fit(View &view);
void finish(int number);
void obey(Message &message);
void newWindow(int number, ICoreWebView2 *page, ICoreWebView2NewWindowRequestedEventArgs *what);

/** Something the engine calls: when<TheHandler>([](…) { … }) */
template <class I, class M = decltype(&I::Invoke)> struct Call;
template <class I, class... A> struct Call<I, HRESULT (STDMETHODCALLTYPE I::*)(A...)> final : I {
    std::function<void(A...)> what; LONG count = 0;
    explicit Call(std::function<void(A...)> what) : what(std::move(what)) {}
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID id, void **out) override { if (id != __uuidof(I) && id != IID_IUnknown) { *out = nullptr; return E_NOINTERFACE; } *out = this; AddRef(); return S_OK; }
    ULONG STDMETHODCALLTYPE AddRef() override { return ULONG(InterlockedIncrement(&count)); }
    ULONG STDMETHODCALLTYPE Release() override { LONG left = InterlockedDecrement(&count); if (!left) delete this; return ULONG(left); }
    HRESULT STDMETHODCALLTYPE Invoke(A... a) override { what(a...); return S_OK; }
};
/** Keeps a handler until the engine has it. */
template <class I> struct Kept { ComPtr<Call<I>> call; operator I *() const { return call.Get(); } };
template <class I, class F> Kept<I> when(F what) { return {ComPtr<Call<I>>(new Call<I>(what))}; }

struct Options final : ICoreWebView2EnvironmentOptions {
    std::wstring arguments; LONG count = 1;
    static HRESULT give(const std::wstring &text, LPWSTR *out) { return SHStrDupW(text.c_str(), out); }
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID id, void **out) override { if (id != __uuidof(ICoreWebView2EnvironmentOptions) && id != IID_IUnknown) { *out = nullptr; return E_NOINTERFACE; } *out = this; AddRef(); return S_OK; }
    ULONG STDMETHODCALLTYPE AddRef() override { return ULONG(InterlockedIncrement(&count)); }
    ULONG STDMETHODCALLTYPE Release() override { return ULONG(InterlockedDecrement(&count)); }
    HRESULT STDMETHODCALLTYPE get_AdditionalBrowserArguments(LPWSTR *value) override { return give(arguments, value); }
    HRESULT STDMETHODCALLTYPE put_AdditionalBrowserArguments(LPCWSTR) override { return E_NOTIMPL; }
    HRESULT STDMETHODCALLTYPE get_Language(LPWSTR *value) override { *value = nullptr; return S_OK; }
    HRESULT STDMETHODCALLTYPE put_Language(LPCWSTR) override { return E_NOTIMPL; }
    /** The oldest that will do. Whatever is newer than that is asked for politely. */
    HRESULT STDMETHODCALLTYPE get_TargetCompatibleBrowserVersion(LPWSTR *value) override { return give(L"100.0.1185.0", value); }
    HRESULT STDMETHODCALLTYPE put_TargetCompatibleBrowserVersion(LPCWSTR) override { return E_NOTIMPL; }
    HRESULT STDMETHODCALLTYPE get_AllowSingleSignOnUsingOSPrimaryAccount(BOOL *allow) override { *allow = FALSE; return S_OK; }
    HRESULT STDMETHODCALLTYPE put_AllowSingleSignOnUsingOSPrimaryAccount(BOOL) override { return E_NOTIMPL; }
};
