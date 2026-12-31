// The button in the taskbar, its jump list, the picture next to the clock, and notifications.
#include "common.h"
#include "one.h"
#include <uxtheme.h>
#include <windows.foundation.h>
#include <windows.data.xml.dom.h>
#include <windows.ui.notifications.h>

// MARK: The button in the taskbar

struct Thumb { HICON icon; wstring tip; DWORD flags; };
struct Button { vector<Thumb> thumbs; bool made = false; TBPFLAG state = TBPF_NOPROGRESS; ULONGLONG done = 0; HICON badge = nullptr; wstring says; };
static std::map<HWND, Button> buttons;     // only on the thread of the hidden window
static UINT created() { static const UINT m = RegisterWindowMessageW(L"TaskbarButtonCreated"); return m; }

static ITaskbarList4 *bar() {
    static ComPtr<ITaskbarList4> list; static bool tried;
    if (!tried) { tried = true; if (FAILED(CoCreateInstance(CLSID_TaskbarList, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&list))) || FAILED(list->HrInit())) list.Reset(); }
    return list.Get();
}
static void show_thumbs(HWND window, Button &b) {
    if (!bar() || b.thumbs.empty()) return;
    THUMBBUTTON all[7]{}; const UINT n = (UINT)std::min<size_t>(7, b.thumbs.size());
    for (UINT i = 0; i < 7; i++) { // the number of buttons can't change later, so there are always seven and some are hidden
        all[i].iId = 100 + i; all[i].dwMask = THUMBBUTTONMASK(THB_FLAGS | (i < n ? THB_ICON | THB_TOOLTIP : 0)); all[i].dwFlags = i < n ? (THUMBBUTTONFLAGS)b.thumbs[i].flags : THBF_HIDDEN;
        if (i < n) { all[i].hIcon = b.thumbs[i].icon; wcsncpy(all[i].szTip, b.thumbs[i].tip.c_str(), 259); }
    }
    if (!b.made) b.made = SUCCEEDED(bar()->ThumbBarAddButtons(window, 7, all)); else bar()->ThumbBarUpdateButtons(window, 7, all);
}
static void show_all(HWND window, Button &b) {
    show_thumbs(window, b);
    if (!bar()) return;
    if (b.state != TBPF_NOPROGRESS) { bar()->SetProgressState(window, b.state); if (b.state != TBPF_INDETERMINATE) bar()->SetProgressValue(window, b.done, 1000); }
    if (b.badge) bar()->SetOverlayIcon(window, b.badge, b.says.c_str());
}
/// From the window itself. Answers what's about the taskbar.
bool taskbar_message(HWND window, UINT message, WPARAM w, LPARAM) {
    // The button is there, for the first time or again after Explorer has been restarted. Only now it takes anything.
    if (message == created()) { on_shell_later([window] { auto &b = buttons[window]; b.made = false; show_all(window, b); }); return false; }
    if (message == WM_COMMAND && HIWORD(w) == THBN_CLICKED) { tell(THUMB, {}, LOWORD(w) - 100, (long long)window); return true; }
    return false;
}
void taskbar_created() {}
void window_forget(HWND window) {
    on_shell_later([window] { auto found = buttons.find(window); if (found == buttons.end()) return; for (auto &t : found->second.thumbs) DestroyIcon(t.icon); if (found->second.badge) DestroyIcon(found->second.badge); buttons.erase(found); });
}

/// Up to seven buttons under the small picture of the window. Flags as Windows has them: 1 can't be pressed, 8 hidden, 0x10 not a button.
CALL(void, thumbs, jlong window, jobjectArray icons, jint size, jobjectArray tips, jintArray flags) {
    vector<Thumb> all; auto words = wtexts(env, tips); vector<jint> f(words.size()); env->GetIntArrayRegion(flags, 0, (jsize)f.size(), f.data());
    for (size_t i = 0; i < words.size(); i++) { auto dots = (jintArray)env->GetObjectArrayElement(icons, (jsize)i); all.push_back({icon_of(env, dots, size), words[i], (DWORD)f[i]}); env->DeleteLocalRef(dots); }
    HWND h = (HWND)window;
    on_shell_later([h, all = std::move(all)]() mutable {
        auto &b = buttons[h]; auto old = std::move(b.thumbs); b.thumbs = std::move(all); show_thumbs(h, b);
        for (auto &t : old) DestroyIcon(t.icon);
    });
}
/// 0 none, 1 runs without an end in sight, 2 green, 4 red, 8 yellow.
CALL(void, taskProgress, jlong window, jint state, jdouble part) {
    on_shell_later([=] {
        HWND h = (HWND)window; auto &b = buttons[h]; b.state = (TBPFLAG)state; b.done = (ULONGLONG)(std::clamp(part, 0.0, 1.0) * 1000);
        if (!bar()) return;
        bar()->SetProgressState(h, b.state); if (state > 1) bar()->SetProgressValue(h, b.done, 1000);
    });
}
CALL(void, taskBadge, jlong window, jintArray dots, jint size, jbyteArray says) {
    HICON icon = icon_of(env, dots, size); wstring words = wtext(env, says);
    on_shell_later([=] { HWND h = (HWND)window; auto &b = buttons[h]; HICON old = b.badge; b.badge = icon; b.says = words; if (bar()) bar()->SetOverlayIcon(h, icon, words.c_str()); if (old) DestroyIcon(old); });
}
CALL(void, taskFullScreen, jlong window, jboolean on) { on_shell_later([=] { if (bar()) bar()->MarkFullscreenWindow((HWND)window, on); }); }
CALL(jboolean, darkTaskbar) { return dark_taskbar(); }

// MARK: The list on a right click on the taskbar

static ComPtr<IShellLinkW> door(const wstring &title, const wstring &argument, const wstring &icon, const wstring &about) {
    ComPtr<IShellLinkW> link; if (FAILED(CoCreateInstance(CLSID_ShellLink, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&link)))) return nullptr;
    link->SetPath(one::opener().c_str()); link->SetArguments((L"\"" + argument + L"\"").c_str()); if (!icon.empty()) link->SetIconLocation(icon.c_str(), 0); if (!about.empty()) link->SetDescription(about.c_str());
    ComPtr<IPropertyStore> facts; PROPVARIANT v; if (FAILED(link.As(&facts)) || FAILED(InitPropVariantFromString(title.c_str(), &v))) return nullptr;
    facts->SetValue(PKEY_Title, v); facts->Commit(); PropVariantClear(&v);
    return link;
}
/// Every entry: title, link (transformer:…), icon file (.ico), what it says when the mouse rests on it. "group" is the title over the second part.
CALL(jboolean, jumpList, jbyteArray id, jobjectArray tasks, jbyteArray group, jobjectArray entries) {
    const wstring app = wtext(env, id), title = wtext(env, group); const auto top = wtexts(env, tasks), below = wtexts(env, entries); bool done = false;
    on_shell([&] {
        ComPtr<ICustomDestinationList> list; ComPtr<IObjectArray> removed; UINT room = 0;
        if (FAILED(CoCreateInstance(CLSID_DestinationList, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&list)))) return;
        list->SetAppID(app.c_str()); if (FAILED(list->BeginList(&room, IID_PPV_ARGS(&removed)))) return;
        // What somebody has thrown out of the list must not be put in again; Windows takes offence and refuses the whole list.
        vector<wstring> gone; UINT n = 0; if (removed) removed->GetCount(&n);
        for (UINT i = 0; i < n; i++) { ComPtr<IShellLinkW> link; wchar_t words[2048]; if (SUCCEEDED(removed->GetAt(i, IID_PPV_ARGS(&link))) && SUCCEEDED(link->GetArguments(words, 2048))) gone.push_back(words); }
        auto fill = [&](const vector<wstring> &all, size_t most) {
            ComPtr<IObjectCollection> out; if (FAILED(CoCreateInstance(CLSID_EnumerableObjectCollection, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&out)))) return ComPtr<IObjectArray>();
            UINT count = 0;
            for (size_t i = 0; i + 3 < all.size() && count < most; i += 4) {
                if (std::find(gone.begin(), gone.end(), L"\"" + all[i + 1] + L"\"") != gone.end()) continue;
                if (auto link = door(all[i], all[i + 1], all[i + 2], all[i + 3])) { out->AddObject(link.Get()); count++; }
            }
            ComPtr<IObjectArray> array; if (count) out.As(&array); return array;
        };
        if (auto links = fill(below, std::max(room, 4u))) list->AppendCategory(title.c_str(), links.Get()); // fails when somebody has turned off recent things in Windows
        if (auto links = fill(top, 8)) list->AddUserTasks(links.Get());
        done = SUCCEEDED(list->CommitList());
    });
    return done;
}

// MARK: Next to the clock

static NOTIFYICONDATAW tray{};
static vector<wstring> menu_words; static vector<int> menu_flags;
constexpr UINT_PTR TRAY_ID = 1;

/// Menus in the colour of the taskbar. Windows' own apps ask for it this way; if the door isn't there any more, menus stay light.
static void dark_menus() {
    static bool once; if (once || build() < 18362) return; once = true;
    if (HMODULE m = LoadLibraryExW(L"uxtheme.dll", nullptr, LOAD_LIBRARY_SEARCH_SYSTEM32)) if (auto prefer = (int(WINAPI *)(int))GetProcAddress(m, MAKEINTRESOURCEA(135))) prefer(2);
}
CALL(jboolean, trayShow, jintArray dots, jint size, jbyteArray tip) {
    HICON icon = icon_of(env, dots, size); const wstring words = wtext(env, tip); bool done = false;
    on_shell([&] {
        dark_menus();
        bool fresh = !tray.cbSize; HICON old = tray.hIcon;
        tray.cbSize = sizeof tray; tray.hWnd = listener(); tray.uID = TRAY_ID; tray.uFlags = NIF_ICON | NIF_TIP | NIF_MESSAGE | NIF_SHOWTIP; tray.uCallbackMessage = WM_TRAY; tray.hIcon = icon;
        wcsncpy(tray.szTip, words.c_str(), 127); tray.szTip[127] = 0;
        done = Shell_NotifyIconW(fresh ? NIM_ADD : NIM_MODIFY, &tray);
        if (fresh) { tray.uVersion = NOTIFYICON_VERSION_4; Shell_NotifyIconW(NIM_SETVERSION, &tray); }
        if (old) DestroyIcon(old);
    });
    return done;
}
void tray_again() { if (tray.cbSize) { Shell_NotifyIconW(NIM_ADD, &tray); Shell_NotifyIconW(NIM_SETVERSION, &tray); } }
CALL(void, trayHide) { on_shell([] { if (!tray.cbSize) return; Shell_NotifyIconW(NIM_DELETE, &tray); if (tray.hIcon) DestroyIcon(tray.hIcon); tray = {}; }); }
/// Flags: 1 a line, 2 has a tick, 4 can't be chosen, 8 bold.
CALL(void, trayMenu, jobjectArray words, jintArray flags) {
    auto w = wtexts(env, words); vector<int> f(w.size()); env->GetIntArrayRegion(flags, 0, (jsize)f.size(), (jint *)f.data());
    on_shell_later([w = std::move(w), f = std::move(f)] { menu_words = w; menu_flags = f; });
}
void tray_message(WPARAM w, LPARAM l) {
    const POINT p{GET_X_LPARAM(w), GET_Y_LPARAM(w)};
    switch (LOWORD(l)) {
    case NIN_SELECT: case NIN_KEYSELECT: tell(TRAY, {}, p.x, p.y); break;
    case WM_CONTEXTMENU: {
        if (menu_words.empty()) { tell(TRAY, "menu", p.x, p.y); break; }
        HMENU menu = CreatePopupMenu(); const auto words = menu_words; const auto flags = menu_flags;
        for (size_t i = 0; i < words.size(); i++) {
            const int f = flags[i]; wstring shown = words[i]; for (size_t at = 0; (at = shown.find(L'&', at)) != wstring::npos; at += 2) shown.insert(at, 1, L'&');
            AppendMenuW(menu, f & 1 ? MF_SEPARATOR : MF_STRING | (f & 2 ? MF_CHECKED : 0) | (f & 4 ? MF_GRAYED : 0), i + 1, shown.c_str());
            if (f & 8) SetMenuDefaultItem(menu, (UINT)i, TRUE);
        }
        SetForegroundWindow(listener()); // otherwise the menu stays when somebody clicks elsewhere
        UINT chosen = TrackPopupMenuEx(menu, TPM_RETURNCMD | TPM_NONOTIFY | TPM_RIGHTBUTTON | (GetSystemMetrics(SM_MENUDROPALIGNMENT) ? TPM_RIGHTALIGN : 0), p.x, p.y, listener(), nullptr);
        PostMessageW(listener(), WM_NULL, 0, 0); DestroyMenu(menu);
        if (chosen) tell(TRAY_MENU, {}, chosen - 1);
        break;
    }
    case NIN_BALLOONUSERCLICK: tell(TOAST, narrow(tray.szInfoTitle)); break;
    }
}

// MARK: Notifications

using namespace ABI::Windows::UI::Notifications;
using ABI::Windows::Data::Xml::Dom::IXmlDocument;
using ABI::Windows::Data::Xml::Dom::IXmlDocumentIO;
using ABI::Windows::Foundation::ITypedEventHandler;
static std::map<string, ComPtr<IToastNotification>> toasts;   // only on the thread of the hidden window

/// "xml" is written in Kotlin. A click comes back with "tag", a tab, and what the button or the whole thing is called in there.
CALL(jboolean, toast, jbyteArray app, jbyteArray tag, jbyteArray xml) {
    const wstring id = wtext(env, app), what = wtext(env, xml); const string name = text(env, tag); bool done = false;
    on_shell([&] {
        auto from = factory<IToastNotificationManagerStatics>(RuntimeClass_Windows_UI_Notifications_ToastNotificationManager);
        auto maker = factory<IToastNotificationFactory>(RuntimeClass_Windows_UI_Notifications_ToastNotification);
        auto page = make<IXmlDocument>(RuntimeClass_Windows_Data_Xml_Dom_XmlDocument);
        ComPtr<IXmlDocumentIO> in; ComPtr<IToastNotifier> notifier; ComPtr<IToastNotification> toast; ComPtr<IToastNotification2> marked; EventRegistrationToken token;
        if (!from || !maker || !page || FAILED(page.As(&in)) || FAILED(in->LoadXml(HText(what))) || FAILED(from->CreateToastNotifierWithId(HText(id), &notifier)) || !notifier) return;
        NotificationSetting setting; if (SUCCEEDED(notifier->get_Setting(&setting)) && setting != NotificationSetting_Enabled) return;
        if (FAILED(maker->CreateToastNotification(page.Get(), &toast)) || !toast) return;
        if (SUCCEEDED(toast.As(&marked))) { marked->put_Tag(HText(wide(name).substr(0, 60))); marked->put_Group(HText(L"transformer")); }
        toast->add_Activated(listen<ITypedEventHandler<ToastNotification *, IInspectable *>, IToastNotification *, IInspectable *>([name](IToastNotification *, IInspectable *e) {
            ComPtr<IToastActivatedEventArgs> args; HText words; if (e && SUCCEEDED(e->QueryInterface(__uuidof(IToastActivatedEventArgs), (void **)args.GetAddressOf()))) args->get_Arguments(&words);
            tell(TOAST, name + "\t" + narrow(words.str()));
        }).Get(), &token);
        done = SUCCEEDED(notifier->Show(toast.Get()));
        if (done) { if (toasts.size() > 40) toasts.clear(); toasts[name] = toast; } // who lets go of it doesn't hear about the click
    });
    return done;
}
/// All of them, or the one with this tag. A click on one that's left over from last time would go nowhere.
CALL(void, toastsAway, jbyteArray app, jbyteArray tag) {
    const wstring id = wtext(env, app), one = wtext(env, tag);
    on_shell_later([=] {
        ComPtr<IToastNotificationManagerStatics2> two; ComPtr<IToastNotificationHistory> history;
        auto from = factory<IToastNotificationManagerStatics>(RuntimeClass_Windows_UI_Notifications_ToastNotificationManager);
        if (!from || FAILED(from.As(&two)) || FAILED(two->get_History(&history))) return;
        if (one.empty()) { history->ClearWithId(HText(id)); toasts.clear(); } else { history->RemoveGroupedTagWithId(HText(one.substr(0, 60)), HText(L"transformer"), HText(id)); toasts.erase(narrow(one)); }
    });
}
/// The older kind, out of the picture next to the clock, for when the new one doesn't work.
CALL(jboolean, balloon, jbyteArray title, jbyteArray body) {
    const wstring t = wtext(env, title), b = wtext(env, body); bool done = false;
    on_shell([&] {
        if (!tray.cbSize) return;
        NOTIFYICONDATAW n = tray; n.uFlags = NIF_INFO; n.dwInfoFlags = NIIF_USER | NIIF_LARGE_ICON | NIIF_RESPECT_QUIET_TIME; wcsncpy(n.szInfoTitle, t.c_str(), 63); wcsncpy(n.szInfo, b.c_str(), 255);
        wcsncpy(tray.szInfoTitle, t.c_str(), 63); done = Shell_NotifyIconW(NIM_MODIFY, &n);
    });
    return done;
}
