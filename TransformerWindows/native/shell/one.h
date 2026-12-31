// One app at a time, and what the app leaves in the registry of the user (never of the whole computer). Shared by shell.dll and TransformerOpen.exe.
#pragma once
#include <windows.h>
#include <shlobj.h>
#include <shlwapi.h>
#include <string>
#include <vector>

namespace one {
constexpr const wchar_t *WINDOW = L"TransformerShell";
constexpr ULONG_PTR ARGUMENTS = 0x7472616E, QUIT = 0x74726171; // what the messages between two starts are about
using std::string; using std::vector; using std::wstring;

inline HWND running() { return FindWindowW(WINDOW, nullptr); }
/// Whether this is the first one. The answer stays true for as long as this program runs.
inline bool first() {
    static const bool is = [] { HANDLE h = CreateMutexW(nullptr, FALSE, L"Local\\Transformer.first"); return h && GetLastError() != ERROR_ALREADY_EXISTS; }();
    return is;
}
/// All words one after the other, with a zero in between.
inline string pack(const vector<string> &words) { string out; for (auto &w : words) { if (&w != &words[0]) out += '\0'; out += w; } return out; }
/// Hands something to the one that runs already; it may just be starting.
inline bool send(ULONG_PTR what, const string &data, int patience = 15000) {
    HWND window; for (int i = 0; !(window = running()) && i < patience; i += 20) Sleep(20);
    DWORD process = 0; if (!window || !GetWindowThreadProcessId(window, &process)) return false;
    AllowSetForegroundWindow(process); // Windows lets only the program in front put another one there
    COPYDATASTRUCT all{what, (DWORD)data.size(), (void *)data.data()}; DWORD_PTR answer = 0;
    return SendMessageTimeoutW(window, WM_COPYDATA, 0, (LPARAM)&all, SMTO_NORMAL, 10000, &answer) && answer;
}

// MARK: Registry

/// What was started: the app itself, not the helper.
inline wstring own_path() {
    wstring path(32768, 0); path.resize(GetModuleFileNameW(nullptr, path.data(), (DWORD)path.size()));
    const wstring helper = L"\\app\\resources\\TransformerOpen.exe";
    return path.size() > helper.size() && !_wcsicmp(path.c_str() + path.size() - helper.size(), helper.c_str()) ? path.substr(0, path.size() - helper.size()) + L"\\Transformer.exe" : path;
}
/// What Explorer calls: the small helper if it's there, because it's twenty times as fast as starting Java.
inline wstring opener() {
    wstring app = own_path(), helper = app.substr(0, app.find_last_of(L'\\')) + L"\\app\\resources\\TransformerOpen.exe";
    return GetFileAttributesW(helper.c_str()) == INVALID_FILE_ATTRIBUTES ? app : helper;
}
inline void put(const wstring &key, const wchar_t *name, const wstring &value) { RegSetKeyValueW(HKEY_CURRENT_USER, key.c_str(), name, REG_SZ, value.c_str(), (DWORD)((value.size() + 1) * 2)); }
inline wstring get(const wstring &key, const wchar_t *name) {
    wchar_t out[2048]; DWORD size = sizeof out;
    return RegGetValueW(HKEY_CURRENT_USER, key.c_str(), name, RRF_RT_REG_SZ, nullptr, out, &size) == ERROR_SUCCESS ? out : L"";
}
inline void drop(const wstring &key) { RegDeleteTreeW(HKEY_CURRENT_USER, key.c_str()); }
inline void drop(const wstring &key, const wchar_t *name) { RegDeleteKeyValueW(HKEY_CURRENT_USER, key.c_str(), name); }
inline void changed() { SHChangeNotify(SHCNE_ASSOCCHANGED, SHCNF_IDLIST, nullptr, nullptr); }

const wstring CLASSES = L"Software\\Classes\\", RUN = L"Software\\Microsoft\\Windows\\CurrentVersion\\Run", OWN = L"Software\\Transformer";

inline bool has_explorer() { return !get(CLASSES + L"*\\shell\\Transformer\\command", nullptr).empty(); }
/// "Convert with Transformer" when somebody clicks a file with the right button.
inline void explorer(bool on, const wstring &label = L"Convert with Transformer") {
    for (const wchar_t *kind : {L"*", L"Directory"}) {
        const wstring key = CLASSES + kind + L"\\shell\\Transformer";
        drop(key);
        if (!on) continue;
        put(key, L"MUIVerb", label); put(key, L"Icon", own_path() + L",0"); put(key, L"MultiSelectModel", L"Player");
        put(key + L"\\command", nullptr, L"\"" + opener() + L"\" --convert \"%1\"");
    }
    changed();
}
inline void forget_open_with() {
    drop(CLASSES + L"Transformer.File"); drop(CLASSES + L"Applications\\Transformer.exe"); drop(OWN); drop(L"Software\\RegisteredApplications", L"Transformer");
    HKEY all; if (RegOpenKeyExW(HKEY_CURRENT_USER, L"Software\\Classes", 0, KEY_READ, &all)) return;
    vector<wstring> endings; wchar_t name[256];
    for (DWORD i = 0, n = 256; RegEnumKeyExW(all, i, name, &n, nullptr, nullptr, nullptr, nullptr) == ERROR_SUCCESS; i++, n = 256) if (name[0] == '.') endings.push_back(name);
    RegCloseKey(all);
    for (auto &ending : endings) {
        const wstring key = CLASSES + ending + L"\\OpenWithProgids";
        if (RegGetValueW(HKEY_CURRENT_USER, key.c_str(), L"Transformer.File", RRF_RT_ANY, nullptr, nullptr, nullptr)) continue;
        drop(key, L"Transformer.File");
        // Keys that only existed for us go too. This function doesn't touch keys that have others below them.
        for (const wstring &k : {key, CLASSES + ending}) {
            HKEY h; DWORD values = 1, below = 1;
            if (!RegOpenKeyExW(HKEY_CURRENT_USER, k.c_str(), 0, KEY_READ, &h)) { RegQueryInfoKeyW(h, nullptr, nullptr, nullptr, &below, nullptr, nullptr, &values, nullptr, nullptr, nullptr, nullptr); RegCloseKey(h); }
            if (!values && !below) RegDeleteKeyW(HKEY_CURRENT_USER, k.c_str());
        }
    }
}
/// Puts the app into "Open with" and into Windows' list of default apps. Which app opens what stays the choice of the user: Windows allows nothing else.
inline void open_with(bool on, const vector<wstring> &endings) {
    forget_open_with();
    if (on) {
        const wstring app = own_path(), command = L"\"" + opener() + L"\" \"%1\"";
        put(CLASSES + L"Transformer.File", nullptr, L"File for Transformer"); put(CLASSES + L"Transformer.File\\DefaultIcon", nullptr, app + L",0"); put(CLASSES + L"Transformer.File\\shell\\open\\command", nullptr, command);
        const wstring known = CLASSES + L"Applications\\Transformer.exe";
        put(known, L"FriendlyAppName", L"Transformer"); put(known + L"\\shell\\open\\command", nullptr, command); put(known + L"\\DefaultIcon", nullptr, app + L",0");
        put(OWN + L"\\Capabilities", L"ApplicationName", L"Transformer"); put(OWN + L"\\Capabilities", L"ApplicationDescription", L"Opens, converts and plays anything"); put(OWN + L"\\Capabilities", L"ApplicationIcon", app + L",0");
        for (auto &ending : endings) {
            const wstring dot = L"." + ending;
            put(known + L"\\SupportedTypes", dot.c_str(), L""); put(OWN + L"\\Capabilities\\FileAssociations", dot.c_str(), L"Transformer.File"); put(CLASSES + dot + L"\\OpenWithProgids", L"Transformer.File", L"");
        }
        put(L"Software\\RegisteredApplications", L"Transformer", OWN + L"\\Capabilities");
    }
    changed();
}
inline bool starts_with_windows() { return !get(RUN, L"Transformer").empty(); }
inline void start_with_windows(bool on) { if (on) put(RUN, L"Transformer", L"\"" + own_path() + L"\" --hidden"); else drop(RUN, L"Transformer"); }
/// Name and picture on notifications, and links like transformer:search, for the app that runs without having been installed. The installer writes the same.
inline void identity(const wstring &id, const wstring &picture) {
    const wstring key = CLASSES + L"AppUserModelId\\" + id, link = CLASSES + L"transformer";
    put(key, L"DisplayName", L"Transformer"); put(key, L"IconUri", picture);
    put(link, nullptr, L"URL:Transformer"); put(link, L"URL Protocol", L""); put(link + L"\\DefaultIcon", nullptr, own_path() + L",0"); put(link + L"\\shell\\open\\command", nullptr, L"\"" + opener() + L"\" \"%1\"");
}
inline void forget(const wstring &id) { explorer(false); forget_open_with(); start_with_windows(false); drop(CLASSES + L"AppUserModelId\\" + id); drop(CLASSES + L"transformer"); changed(); }
}
