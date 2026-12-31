// TransformerWeb.exe: shows web pages for the Transformer app, in the web engine that is part of Windows (WebView2).
//
// The app can't do that itself, because it's written in Java, and a page that goes wrong shouldn't take the app with it. So this is a program of its own.
// The app starts it, writes one line of JSON for everything it wants, and reads one for everything that happens. When the app is gone, this ends.
//
//   TransformerWeb.exe version           says which web engine there is, and ends
//   TransformerWeb.exe browse FOLDER     pages from the internet, with cookies kept in the folder
//   TransformerWeb.exe paper  FOLDER     documents on this PC: nothing comes from the internet, no scripts run, nothing is kept
//
//   the app   {"do":"open","view":1,"parent":"HWND","x":0,"y":0,"w":800,"h":600}     inside the app's window, in pixels of the parent
//             {"do":"open","view":1,"w":800,"h":600,"scale":2,"folder":"C:\\…"}      not to be seen. Files of the folder are at https://document.transformer/
//             {"do":"place","view":1,"x":0,"y":0,"w":800,"h":600,"shown":true}       (or "scale" for one that isn't seen)   go (address), back, forward, reload, stop, focus, blur, close
//             {"do":"run","id":5,"view":1,"code":"…"}      a script of the app's own; the answer is its value as JSON
//             {"do":"picture","id":6,"view":1,"kind":"png"}    print (target, w, h, margin in inches)    cookies    forget
//   here      {"event":"hello","version":"160.0.4443.33"}  or  {"event":"missing"}
//             {"answer":5,"result":…}  or  {"answer":5,"error":"…"}
//             {"event":"ready","view":1}   apart (it has a window of its own)   start (address)   page (address, title, back, forward)   shown   loaded
//             finish (ok, problem, status)   media (address, type)   film (on)   key (name)   focused   gone   closed
#include "web.h"

static HWND ears;  // hears what the other thread reads
static ComPtr<ICoreWebView2Environment> engine;
static std::wstring folder;
static bool isPaper;
static std::map<int, std::shared_ptr<View>> views;
static std::vector<Message> early;  // what was said before the engine was there

// MARK: What windows do

/** Everything that reaches the page has to come from the folder of the document. */
static void serve(View &view, ICoreWebView2WebResourceRequestedEventArgs *asked) {
    ComPtr<ICoreWebView2WebResourceRequest> request; Text address;
    asked->get_Request(&request); request->get_Uri(&address);
    std::wstring type; ComPtr<IStream> data = fileFor(address.p ? address.p : L"", view.folder, type);
    ComPtr<ICoreWebView2WebResourceResponse> answer;
    // Pages of this kind can ask for scripts; they get them and nothing happens, because none run.
    std::wstring about = L"Content-Type: " + type + L"\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff";
    if (data) engine->CreateWebResourceResponse(data.Get(), 200, L"OK", about.c_str(), &answer);
    else engine->CreateWebResourceResponse(nullptr, 403, L"Not here", L"Content-Type: text/plain", &answer);
    asked->put_Response(answer.Get());
}

/** The window's place in the app has nothing to do with the app's title bar: it's told in pixels of the part the app draws in. */
static void place(View &view, int x, int y, int w, int h) {
    if (view.root && !view.isApart) {
        POINT corner{x, y}; MapWindowPoints(view.parent, view.root, &corner, 1);
        SetWindowPos(view.window, HWND_TOP, corner.x, corner.y, w, h, SWP_NOACTIVATE | (view.isShown && view.hasPage ? SWP_SHOWWINDOW : 0));
    } else if (!view.isSeen()) SetWindowPos(view.window, nullptr, 0, 0, w, h, SWP_NOACTIVATE | SWP_NOZORDER | SWP_NOMOVE);
    fit(view);
    if (view.control) view.control->NotifyParentWindowPositionChanged();
}

/** The app's window hides a small one that all its keys go through. Nobody tells which, so it's looked up while it still has them. */
static void rememberKeys(View &view) {
    GUITHREADINFO now{sizeof now}; DWORD app = 0, owner = 0;
    if (!view.root || !GetGUIThreadInfo(GetWindowThreadProcessId(view.root, &app), &now) || !now.hwndFocus) return;
    GetWindowThreadProcessId(now.hwndFocus, &owner); if (owner == app) view.keys = now.hwndFocus;
}
static void giveKeys(View &view) { rememberKeys(view); if (view.control) view.control->MoveFocus(COREWEBVIEW2_MOVE_FOCUS_REASON_PROGRAMMATIC); }
/** The keys belong to the app again. A window inside of another one shares its line of keys, so this is allowed. */
static void takeKeys(View &view) {
    HWND to = view.keys && IsWindow(view.keys) ? view.keys : view.root;
    if (SetFocus(to) || GetFocus() == to) return;
    DWORD here = GetCurrentThreadId(), there = GetWindowThreadProcessId(view.root, nullptr);
    if (AttachThreadInput(here, there, TRUE)) { SetFocus(to); AttachThreadInput(here, there, FALSE); }
}
void fit(View &view) { RECT room; if (view.control && GetClientRect(view.window, &room)) view.control->put_Bounds(room); }

/** Black, like the app. */
static void blacken(HWND window) {
    BOOL yes = TRUE; COLORREF black = 0, white = 0xFFFFFF;
    DwmSetWindowAttribute(window, 20, &yes, sizeof yes); DwmSetWindowAttribute(window, 19, &yes, sizeof yes);  // the number was another one in 2019
    DwmSetWindowAttribute(window, 35, &black, sizeof black); DwmSetWindowAttribute(window, 36, &white, sizeof white);
}
static HWND ownWindow(HWND root, int w, int h) {
    RECT where; if (!root || !GetWindowRect(root, &where)) SystemParametersInfoW(SPI_GETWORKAREA, 0, &where, 0);
    RECT whole{0, 0, w, h}; DWORD style = WS_OVERLAPPEDWINDOW | WS_CLIPCHILDREN;
    AdjustWindowRectEx(&whole, style, FALSE, 0);
    MONITORINFO screen{sizeof screen}; GetMonitorInfoW(MonitorFromRect(&where, MONITOR_DEFAULTTONEAREST), &screen);
    w = std::min(whole.right - whole.left, screen.rcWork.right - screen.rcWork.left); h = std::min(whole.bottom - whole.top, screen.rcWork.bottom - screen.rcWork.top);
    int x = std::clamp((where.left + where.right - w) / 2, screen.rcWork.left, screen.rcWork.right - w), y = std::clamp((where.top + where.bottom - h) / 2, screen.rcWork.top, screen.rcWork.bottom - h);
    HWND window = CreateWindowExW(0, L"TransformerWeb", L"Transformer", style, x, y, w, h, root, nullptr, GetModuleHandleW(nullptr), nullptr);
    if (!window) return nullptr;
    blacken(window);
    // The app's own picture. Windows lets programs share those.
    for (WPARAM size : {ICON_BIG, ICON_SMALL}) { DWORD_PTR icon = 0; if (root && SendMessageTimeoutW(root, WM_GETICON, size, 0, SMTO_ABORTIFHUNG, 200, &icon) && icon) SendMessageW(window, WM_SETICON, size, icon); }
    return window;
}

static LRESULT CALLBACK happens(HWND window, UINT what, WPARAM a, LPARAM b) {
    auto view = reinterpret_cast<View *>(GetWindowLongPtrW(window, GWLP_USERDATA));
    switch (what) {
        case WM_SIZE: if (view && (view->isApart || !view->isSeen())) { fit(*view); if (view->control && view->isApart) view->control->put_IsVisible(a != SIZE_MINIMIZED); } return 0;
        case WM_MOVE: if (view && view->control) view->control->NotifyParentWindowPositionChanged(); return 0;
        case WM_SETFOCUS: if (view && view->control) view->control->MoveFocus(COREWEBVIEW2_MOVE_FOCUS_REASON_PROGRAMMATIC); return 0;
        case WM_DPICHANGED: { auto better = reinterpret_cast<RECT *>(b); SetWindowPos(window, nullptr, better->left, better->top, better->right - better->left, better->bottom - better->top, SWP_NOZORDER | SWP_NOACTIVATE); return 0; }
        case WM_CLOSE: if (view) finish(view->number); return 0;
        // The app's window took it along.
        case WM_DESTROY: if (view) { SetWindowLongPtrW(window, GWLP_USERDATA, 0); int number = view->number; PostMessageW(ears, WM_APP + 1, number, 0); } return 0;
        case WM_ERASEBKGND: { RECT all; GetClientRect(window, &all); FillRect(reinterpret_cast<HDC>(a), &all, static_cast<HBRUSH>(GetStockObject(BLACK_BRUSH))); return 1; }
    }
    return DefWindowProcW(window, what, a, b);
}

/** Closes a page. The app hears about it. */
void finish(int number) {
    auto found = views.find(number); if (found == views.end()) return;
    auto view = found->second; views.erase(found);
    if (view->control) { view->control->Close(); view->control = nullptr; view->page = nullptr; }
    if (view->window && IsWindow(view->window)) { SetWindowLongPtrW(view->window, GWLP_USERDATA, 0); DestroyWindow(view->window); }
    if (number > 0) say(Line("closed", number));
}

// MARK: A page

/** What the app has to know about where the page is. */
static void tellPage(View &view) {
    Text address, title; BOOL back = FALSE, forward = FALSE;
    if (!view.page) return;
    view.page->get_Source(&address); view.page->get_DocumentTitle(&title); view.page->get_CanGoBack(&back); view.page->get_CanGoForward(&forward);
    if (view.isApart) SetWindowTextW(view.window, (host(address.str()) + L"  –  " + title.str()).c_str());
    say(Line("page", view.number)("address", address.str())("title", title.str())("back", back != FALSE)("forward", forward != FALSE));
}

static bool isWeb(const std::wstring &address) { return starts(address, L"http://") || starts(address, L"https://"); }

/** Rules that go for every page, also for the small windows that pages open. */
static void furnish(std::shared_ptr<View> view) {
    auto page = view->page.Get(); auto control = view->control.Get(); int number = view->number;
    ComPtr<ICoreWebView2Settings> rules; page->get_Settings(&rules);
    rules->put_IsScriptEnabled(!isPaper);
    rules->put_AreHostObjectsAllowed(FALSE); rules->put_IsWebMessageEnabled(FALSE); rules->put_AreDevToolsEnabled(FALSE);
    rules->put_IsStatusBarEnabled(FALSE); rules->put_IsBuiltInErrorPageEnabled(FALSE); rules->put_AreDefaultContextMenusEnabled(!isPaper);
    if (ComPtr<ICoreWebView2Settings3> more; SUCCEEDED(rules.As(&more))) more->put_AreBrowserAcceleratorKeysEnabled(!isPaper);
    if (ComPtr<ICoreWebView2Settings4> more; SUCCEEDED(rules.As(&more))) { more->put_IsPasswordAutosaveEnabled(FALSE); more->put_IsGeneralAutofillEnabled(FALSE); }
    if (ComPtr<ICoreWebView2_13> newer; SUCCEEDED(view->page.As(&newer))) {
        ComPtr<ICoreWebView2Profile> who;
        if (SUCCEEDED(newer->get_Profile(&who)) && who) who->put_PreferredColorScheme(isPaper ? COREWEBVIEW2_PREFERRED_COLOR_SCHEME_LIGHT : COREWEBVIEW2_PREFERRED_COLOR_SCHEME_DARK);
    }
    EventRegistrationToken t;

    page->add_NavigationStarting(when<ICoreWebView2NavigationStartingEventHandler>([number](ICoreWebView2 *, ICoreWebView2NavigationStartingEventArgs *what) {
        Text address; what->get_Uri(&address); std::wstring to = address.str();
        if (auto view = find(number)) {
            bool isFine = isPaper ? starts(to, DOCUMENT) || to == L"about:blank" : isWeb(to) || to == L"about:blank" || starts(to, L"data:") || starts(to, L"blob:");
            if (!isFine) { what->put_Cancel(TRUE); say(Line("refused", number)("address", to)); return; }
            say(Line("start", number)("address", to));
        }
    }), &t);
    page->add_FrameNavigationStarting(when<ICoreWebView2NavigationStartingEventHandler>([](ICoreWebView2 *, ICoreWebView2NavigationStartingEventArgs *what) {
        Text address; what->get_Uri(&address); if (starts(address.str(), L"file:") || isPaper && !starts(address.str(), DOCUMENT) && !starts(address.str(), L"about:") && !starts(address.str(), L"data:")) what->put_Cancel(TRUE);
    }), &t);
    page->add_ContentLoading(when<ICoreWebView2ContentLoadingEventHandler>([number](ICoreWebView2 *, ICoreWebView2ContentLoadingEventArgs *) {
        auto view = find(number); if (!view) return;
        // Until now there was only white. The app shows something better in its place.
        if (!view->hasPage) { view->hasPage = true; if (view->isSeen() && view->isShown) { ShowWindow(view->window, SW_SHOWNA); if (view->wantsFocus) giveKeys(*view); } }
        say(Line("shown", number)); tellPage(*view);
    }), &t);
    page->add_SourceChanged(when<ICoreWebView2SourceChangedEventHandler>([number](ICoreWebView2 *, ICoreWebView2SourceChangedEventArgs *) { if (auto view = find(number)) tellPage(*view); }), &t);
    page->add_HistoryChanged(when<ICoreWebView2HistoryChangedEventHandler>([number](ICoreWebView2 *, IUnknown *) { if (auto view = find(number)) tellPage(*view); }), &t);
    page->add_DocumentTitleChanged(when<ICoreWebView2DocumentTitleChangedEventHandler>([number](ICoreWebView2 *, IUnknown *) { if (auto view = find(number)) tellPage(*view); }), &t);
    if (ComPtr<ICoreWebView2_2> newer; SUCCEEDED(view->page.As(&newer))) {
        newer->add_DOMContentLoaded(when<ICoreWebView2DOMContentLoadedEventHandler>([number](ICoreWebView2 *, ICoreWebView2DOMContentLoadedEventArgs *) { say(Line("loaded", number)); }), &t);
        if (!isPaper) newer->add_WebResourceResponseReceived(when<ICoreWebView2WebResourceResponseReceivedEventHandler>([number](ICoreWebView2 *, ICoreWebView2WebResourceResponseReceivedEventArgs *what) {
            ComPtr<ICoreWebView2WebResourceRequest> request; ComPtr<ICoreWebView2WebResourceResponseView> answer; ComPtr<ICoreWebView2HttpResponseHeaders> headers; Text address, type;
            what->get_Request(&request); what->get_Response(&answer);
            if (!request || FAILED(request->get_Uri(&address))) return;
            if (answer && SUCCEEDED(answer->get_Headers(&headers)) && headers) headers->GetHeader(L"Content-Type", &type);
            // Only what could be sound or a film. The app looks closer.
            if (isWeb(address.str()) && looksLikeMedia(address.str(), type.str())) say(Line("media", number)("address", address.str())("type", type.str()));
        }), &t);
    }
    page->add_NavigationCompleted(when<ICoreWebView2NavigationCompletedEventHandler>([number](ICoreWebView2 *, ICoreWebView2NavigationCompletedEventArgs *what) {
        BOOL isFine = FALSE; COREWEBVIEW2_WEB_ERROR_STATUS problem{}; int status = 0;
        what->get_IsSuccess(&isFine); what->get_WebErrorStatus(&problem);
        if (ComPtr<ICoreWebView2NavigationCompletedEventArgs2> more; SUCCEEDED(what->QueryInterface(IID_PPV_ARGS(&more)))) more->get_HttpStatusCode(&status);
        if (auto view = find(number)) { tellPage(*view); say(Line("finish", number)("ok", isFine != FALSE)("problem", int(problem))("status", status)); }
    }), &t);
    page->add_ProcessFailed(when<ICoreWebView2ProcessFailedEventHandler>([number](ICoreWebView2 *, ICoreWebView2ProcessFailedEventArgs *what) {
        COREWEBVIEW2_PROCESS_FAILED_KIND kind{}; what->get_ProcessFailedKind(&kind);
        // Helpers of the engine come back by themselves.
        if (kind == COREWEBVIEW2_PROCESS_FAILED_KIND_BROWSER_PROCESS_EXITED) { say(Line("gone", number)("all", true)); PostQuitMessage(4); }
        else if (kind == COREWEBVIEW2_PROCESS_FAILED_KIND_RENDER_PROCESS_EXITED) say(Line("gone", number)("all", false));
    }), &t);
    // Camera, microphone, place, notifications…: nobody expects them from here.
    page->add_PermissionRequested(when<ICoreWebView2PermissionRequestedEventHandler>([](ICoreWebView2 *, ICoreWebView2PermissionRequestedEventArgs *what) { what->put_State(COREWEBVIEW2_PERMISSION_STATE_DENY); }), &t);
    if (ComPtr<ICoreWebView2_4> newer; SUCCEEDED(view->page.As(&newer))) newer->add_DownloadStarting(when<ICoreWebView2DownloadStartingEventHandler>([number](ICoreWebView2 *, ICoreWebView2DownloadStartingEventArgs *what) {
        // The app fetches files better, and knows where to put them.
        what->put_Cancel(TRUE); what->put_Handled(TRUE);
        ComPtr<ICoreWebView2DownloadOperation> file; Text address;
        if (SUCCEEDED(what->get_DownloadOperation(&file)) && file && SUCCEEDED(file->get_Uri(&address)) && isWeb(address.str())) say(Line("media", number)("address", address.str())("type", std::wstring(L"download")));
    }), &t);
    // Pages may not start other programs.
    if (ComPtr<ICoreWebView2_18> newer; SUCCEEDED(view->page.As(&newer))) newer->add_LaunchingExternalUriScheme(when<ICoreWebView2LaunchingExternalUriSchemeEventHandler>([](ICoreWebView2 *, ICoreWebView2LaunchingExternalUriSchemeEventArgs *what) { what->put_Cancel(TRUE); }), &t);
    if (ComPtr<ICoreWebView2_11> newer; !isPaper && SUCCEEDED(view->page.As(&newer))) newer->add_ContextMenuRequested(when<ICoreWebView2ContextMenuRequestedEventHandler>([](ICoreWebView2 *, ICoreWebView2ContextMenuRequestedEventArgs *what) {
        ComPtr<ICoreWebView2ContextMenuItemCollection> items; UINT32 count = 0;
        if (FAILED(what->get_MenuItems(&items)) || !items) return;
        items->get_Count(&count);
        // What would end in a download, or belongs to a whole browser.
        for (UINT32 i = count; i-- > 0;) {
            ComPtr<ICoreWebView2ContextMenuItem> item; Text name; items->GetValueAtIndex(i, &item); item->get_Name(&name);
            std::wstring n = name.str(); if (starts(n, L"save") || n == L"share" || n == L"webCapture" || n == L"webSelect" || n == L"inspectElement" || n == L"other" || n == L"createQrCode" || n == L"openLinkInNewWindow") items->RemoveValueAtIndex(i);
        }
    }), &t);
    page->add_ContainsFullScreenElementChanged(when<ICoreWebView2ContainsFullScreenElementChangedEventHandler>([number](ICoreWebView2 *page, IUnknown *) {
        BOOL isOn = FALSE; page->get_ContainsFullScreenElement(&isOn); say(Line("film", number)("on", isOn != FALSE));
    }), &t);
    page->add_WindowCloseRequested(when<ICoreWebView2WindowCloseRequestedEventHandler>([number](ICoreWebView2 *, IUnknown *) {
        // Only small windows close themselves, when somebody has signed in.
        if (auto view = find(number); view && view->isSmall) PostMessageW(view->window, WM_CLOSE, 0, 0);
    }), &t);
    page->add_NewWindowRequested(when<ICoreWebView2NewWindowRequestedEventHandler>([number](ICoreWebView2 *page, ICoreWebView2NewWindowRequestedEventArgs *what) { newWindow(number, page, what); }), &t);
    control->add_GotFocus(when<ICoreWebView2FocusChangedEventHandler>([number](ICoreWebView2Controller *, IUnknown *) { say(Line("focused", number)); }), &t);
    control->add_AcceleratorKeyPressed(when<ICoreWebView2AcceleratorKeyPressedEventHandler>([number](ICoreWebView2Controller *, ICoreWebView2AcceleratorKeyPressedEventArgs *what) {
        COREWEBVIEW2_KEY_EVENT_KIND kind{}; UINT key = 0; what->get_KeyEventKind(&kind); what->get_VirtualKey(&key);
        if (kind != COREWEBVIEW2_KEY_EVENT_KIND_KEY_DOWN && kind != COREWEBVIEW2_KEY_EVENT_KIND_SYSTEM_KEY_DOWN) return;
        bool ctrl = GetKeyState(VK_CONTROL) < 0, alt = GetKeyState(VK_MENU) < 0, shift = GetKeyState(VK_SHIFT) < 0;
        // On some keyboards the right Alt key is both, for writing @ and the like.
        const char *name = ctrl && !alt && !shift && key == 'L' || alt && !ctrl && key == 'D' || key == VK_F6 ? "address" : ctrl && !alt && !shift && key == 'W' ? "close" : ctrl && !alt && !shift && key == 'D' ? "download" : nullptr;
        if (name) { what->put_Handled(TRUE); say(Line("key", number)("name", std::string(name))); }
    }), &t);
    if (isPaper) {
        page->AddWebResourceRequestedFilter(L"*", COREWEBVIEW2_WEB_RESOURCE_CONTEXT_ALL);
        page->add_WebResourceRequested(when<ICoreWebView2WebResourceRequestedEventHandler>([number](ICoreWebView2 *, ICoreWebView2WebResourceRequestedEventArgs *what) { if (auto view = find(number)) serve(*view, what); }), &t);
    }
}
std::shared_ptr<View> find(int number) { auto found = views.find(number); return found == views.end() ? nullptr : found->second; }

/** Puts a page into the view's window, then does what has been asked of it meanwhile. */
static void fill(std::shared_ptr<View> view, std::function<void()> then) {
    int number = view->number;
    auto done = when<ICoreWebView2CreateCoreWebView2ControllerCompletedHandler>([number, then](HRESULT result, ICoreWebView2Controller *control) {
        auto view = find(number);
        if (!view) { if (control) control->Close(); return; }
        if (FAILED(result) || !control || FAILED(control->get_CoreWebView2(&view->page))) { say(Line("failed", number)("error", problem(result))); finish(number); return; }
        view->control = control;
        if (ComPtr<ICoreWebView2Controller3> newer; SUCCEEDED(view->control.As(&newer))) {
            newer->put_BoundsMode(COREWEBVIEW2_BOUNDS_MODE_USE_RAW_PIXELS);
            if (!view->isSeen()) { newer->put_ShouldDetectMonitorScaleChanges(FALSE); newer->put_RasterizationScale(view->scale); }
        }
        if (ComPtr<ICoreWebView2Controller2> newer; SUCCEEDED(view->control.As(&newer))) newer->put_DefaultBackgroundColor(view->isClear ? COREWEBVIEW2_COLOR{0, 0, 0, 0} : COREWEBVIEW2_COLOR{255, 255, 255, 255});
        fit(*view);
        control->put_IsVisible(view->isShown);
        furnish(view);
        if (!view->isSmall) say(Line("ready", number));
        if (then) then();
        auto waiting = std::move(view->waiting); view->waiting.clear();
        for (auto &message : waiting) obey(message);
    });
    ComPtr<ICoreWebView2Environment10> newer; ComPtr<ICoreWebView2ControllerOptions> options; HRESULT result;
    // Documents leave nothing behind.
    if (isPaper && SUCCEEDED(engine.As(&newer)) && SUCCEEDED(newer->CreateCoreWebView2ControllerOptions(&options))) { options->put_IsInPrivateModeEnabled(TRUE); result = newer->CreateCoreWebView2ControllerWithOptions(view->window, options.Get(), done); }
    else result = engine->CreateCoreWebView2Controller(view->window, done);
    if (FAILED(result)) { say(Line("failed", number)("error", problem(result))); finish(number); }
}

/** Links that want a new window open right here instead. A small window with a size is for signing in: the page and it have to know each other. */
void newWindow(int number, ICoreWebView2 *page, ICoreWebView2NewWindowRequestedEventArgs *what) {
    what->put_Handled(TRUE);
    auto from = find(number); if (!from || isPaper) return;
    BOOL isWanted = FALSE; what->get_IsUserInitiated(&isWanted); if (!isWanted) return;
    Text address; what->get_Uri(&address); std::wstring to = address.str();
    ComPtr<ICoreWebView2WindowFeatures> shape; BOOL hasSize = FALSE; UINT32 w = 0, h = 0;
    if (SUCCEEDED(what->get_WindowFeatures(&shape)) && shape) { shape->get_HasSize(&hasSize); shape->get_Width(&w); shape->get_Height(&h); }
    if (!hasSize && isWeb(to)) { page->Navigate(to.c_str()); return; }
    if (!isWeb(to) && !to.empty() && to != L"about:blank") return;
    HWND root = from->root ? from->root : from->window; double scale = GetDpiForWindow(root) / 96.0;
    static int last = 0;
    auto view = std::make_shared<View>(); view->number = --last; view->isSmall = view->isApart = view->isShown = true; view->root = root; view->parent = root;
    view->window = ownWindow(root, int((hasSize && w >= 200 ? w : 520) * scale), int((hasSize && h >= 200 ? h : 680) * scale));
    if (!view->window) { if (isWeb(to)) page->Navigate(to.c_str()); return; }
    SetWindowLongPtrW(view->window, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(view.get()));
    views[view->number] = view;
    ComPtr<ICoreWebView2Deferral> later; what->GetDeferral(&later); ComPtr<ICoreWebView2NewWindowRequestedEventArgs> kept = what; int small = view->number;
    ShowWindow(view->window, SW_SHOW); SetForegroundWindow(view->window);
    fill(view, [=] { if (auto view = find(small)) { kept->put_NewWindow(view->page.Get()); view->control->MoveFocus(COREWEBVIEW2_MOVE_FOCUS_REASON_PROGRAMMATIC); } if (later) later->Complete(); });
}

// MARK: What the app wants

static void open(Message &m) {
    int number = m.number("view"); if (number <= 0 || views.count(number)) return;
    auto view = std::make_shared<View>(); view->number = number;
    int w = std::clamp(m.number("w", 800), 1, 16000), h = std::clamp(m.number("h", 600), 1, 16000);
    view->isClear = m.is("clear"); view->scale = std::clamp(m.real("scale", 1), 0.1, 8.0); view->folder = m.text("folder"); view->isShown = true; view->wantsFocus = m.is("focus");
    HWND parent = reinterpret_cast<HWND>(static_cast<uintptr_t>(strtoull(m["parent"].c_str(), nullptr, 10)));
    if (parent && IsWindow(parent)) {
        view->parent = parent; view->root = GetAncestor(parent, GA_ROOT); rememberKeys(*view);
        // Windows only puts a window into another one when both see the size of the screen the same way.
        DPI_AWARENESS_CONTEXT before = SetThreadDpiAwarenessContext(GetWindowDpiAwarenessContext(view->root));
        POINT corner{m.number("x"), m.number("y")}; MapWindowPoints(parent, view->root, &corner, 1);
        if (!m.is("apart")) view->window = CreateWindowExW(0, L"TransformerWeb", L"", WS_CHILD | WS_CLIPCHILDREN | WS_CLIPSIBLINGS, corner.x, corner.y, w, h, view->root, nullptr, GetModuleHandleW(nullptr), nullptr);
        if (view->window) SetWindowPos(view->window, HWND_TOP, corner.x, corner.y, w, h, SWP_NOACTIVATE);
        else { view->isApart = true; view->window = ownWindow(view->root, w, h); }
        if (before) SetThreadDpiAwarenessContext(before);
    } else if (m.has("parent")) { view->isApart = true; view->window = ownWindow(nullptr, w, h); }
    else {
        // It has to be "visible", or nothing is drawn. So it is, where nobody can see it.
        view->window = CreateWindowExW(WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE, L"TransformerWeb", L"", WS_POPUP | WS_CLIPCHILDREN, -30000, -30000, w, h, nullptr, nullptr, GetModuleHandleW(nullptr), nullptr);
        if (view->window) ShowWindow(view->window, SW_SHOWNOACTIVATE);
    }
    if (!view->window) { say(Line("failed", number)("error", problem(HRESULT_FROM_WIN32(GetLastError())))); return; }
    if (view->isApart) { ShowWindow(view->window, SW_SHOW); say(Line("apart", number)); }
    SetWindowLongPtrW(view->window, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(view.get()));
    views[number] = view;
    fill(view, nullptr);
}

/** The page as a picture, as large as the view. */
static void picture(View &view, int id, bool isJpeg) {
    std::wstring how = isJpeg ? L"{\"format\":\"jpeg\",\"quality\":92,\"optimizeForSpeed\":true}" : L"{\"format\":\"png\",\"optimizeForSpeed\":true}"; int number = view.number;
    view.page->CallDevToolsProtocolMethod(L"Page.captureScreenshot", how.c_str(), when<ICoreWebView2CallDevToolsProtocolMethodCompletedHandler>([=](HRESULT result, LPCWSTR json) {
        if (SUCCEEDED(result) && json) { Message got; if (got.read(utf8(json)) && got.has("data")) { answer(id, "\"" + got["data"] + "\""); return; } }
        // The other way, which is the official one, but slower.
        auto view = find(number); ComPtr<IStream> out; if (!view || FAILED(CreateStreamOnHGlobal(nullptr, TRUE, &out))) { refuse(id, L"The page is gone."); return; }
        HRESULT begun = view->page->CapturePreview(isJpeg ? COREWEBVIEW2_CAPTURE_PREVIEW_IMAGE_FORMAT_JPEG : COREWEBVIEW2_CAPTURE_PREVIEW_IMAGE_FORMAT_PNG, out.Get(), when<ICoreWebView2CapturePreviewCompletedHandler>([=](HRESULT result) {
            if (FAILED(result)) refuse(id, problem(result)); else answer(id, "\"" + base64(out.Get()) + "\"");
        }));
        if (FAILED(begun)) refuse(id, problem(begun));
    }));
}

static void print(View &view, int id, Message &m) {
    ComPtr<ICoreWebView2_7> newer; ComPtr<ICoreWebView2Environment6> maker; ComPtr<ICoreWebView2PrintSettings> look;
    if (FAILED(view.page.As(&newer)) || FAILED(engine.As(&maker)) || FAILED(maker->CreatePrintSettings(&look))) { refuse(id, L"This PC's web engine is too old to make PDFs."); return; }
    double margin = m.real("margin", 0.39);
    look->put_PageWidth(m.real("w", 8.27)); look->put_PageHeight(m.real("h", 11.69));
    look->put_MarginTop(margin); look->put_MarginBottom(margin); look->put_MarginLeft(margin); look->put_MarginRight(margin);
    look->put_ShouldPrintBackgrounds(TRUE); look->put_ShouldPrintHeaderAndFooter(FALSE);
    HRESULT begun = newer->PrintToPdf(m.text("target").c_str(), look.Get(), when<ICoreWebView2PrintToPdfCompletedHandler>([id](HRESULT result, BOOL isDone) {
        if (FAILED(result)) refuse(id, problem(result)); else if (!isDone) refuse(id, L"The PDF could not be written."); else answer(id, "true");
    }));
    if (FAILED(begun)) refuse(id, problem(begun));
}

static void cookies(View &view, int id) {
    ComPtr<ICoreWebView2_2> newer; ComPtr<ICoreWebView2CookieManager> jar;
    if (FAILED(view.page.As(&newer)) || FAILED(newer->get_CookieManager(&jar))) { refuse(id, L"This PC's web engine is too old."); return; }
    // No address: all of them.
    HRESULT begun = jar->GetCookies(nullptr, when<ICoreWebView2GetCookiesCompletedHandler>([id](HRESULT result, ICoreWebView2CookieList *list) {
        if (FAILED(result) || !list) { refuse(id, problem(result)); return; }
        UINT32 count = 0; list->get_Count(&count); std::string all;
        for (UINT32 i = 0; i < count; i++) {
            ComPtr<ICoreWebView2Cookie> c; if (FAILED(list->GetValueAtIndex(i, &c))) continue;
            Text name, value, domain, path; double expires = -1; BOOL secure = FALSE, session = FALSE;
            c->get_Name(&name); c->get_Value(&value); c->get_Domain(&domain); c->get_Path(&path); c->get_Expires(&expires); c->get_IsSecure(&secure); c->get_IsSession(&session);
            Line one; one("name", name.str())("value", value.str())("domain", domain.str())("path", path.str())("expires", session ? 0.0 : expires)("secure", secure != FALSE);
            if (!all.empty()) all += ","; all += one.whole();
        }
        answer(id, "[" + all + "]");
    }));
    if (FAILED(begun)) refuse(id, problem(begun));
}

/** Signed out of everything, and nothing left of where one was. */
static void forget(View &view, int id) {
    ComPtr<ICoreWebView2_13> newer; ComPtr<ICoreWebView2Profile> who; ComPtr<ICoreWebView2Profile2> whole;
    auto done = when<ICoreWebView2ClearBrowsingDataCompletedHandler>([id](HRESULT result) { if (FAILED(result)) refuse(id, problem(result)); else answer(id, "true"); });
    if (SUCCEEDED(view.page.As(&newer)) && SUCCEEDED(newer->get_Profile(&who)) && SUCCEEDED(who.As(&whole)) && SUCCEEDED(whole->ClearBrowsingDataAll(done))) return;
    ComPtr<ICoreWebView2_2> older; ComPtr<ICoreWebView2CookieManager> jar;
    if (SUCCEEDED(view.page.As(&older)) && SUCCEEDED(older->get_CookieManager(&jar)) && SUCCEEDED(jar->DeleteAllCookies())) answer(id, "true"); else refuse(id, L"This PC's web engine is too old.");
}

void obey(Message &m) {
    std::string what = m["do"]; int id = m.number("id"), number = m.number("view");
    if (what == "quit") { PostQuitMessage(0); return; }
    if (!engine) { early.push_back(m); return; }
    if (what == "open") { open(m); return; }
    auto view = find(number);
    if (!view) { if (id) refuse(id, L"The page is gone."); return; }
    if (what == "close") { finish(number); return; }
    if (!view->page) { view->waiting.push_back(m); return; }
    auto page = view->page.Get();
    if (what == "go") { std::wstring to = m.text("address"); if (HRESULT result = page->Navigate(to.c_str()); FAILED(result)) say(Line("refused", number)("address", to)); }
    else if (what == "back") page->GoBack();
    else if (what == "forward") page->GoForward();
    else if (what == "reload") page->Reload();
    else if (what == "stop") page->Stop();
    else if (what == "place") {
        bool isShown = !m.has("shown") || m.is("shown");
        if (isShown != view->isShown) { view->isShown = isShown; view->control->put_IsVisible(isShown); if (view->root && !view->isApart && !isShown) ShowWindow(view->window, SW_HIDE); }
        if (m.has("scale") && !view->isSeen()) { view->scale = std::clamp(m.real("scale", 1), 0.1, 8.0); if (ComPtr<ICoreWebView2Controller3> newer; SUCCEEDED(view->control.As(&newer))) newer->put_RasterizationScale(view->scale); }
        if (view->isApart) { if (isShown) ShowWindow(view->window, SW_SHOWNA); } else place(*view, m.number("x"), m.number("y"), std::clamp(m.number("w", 1), 1, 16000), std::clamp(m.number("h", 1), 1, 16000));
    }
    else if (what == "focus") { view->wantsFocus = true; if (view->isApart) SetForegroundWindow(view->window); if (view->hasPage) giveKeys(*view); }
    else if (what == "blur") { view->wantsFocus = false; if (view->root && !view->isApart) takeKeys(*view); }
    else if (what == "run") {
        HRESULT begun = page->ExecuteScript(m.text("code").c_str(), when<ICoreWebView2ExecuteScriptCompletedHandler>([id](HRESULT result, LPCWSTR json) { if (FAILED(result)) refuse(id, problem(result)); else answer(id, json && *json ? utf8(json) : "null"); }));
        if (FAILED(begun)) refuse(id, problem(begun));
    }
    else if (what == "picture") picture(*view, id, m["kind"] == "jpeg");
    else if (what == "print") print(*view, id, m);
    else if (what == "cookies") cookies(*view, id);
    else if (what == "forget") forget(*view, id);
    else if (id) refuse(id, L"What?");
}

// MARK: Beginning and end

void makeCookie();

static DWORD WINAPI listen(void *) {
    std::string line; char part[65536]; DWORD got = 0; HANDLE in = GetStdHandle(STD_INPUT_HANDLE);
    while (ReadFile(in, part, sizeof part, &got, nullptr) && got) for (DWORD i = 0; i < got; i++) {
        if (part[i] != '\n') { line += part[i]; continue; }
        auto m = new Message; if (m->read(line)) PostMessageW(ears, WM_APP, 0, reinterpret_cast<LPARAM>(m)); else delete m;
        line.clear();
    }
    // The app is gone, however that happened.
    PostMessageW(ears, WM_APP + 2, 0, 0);
    Sleep(8000); ExitProcess(5);  // should the engine hang
}
static LRESULT CALLBACK hears(HWND window, UINT what, WPARAM a, LPARAM b) {
    if (what == WM_APP) { std::unique_ptr<Message> m(reinterpret_cast<Message *>(b)); obey(*m); return 0; }
    if (what == WM_APP + 1) { finish(int(a)); return 0; }
    if (what == WM_APP + 2) { PostQuitMessage(0); return 0; }
    return DefWindowProcW(window, what, a, b);
}

int WINAPI wWinMain(HINSTANCE self, HINSTANCE, PWSTR, int) {
    makeCookie();
    int count = 0; LPWSTR *said = CommandLineToArgvW(GetCommandLineW(), &count);
    Text version; bool isThere = SUCCEEDED(GetAvailableCoreWebView2BrowserVersionString(nullptr, &version)) && version.p;
    if (count == 2 && std::wstring(said[1]) == L"version") { say(isThere ? Line("hello")("version", version.str()) : Line("missing")); return isThere ? 0 : 3; }
    if (count < 3) { MessageBoxW(nullptr, L"This is a part of Transformer. Please open Transformer instead.", L"Transformer", MB_ICONINFORMATION); return 2; }
    isPaper = std::wstring(said[1]) == L"paper"; folder = said[2];
    SetProcessDpiAwarenessContext(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2);
    CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);
    WNDCLASSEXW kind{sizeof kind}; kind.lpfnWndProc = happens; kind.hInstance = self; kind.lpszClassName = L"TransformerWeb"; kind.hCursor = LoadCursorW(nullptr, IDC_ARROW); RegisterClassExW(&kind);
    WNDCLASSEXW quiet{sizeof quiet}; quiet.lpfnWndProc = hears; quiet.hInstance = self; quiet.lpszClassName = L"TransformerWebEars"; RegisterClassExW(&quiet);
    ears = CreateWindowExW(0, L"TransformerWebEars", L"", 0, 0, 0, 0, 0, HWND_MESSAGE, nullptr, self, nullptr);

    if (!isThere) { say(Line("missing")); return 3; }
    auto options = new Options;  // lives as long as this program
    // Whatever the rules in "serve" should miss: no names are found, and the only way out leads nowhere. And a window that's never seen is drawn all the same.
    if (isPaper) options->arguments = L"--host-resolver-rules=\"MAP * ~NOTFOUND\" --proxy-server=\"127.0.0.1:9\" --proxy-bypass-list=\"<-loopback>\" --disable-features=CalculateNativeWinOcclusion --disable-backgrounding-occluded-windows --disable-renderer-backgrounding --disable-background-networking";
    else options->arguments = L"--autoplay-policy=no-user-gesture-required";
    HRESULT begun = CreateCoreWebView2EnvironmentWithOptions(nullptr, folder.c_str(), options, when<ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler>([](HRESULT result, ICoreWebView2Environment *made) {
        if (FAILED(result) || !made) { say(Line("missing")("error", problem(result))); PostQuitMessage(3); return; }
        engine = made;
        Text version; made->get_BrowserVersionString(&version);
        say(Line("hello")("version", version.str()));
        auto first = std::move(early); early.clear(); for (auto &m : first) obey(m);
    }));
    if (FAILED(begun)) { say(Line("missing")("error", problem(begun))); return 3; }
    CloseHandle(CreateThread(nullptr, 0, listen, nullptr, 0, nullptr));
    MSG message; while (GetMessageW(&message, nullptr, 0, 0) > 0) { TranslateMessage(&message); DispatchMessageW(&message); }
    // In order, so that the engine writes down who is signed in.
    while (!views.empty()) finish(views.begin()->first);
    engine = nullptr;
    return int(message.wParam);
}
