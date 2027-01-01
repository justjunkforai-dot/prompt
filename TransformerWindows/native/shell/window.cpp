// A window that draws its own title bar and still is a real window of Windows: shadow, round corners, snapping to the edges, the layouts over the maximize button, the system menu.
#include "common.h"
#include <dwmapi.h>
#include <jawt.h>
#include <jawt_md.h>

struct Bar {
    WNDPROC before = nullptr;
    std::map<HWND, WNDPROC> inside;      // the windows in the window: Compose draws in one of them, and it covers everything
    int height = 0;                      // of the title bar, 0: Windows draws its own, 1: there's none, and the app moves the window with grab()
    vector<RECT> holes;                  // what's in the title bar but isn't for moving the window: buttons, the search field
    RECT buttons[3]{};                   // minimize, maximize, close
    bool resizable = true, full = false;
    bool tracking = false;
    int over = 0, down = 0;              // the button under the mouse and the one it holds: 1 minimize, 2 maximize, 3 close
    WINDOWPLACEMENT place{sizeof(WINDOWPLACEMENT)}; LONG_PTR style = 0;
    HMONITOR monitor = nullptr;
};
static std::map<HWND, Bar> bars;
static std::recursive_mutex lock;
#define LOCKED std::lock_guard guard(lock)

static UINT dpi(HWND window) { UINT d = GetDpiForWindow(window); return d ? d : 96; }
/// How thick the invisible edge is that one can pull.
static int edge(HWND window, bool vertical) { UINT d = dpi(window); return GetSystemMetricsForDpi(vertical ? SM_CYSIZEFRAME : SM_CXSIZEFRAME, d) + GetSystemMetricsForDpi(SM_CXPADDEDBORDER, d); }

/// What's at this place, as Windows names it.
static LRESULT place(HWND window, const Bar &bar, POINT p) {
    RECT all; GetClientRect(window, &all); ScreenToClient(window, &p);
    if (bar.full || !PtInRect(&all, p)) return HTCLIENT;
    bool big = IsZoomed(window);
    const int e = edge(window, true);
    auto in = [&](const RECT &r) { return PtInRect(&r, p); };
    static const LRESULT names[] = {HTMINBUTTON, HTMAXBUTTON, HTCLOSE};
    // The edges left, right and below lie outside of what we draw. The one above doesn't.
    if (!big && bar.resizable && p.y < e) {
        bool button = false; for (auto &r : bar.buttons) button |= !!in(r);
        // Somebody who throws the mouse into the corner wants to close the window, not to make it bigger.
        if (!button || p.y < e / 4) return p.x < e * 2 ? HTTOPLEFT : p.x >= all.right - e * 2 ? HTTOPRIGHT : HTTOP;
    }
    for (int i = 0; i < 3; i++) if (in(bar.buttons[i])) return i == 1 && !bar.resizable ? HTCLIENT : names[i];
    for (auto &r : bar.holes) if (in(r)) return HTCLIENT;
    return bar.height > 1 && p.y < bar.height ? HTCAPTION : HTCLIENT;
}
static bool is_button(WPARAM w) { return w == HTMINBUTTON || w == HTMAXBUTTON || w == HTCLOSE; }

/// Passes on what the mouse does in the title bar to what draws it, so buttons light up and click like all others.
static LRESULT pass(const Bar &bar, UINT message, WPARAM w, LPARAM l, bool screen = true) {
    // A film may have a window of its own in there. The one that's on top at this place gets it.
    HWND top = nullptr; POINT at{GET_X_LPARAM(l), GET_Y_LPARAM(l)};
    if (screen && !bar.inside.empty()) if (HWND window = GetAncestor(bar.inside.begin()->first, GA_ROOT)) { ScreenToClient(window, &at); top = ChildWindowFromPointEx(window, at, CWP_SKIPINVISIBLE | CWP_SKIPTRANSPARENT); }
    if (!bar.inside.count(top)) top = nullptr;
    for (auto &[inner, before] : bar.inside) {
        if (!IsWindow(inner) || GetParent(inner) == nullptr || (top && inner != top)) continue;
        POINT p{GET_X_LPARAM(l), GET_Y_LPARAM(l)}; if (screen) ScreenToClient(inner, &p);
        WNDPROC to = before; return CallWindowProcW(to, inner, message, w, MAKELPARAM(p.x, p.y));
    }
    return 0;
}
static void enter(HWND window, Bar &bar);

static int number(LRESULT at) { return at == HTMINBUTTON ? 1 : at == HTMAXBUTTON ? 2 : at == HTCLOSE ? 3 : 0; }
/// Java asks itself every 200 ms which window the mouse is on. Over the three buttons it gets another answer than elsewhere, believes that the mouse is gone, and a click that was just going on is lost.
/// So Windows itself says what happens to them. -1: nothing new.
static long long touch(Bar &bar, int over, int down, int click = 0, bool title = false) {
    const bool news = over != bar.over || down != bar.down || click || title;
    bar.over = over; bar.down = down;
    return news ? over | down << 4 | click << 8 | (title ? 1 << 12 : 0) : -1;
}
static void say(HWND window, long long news) { if (news >= 0) tell(BAR_BUTTON, {}, (long long)window, news); }

static LRESULT CALLBACK inner(HWND child, UINT message, WPARAM w, LPARAM l) {
    WNDPROC before = nullptr; LRESULT at = HTCLIENT;
    {
        LOCKED;
        for (auto &[window, bar] : bars) if (auto found = bar.inside.find(child); found != bar.inside.end()) {
            before = found->second;
            if (message == WM_NCHITTEST && bar.height) at = place(window, bar, {GET_X_LPARAM(l), GET_Y_LPARAM(l)});
            if (message == WM_NCDESTROY) { SetWindowLongPtrW(child, GWLP_WNDPROC, (LONG_PTR)before); bar.inside.erase(found); }
            break;
        }
    }
    if (at != HTCLIENT) return HTTRANSPARENT; // "ask the window behind me"
    return before ? CallWindowProcW(before, child, message, w, l) : DefWindowProcW(child, message, w, l);
}

static LRESULT CALLBACK outer(HWND window, UINT message, WPARAM w, LPARAM l) {
    if (message == WM_RUN) { do_job(l); return 0; }
    if (taskbar_message(window, message, w, l)) return 0;
    std::unique_lock guard(lock);
    auto found = bars.find(window);
    if (found == bars.end()) return DefWindowProcW(window, message, w, l);
    Bar &bar = found->second;
    const WNDPROC before = bar.before;
    const bool own = bar.height > 0;
    auto usual = [&] { guard.unlock(); return CallWindowProcW(before, window, message, w, l); };

    switch (message) {
    case WM_NCCALCSIZE: {
        if (!w || !own || IsIconic(window)) break;
        RECT &area = ((NCCALCSIZE_PARAMS *)l)->rgrc[0]; const RECT asked = area; const bool full = bar.full;
        usual();
        if (full) { area = asked; return 0; }
        // Everything stays as Windows wants it (that's where shadow and edges come from), but we draw up to the top.
        area.top = asked.top;
        if (IsZoomed(window)) {
            area.top += edge(window, true); // a maximized window sticks out of the screen by its edges
            // A taskbar that hides itself needs one line to come back.
            MONITORINFO screen{sizeof screen}; GetMonitorInfoW(MonitorFromWindow(window, MONITOR_DEFAULTTONEAREST), &screen);
            if (EqualRect(&screen.rcMonitor, &screen.rcWork)) for (UINT side : {ABE_LEFT, ABE_TOP, ABE_RIGHT, ABE_BOTTOM}) {
                APPBARDATA bar{sizeof bar}; bar.uEdge = side; bar.rc = screen.rcMonitor;
                if (!SHAppBarMessage(ABM_GETAUTOHIDEBAREX, &bar)) continue;
                if (side == ABE_LEFT) area.left++; else if (side == ABE_TOP) area.top++; else if (side == ABE_RIGHT) area.right--; else area.bottom--;
            }
        }
        return 0;
    }
    case WM_NCHITTEST: {
        if (!own) break;
        const Bar copy = bar;
        LRESULT usually = usual();
        // The edges are Windows' business.
        if (usually != HTCLIENT && usually != HTCAPTION && usually != HTSYSMENU && !is_button(usually) && usually != HTTOP && usually != HTTOPLEFT && usually != HTTOPRIGHT) return usually;
        return place(window, copy, {GET_X_LPARAM(l), GET_Y_LPARAM(l)});
    }
    case WM_NCMOUSEMOVE:
        if (!own) break;
        if (!bar.tracking) { TRACKMOUSEEVENT t{sizeof t, TME_LEAVE | TME_NONCLIENT, window, 0}; bar.tracking = TrackMouseEvent(&t); }
        {
            const long long news = touch(bar, number(w), is_pressed() ? bar.down : 0); const Bar copy = bar; LRESULT r = 0;
            if (is_button(w)) guard.unlock(); else r = usual();
            say(window, news); pass(copy, WM_MOUSEMOVE, 0, l); return r;
        }
    case WM_NCMOUSELEAVE:
        if (!own) break;
        {
            POINT p; GetCursorPos(&p); const LRESULT at = place(window, bar, p);
            // The layouts of Windows open right below, while the button may still be held.
            const long long news = touch(bar, 0, bar.down && number(at) == bar.down && is_pressed() ? bar.down : 0);
            bar.tracking = false; const Bar copy = bar; LRESULT r = usual();
            say(window, news); if (at != HTCLIENT || WindowFromPoint(p) != window) pass(copy, WM_MOUSELEAVE, 0, 0, false); return r;
        }
    // Windows would draw its old buttons here.
    case WM_NCLBUTTONDOWN: case WM_NCLBUTTONDBLCLK:
        if (!own) break;
        { const long long news = touch(bar, number(w), number(w), 0, true); if (is_button(w)) { guard.unlock(); say(window, news); return 0; } say(window, news); }
        break;
    case WM_NCLBUTTONUP:
        if (!own) break;
        { const long long news = touch(bar, number(w), 0, bar.down == number(w) ? bar.down : 0); if (is_button(w)) { guard.unlock(); say(window, news); return 0; } say(window, news); }
        break;
    case WM_NCRBUTTONDOWN: case WM_NCRBUTTONUP:
        if (own && is_button(w)) return 0;
        break;
    case WM_PARENTNOTIFY: // a new window inside: a video, or Compose has changed what it draws with
        if (LOWORD(w) == WM_CREATE) { LRESULT r = usual(); LOCKED; if (auto again = bars.find(window); again != bars.end()) enter(window, again->second); return r; }
        break;
    case WM_WINDOWPOSCHANGED: {
        HMONITOR now = MonitorFromWindow(window, MONITOR_DEFAULTTONEAREST);
        if (now != bar.monitor) { bar.monitor = now; LRESULT r = usual(); tell(WINDOW_MOVED, {}, (long long)window); return r; }
        break;
    }
    case WM_NCDESTROY:
        SetWindowLongPtrW(window, GWLP_WNDPROC, (LONG_PTR)before);
        bars.erase(found); guard.unlock(); window_forget(window);
        return CallWindowProcW(before, window, message, w, l);
    }
    return usual();
}

static void enter(HWND window, Bar &bar) {
    EnumChildWindows(window, [](HWND child, LPARAM p) -> BOOL {
        Bar &bar = *(Bar *)p; DWORD process; GetWindowThreadProcessId(child, &process);
        // Only our own: the inside of the browser window belongs to another program.
        if (process == GetCurrentProcessId() && GetParent(child) && !bar.inside.count(child) && GetWindowThreadProcessId(child, nullptr) == GetWindowThreadProcessId(GetAncestor(child, GA_ROOT), nullptr))
            bar.inside[child] = (WNDPROC)SetWindowLongPtrW(child, GWLP_WNDPROC, (LONG_PTR)inner);
        return TRUE;
    }, (LPARAM)&bar);
}
/// Listens in on a window. Once for each.
static Bar *known(HWND window) {
    if (!IsWindow(window)) return nullptr;
    auto found = bars.find(window);
    if (found == bars.end()) {
        found = bars.emplace(window, Bar{}).first;
        found->second.monitor = MonitorFromWindow(window, MONITOR_DEFAULTTONEAREST);
        found->second.before = (WNDPROC)SetWindowLongPtrW(window, GWLP_WNDPROC, (LONG_PTR)outer);
    }
    enter(window, found->second);
    return &found->second;
}
static void frame_changed(HWND window) { SetWindowPos(window, nullptr, 0, 0, 0, 0, SWP_FRAMECHANGED | SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_NOOWNERZORDER | SWP_NOACTIVATE); }

/// The window behind something of Java's.
CALL(jlong, handle, jobject window) {
    static auto ask = [] { HMODULE m = LoadLibraryW(L"jawt.dll"); return m ? (jboolean(JNICALL *)(JNIEnv *, JAWT *))GetProcAddress(m, "JAWT_GetAWT") : nullptr; }();
    JAWT awt{}; awt.version = JAWT_VERSION_9; HWND out = nullptr;
    if (!ask || !window || !ask(env, &awt)) return 0;
    if (JAWT_DrawingSurface *surface = awt.GetDrawingSurface(env, window)) {
        if (!(surface->Lock(surface) & JAWT_LOCK_ERROR)) {
            if (JAWT_DrawingSurfaceInfo *info = surface->GetDrawingSurfaceInfo(surface)) { if (info->platformInfo) out = ((JAWT_Win32DrawingSurfaceInfo *)info->platformInfo)->hwnd; surface->FreeDrawingSurfaceInfo(info); }
            surface->Unlock(surface);
        }
        awt.FreeDrawingSurface(surface);
    }
    return (jlong)(out ? GetAncestor(out, GA_ROOT) : nullptr);
}
/// Areas are four numbers each, in real dots of the screen from the corner of what's drawn: minimize, maximize, close, then everything else that isn't for moving the window.
CALL(void, titleBar, jlong window, jint height, jintArray areas, jboolean resizable) {
    vector<RECT> all(env->GetArrayLength(areas) / 4); env->GetIntArrayRegion(areas, 0, (jsize)all.size() * 4, (jint *)all.data());
    static_assert(sizeof(RECT) == 4 * sizeof(jint));
    HWND h = (HWND)window; bool anew = false;
    {
        LOCKED; Bar *bar = known(h); if (!bar) return;
        anew = (bar->height > 0) != (height > 0);
        bar->height = height; bar->resizable = resizable;
        for (int i = 0; i < 3; i++) bar->buttons[i] = i < (int)all.size() ? all[i] : RECT{};
        bar->holes.assign(all.begin() + std::min<size_t>(3, all.size()), all.end());
    }
    if (anew) frame_changed(h);
}

/// What Windows paints around the window. Colours are 0xRRGGBB, -1: Windows' own, -2: none. Returns bits for what this Windows can do: 1 dark, 2 corners and colours, 4 backgrounds.
CALL(jint, frame, jlong window, jboolean dark, jint border, jint caption, jint letters, jint corners, jint backdrop) {
    HWND h = (HWND)window; int can = 0; BOOL yes = dark;
    if (SUCCEEDED(DwmSetWindowAttribute(h, 20, &yes, sizeof yes)) || SUCCEEDED(DwmSetWindowAttribute(h, 19, &yes, sizeof yes))) can |= 1; // 19: before 2004
    auto set = [&](DWORD what, DWORD value) { return SUCCEEDED(DwmSetWindowAttribute(h, what, &value, sizeof value)); };
    auto colour = [](jint c) -> DWORD { return c == -1 ? 0xFFFFFFFF : c == -2 ? 0xFFFFFFFE : RGB(c >> 16 & 255, c >> 8 & 255, c & 255); };
    if (set(33, corners) && set(34, colour(border)) && set(35, colour(caption)) && set(36, colour(letters))) can |= 2;
    if (build() >= 22621 && set(38, backdrop)) can |= 4; // 1 none, 2 mica, 3 acrylic, 4 mica for tabs
    // The background shines through wherever the app paints nothing.
    MARGINS m = backdrop > 1 && can & 4 ? MARGINS{-1, -1, -1, -1} : MARGINS{0, 0, 0, 0};
    DwmExtendFrameIntoClientArea(h, &m);
    return can;
}

/// The whole screen without changing its mode: other screens stay on, and Alt+Tab is instant.
CALL(void, fullScreen, jlong window, jboolean on) {
    HWND h = (HWND)window; LONG_PTR style; WINDOWPLACEMENT back;
    {
        LOCKED; Bar *bar = known(h); if (!bar || bar->full == (bool)on) return;
        if (on) { bar->style = GetWindowLongPtrW(h, GWL_STYLE); GetWindowPlacement(h, &bar->place); }
        bar->full = on; style = bar->style; back = bar->place;
    }
    if (on) {
        MONITORINFO screen{sizeof screen}; GetMonitorInfoW(MonitorFromWindow(h, MONITOR_DEFAULTTONEAREST), &screen); const RECT &r = screen.rcMonitor;
        SetWindowLongPtrW(h, GWL_STYLE, style & ~(WS_CAPTION | WS_THICKFRAME | WS_MAXIMIZE));
        SetWindowPos(h, HWND_TOP, r.left, r.top, r.right - r.left, r.bottom - r.top, SWP_NOOWNERZORDER | SWP_FRAMECHANGED);
    } else {
        SetWindowLongPtrW(h, GWL_STYLE, style & ~WS_MAXIMIZE);
        SetWindowPlacement(h, &back); frame_changed(h);
    }
}
CALL(jboolean, isFullScreen, jlong window) { LOCKED; auto found = bars.find((HWND)window); return found != bars.end() && found->second.full; }

/// 0 as it was, 1 minimize, 2 maximize, 3 the menu of the window, 4 to the front, 5 close, 6 it's there and draws, but nobody can see it.
CALL(void, windowDo, jlong window, jint what) {
    HWND h = (HWND)window; if (!IsWindow(h)) return;
    if (what == 0) ShowWindowAsync(h, SW_RESTORE);
    else if (what == 1) ShowWindowAsync(h, SW_MINIMIZE);
    else if (what == 2) ShowWindowAsync(h, SW_MAXIMIZE);
    else if (what == 3) on_window(h, [&] {
        HMENU menu = GetSystemMenu(h, FALSE); POINT p; GetCursorPos(&p); bool big = IsZoomed(h);
        auto can = [&](UINT id, bool yes) { EnableMenuItem(menu, id, MF_BYCOMMAND | (yes ? MF_ENABLED : MF_GRAYED)); };
        can(SC_RESTORE, big); can(SC_MOVE, !big); can(SC_SIZE, !big); can(SC_MAXIMIZE, !big); SetMenuDefaultItem(menu, SC_CLOSE, FALSE);
        if (UINT id = TrackPopupMenu(menu, TPM_RETURNCMD | TPM_RIGHTBUTTON, p.x, p.y, 0, h, nullptr)) PostMessageW(h, WM_SYSCOMMAND, id, 0);
    });
    else if (what == 4) { if (IsIconic(h)) ShowWindowAsync(h, SW_RESTORE); SetForegroundWindow(h); }
    else if (what == 5) PostMessageW(h, WM_CLOSE, 0, 0);
    else if (what == 6) { SetWindowLongPtrW(h, GWL_EXSTYLE, (GetWindowLongPtrW(h, GWL_EXSTYLE) & ~WS_EX_APPWINDOW) | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE); BOOL on = TRUE; DwmSetWindowAttribute(h, 13 /* DWMWA_CLOAK */, &on, sizeof on); SetWindowPos(h, nullptr, -32000, -32000, 0, 0, SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE); }
}
bool is_pressed() { return GetAsyncKeyState(GetSystemMetrics(SM_SWAPBUTTON) ? VK_RBUTTON : VK_LBUTTON) & 0x8000; }
/// Windows takes the window along with the mouse, whose button is down, with everything that belongs to it: snapping, shaking, other screens.
CALL(jboolean, grab, jlong window) {
    HWND h = (HWND)window; { LOCKED; if (!known(h)) return false; }
    on_window_later(h, [h] {
        const bool down = is_pressed(); POINT p; GetCursorPos(&p);
        if (down) { ReleaseCapture(); SendMessageW(h, WM_NCLBUTTONDOWN, HTCAPTION, MAKELPARAM(p.x, p.y)); GetCursorPos(&p); }
        // Windows keeps the "let go" for itself. What was pressed in the app would stay pressed.
        std::map<HWND, WNDPROC> inside; { LOCKED; if (auto found = bars.find(h); found != bars.end()) inside = found->second.inside; }
        for (auto &[child, before] : inside) if (IsWindow(child)) { POINT q = p; ScreenToClient(child, &q); PostMessageW(child, WM_LBUTTONUP, 0, MAKELPARAM(q.x, q.y)); }
    });
    return true;
}
CALL(jboolean, isInFront, jlong window) { return GetForegroundWindow() == (HWND)window; }
/// The button in the taskbar blinks until somebody looks.
CALL(void, attention, jlong window) { FLASHWINFO f{sizeof f, (HWND)window, FLASHW_TRAY | FLASHW_TIMERNOFG, 3, 0}; FlashWindowEx(&f); }

/// Pictures and videos of the screen show nothing where this window is.
CALL(void, secretWindow, jlong window, jboolean on) { if (!SetWindowDisplayAffinity((HWND)window, on ? WDA_EXCLUDEFROMCAPTURE : WDA_NONE) && on) SetWindowDisplayAffinity((HWND)window, WDA_MONITOR); } // black instead of nothing before Windows 10 2004

/// Above all others, also above the taskbar, for a small player.
CALL(void, alwaysOnTop, jlong window, jboolean on) { SetWindowPos((HWND)window, on ? HWND_TOPMOST : HWND_NOTOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | SWP_NOOWNERZORDER); }

/// Pictures a second of the screen the window is on, exactly: 59.94, 143.98, 239.76…
CALL(jdouble, refreshRate, jlong window) {
    MONITORINFOEXW screen{}; screen.cbSize = sizeof screen;
    if (!GetMonitorInfoW(MonitorFromWindow((HWND)window, MONITOR_DEFAULTTOPRIMARY), &screen)) return 0;
    UINT32 paths = 0, modes = 0;
    if (!GetDisplayConfigBufferSizes(QDC_ONLY_ACTIVE_PATHS, &paths, &modes)) {
        vector<DISPLAYCONFIG_PATH_INFO> path(paths); vector<DISPLAYCONFIG_MODE_INFO> mode(modes);
        if (!QueryDisplayConfig(QDC_ONLY_ACTIVE_PATHS, &paths, path.data(), &modes, mode.data(), nullptr)) for (UINT32 i = 0; i < paths; i++) {
            DISPLAYCONFIG_SOURCE_DEVICE_NAME name{}; name.header = {DISPLAYCONFIG_DEVICE_INFO_GET_SOURCE_NAME, sizeof name, path[i].sourceInfo.adapterId, path[i].sourceInfo.id};
            auto &rate = path[i].targetInfo.refreshRate;
            if (!DisplayConfigGetDeviceInfo(&name.header) && !wcscmp(name.viewGdiDeviceName, screen.szDevice) && rate.Denominator && rate.Numerator) return (double)rate.Numerator / rate.Denominator;
        }
    }
    DEVMODEW now{}; now.dmSize = sizeof now;
    return EnumDisplaySettingsW(screen.szDevice, ENUM_CURRENT_SETTINGS, &now) && now.dmDisplayFrequency > 1 ? now.dmDisplayFrequency : 60;
}
