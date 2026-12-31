// Files, as Explorer knows them: dialogs, the recycle bin, dragging out of the window, clipboard, small pictures, folders, drives, and sharing with other apps.
#include "common.h"
#include <windows.foundation.h>
#include <windows.storage.h>
#include <windows.applicationmodel.datatransfer.h>

/// Explorer's functions don't know the prefix for long paths. The short name that most drives keep for every file helps out.
static wstring for_explorer(const wstring &path) {
    if (path.size() < 248) return path;
    wstring full = long_path(path), out(32768, 0); DWORD n = GetShortPathNameW(full.c_str(), out.data(), (DWORD)out.size());
    if (!n || n >= out.size()) return path;
    out.resize(n);
    return out.starts_with(L"\\\\?\\UNC\\") ? L"\\\\" + out.substr(8) : out.starts_with(L"\\\\?\\") ? out.substr(4) : out;
}
static ComPtr<IShellItem> item(const wstring &path) { ComPtr<IShellItem> out; SHCreateItemFromParsingName(for_explorer(path).c_str(), nullptr, IID_PPV_ARGS(&out)); return out; }
static string path_of(IShellItem *item) { Memory name; return item && SUCCEEDED(item->GetDisplayName(SIGDN_FILESYSPATH, (LPWSTR *)&name.p)) ? narrow((wchar_t *)name.p) : ""; }

/// On the thread that asked: some of this waits for virus scanners or questions of Windows, and the hidden window has to go on listening.
static void here(const std::function<void()> &work) { Com com(true); work(); }

// MARK: Dialogs

/// "kind": 0 open, 1 open several, 2 save, 3 a folder. Filters are pairs of a name and "*.png;*.jpg". Comes back with nothing when somebody changes their mind.
CALL(jobjectArray, dialog, jlong owner, jint kind, jbyteArray title, jbyteArray button, jobjectArray filters, jbyteArray name, jbyteArray folder) {
    const wstring t = wtext(env, title), b = wtext(env, button), n = wtext(env, name), f = wtext(env, folder); const auto kinds = wtexts(env, filters); vector<string> out;
    on_shell([&] {
        ComPtr<IFileDialog> dialog; ComPtr<IFileOpenDialog> open; ComPtr<IShellItem> one;
        if (FAILED(CoCreateInstance(kind == 2 ? CLSID_FileSaveDialog : CLSID_FileOpenDialog, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&dialog)))) return;
        FILEOPENDIALOGOPTIONS options; dialog->GetOptions(&options);
        dialog->SetOptions(options | FOS_FORCEFILESYSTEM | FOS_NOCHANGEDIR | (kind == 1 ? FOS_ALLOWMULTISELECT : 0) | (kind == 2 ? FOS_OVERWRITEPROMPT | FOS_PATHMUSTEXIST : FOS_PATHMUSTEXIST | FOS_FILEMUSTEXIST) | (kind == 3 ? FOS_PICKFOLDERS : 0));
        if (!t.empty()) dialog->SetTitle(t.c_str());
        if (!b.empty()) dialog->SetOkButtonLabel(b.c_str());
        vector<COMDLG_FILTERSPEC> specs; for (size_t i = 0; i + 1 < kinds.size(); i += 2) specs.push_back({kinds[i].c_str(), kinds[i + 1].c_str()});
        if (kind != 3 && !specs.empty()) dialog->SetFileTypes((UINT)specs.size(), specs.data());
        if (kind == 2 && !n.empty()) { dialog->SetFileName(n.c_str()); if (auto dot = n.rfind(L'.'); dot != wstring::npos) dialog->SetDefaultExtension(n.c_str() + dot + 1); }
        if (!f.empty()) if (auto at = item(f)) dialog->SetFolder(at.Get());
        // Windows remembers the last folder for each of these.
        static const GUID ours = {0x3D0C5D52, 0x7A1B, 0x4E3E, {0x9A, 0x51, 0x6B, 0x5C, 0x2F, 0x0E, 0x44, 0x10}}; GUID g = ours; g.Data4[7] = (BYTE)(kind == 1 ? 0 : kind); dialog->SetClientGuid(g);
        if (FAILED(dialog->Show((HWND)owner))) return;
        if (kind < 2 && SUCCEEDED(dialog.As(&open))) {
            ComPtr<IShellItemArray> all; DWORD count = 0; if (FAILED(open->GetResults(&all)) || FAILED(all->GetCount(&count))) return;
            for (DWORD i = 0; i < count; i++) if (SUCCEEDED(all->GetItemAt(i, one.ReleaseAndGetAddressOf()))) if (auto p = path_of(one.Get()); !p.empty()) out.push_back(p);
        } else if (SUCCEEDED(dialog->GetResult(&one))) if (auto p = path_of(one.Get()); !p.empty()) out.push_back(p);
    });
    return list(env, out);
}

// MARK: Open and show

/// Opens the folder and marks the files in it.
CALL(jboolean, reveal, jobjectArray paths) {
    std::map<wstring, vector<wstring>> folders; bool done = false;
    for (auto &p : wtexts(env, paths)) if (auto cut = p.find_last_of(L"\\/"); cut != wstring::npos) folders[p.substr(0, cut + 1)].push_back(p);
    here([&] {
        int windows = 0;
        for (auto &[folder, files] : folders) {
            if (++windows > 3) break;
            PIDLIST_ABSOLUTE where = nullptr; vector<PIDLIST_ABSOLUTE> all; vector<PCUITEMID_CHILD> names;
            if (FAILED(SHParseDisplayName(for_explorer(folder).c_str(), nullptr, &where, 0, nullptr))) continue;
            for (auto &f : files) { PIDLIST_ABSOLUTE id; if (SUCCEEDED(SHParseDisplayName(for_explorer(f).c_str(), nullptr, &id, 0, nullptr))) { all.push_back(id); names.push_back(ILFindLastID(id)); } }
            done |= SUCCEEDED(SHOpenFolderAndSelectItems(where, (UINT)names.size(), names.data(), 0));
            for (auto id : all) CoTaskMemFree(id);
            CoTaskMemFree(where);
        }
    });
    return done;
}
/// Whether opening it runs what's written in it. Windows has a list of its own, but it belongs to a part of Windows that companies can empty.
static bool starts_something(const wstring &path) {
    // Windows leaves out dots and spaces at the end, and so does whoever wants to hide something.
    const wstring p = path.substr(0, path.find_last_not_of(L". ") + 1); const wchar_t *ending = PathFindExtensionW(p.c_str());
    if (!*ending) return false;
    if (AssocIsDangerous(ending)) return true;
    for (const wchar_t *bad : {L".exe", L".com", L".scr", L".pif", L".bat", L".cmd", L".ps1", L".psm1", L".vbs", L".vbe", L".js", L".jse", L".wsf", L".wsh", L".hta", L".msi", L".msp", L".msc", L".msix", L".msixbundle", L".appx", L".appxbundle", L".appinstaller", L".reg", L".lnk", L".url", L".cpl", L".jar", L".scf", L".inf", L".chm", L".application", L".appref-ms", L".library-ms", L".search-ms", L".settingcontent-ms", L".diagcab", L".gadget", L".sys", L".dll"})
        if (!_wcsicmp(ending, bad)) return true;
    return false;
}
/// 0 done, 1 didn't work, 2 this is a program or a script and somebody should be asked first, 3 no app knows this kind.
CALL(jint, openFile, jlong owner, jbyteArray path, jboolean sure) {
    const wstring p = for_explorer(wtext(env, path));
    if (!sure && !PathIsDirectoryW(p.c_str()) && starts_something(p)) return 2;
    int answer = 1;
    here([&] {
        SHELLEXECUTEINFOW what{}; what.cbSize = sizeof what; what.fMask = SEE_MASK_FLAG_NO_UI | SEE_MASK_NOASYNC; what.hwnd = (HWND)owner; what.lpFile = p.c_str(); what.nShow = SW_SHOWNORMAL;
        answer = ShellExecuteExW(&what) ? 0 : GetLastError() == ERROR_NO_ASSOCIATION ? 3 : GetLastError() == ERROR_CANCELLED ? 0 : 1;
    });
    return answer;
}
CALL(jboolean, openFileWith, jlong owner, jbyteArray path) {
    const wstring p = for_explorer(wtext(env, path)); HRESULT answer = E_FAIL;
    here([&] { OPENASINFO what{p.c_str(), nullptr, (OPEN_AS_INFO_FLAGS)(OAIF_EXEC | OAIF_HIDE_REGISTRATION)}; answer = SHOpenWithDialog((HWND)owner, &what); });
    return SUCCEEDED(answer) || answer == HRESULT_FROM_WIN32(ERROR_CANCELLED);
}
/// Pages in the browser and in Windows' settings. Nothing else gets through, whatever a page or a file asks for.
CALL(jboolean, openLink, jbyteArray link) {
    const wstring l = wtext(env, link); bool fine = false, done = false;
    for (const wchar_t *start : {L"https://", L"http://", L"ms-settings:", L"mailto:"}) fine |= !_wcsnicmp(l.c_str(), start, wcslen(start));
    if (!fine || l.find_first_of(L"\"\r\n") != wstring::npos) return false;
    here([&] { SHELLEXECUTEINFOW what{}; what.cbSize = sizeof what; what.fMask = SEE_MASK_FLAG_NO_UI | SEE_MASK_NOASYNC; what.lpFile = l.c_str(); what.nShow = SW_SHOWNORMAL; done = ShellExecuteExW(&what); });
    return done;
}
/// Tells Windows that a file came out of the internet, as browsers do. Then it warns before it starts a program, and Office opens the file with care.
CALL(jboolean, fromInternet, jbyteArray path, jbyteArray address) {
    string where = text(env, address); if (where.find_first_of("\r\n") != string::npos) where.clear();
    const string words = "[ZoneTransfer]\r\nZoneId=3\r\n" + (where.empty() ? "" : "HostUrl=" + where + "\r\n"); DWORD n;
    HANDLE file = CreateFileW((long_path(wtext(env, path)) + L":Zone.Identifier").c_str(), GENERIC_WRITE, 0, nullptr, CREATE_ALWAYS, 0, nullptr); if (file == INVALID_HANDLE_VALUE) return false;
    bool done = WriteFile(file, words.data(), (DWORD)words.size(), &n, nullptr); CloseHandle(file); return done;
}

// MARK: Recycle bin

/// Says no when Windows is about to delete something for good because it doesn't fit into the bin or the drive has none.
struct Careful final : IFileOperationProgressSink {
    std::atomic<ULONG> count{1};
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID id, void **out) override { if (id == IID_IUnknown || id == __uuidof(IFileOperationProgressSink)) { *out = this; AddRef(); return S_OK; } *out = nullptr; return E_NOINTERFACE; }
    ULONG STDMETHODCALLTYPE AddRef() override { return ++count; }
    ULONG STDMETHODCALLTYPE Release() override { ULONG n = --count; if (!n) delete this; return n; }
    HRESULT STDMETHODCALLTYPE PreDeleteItem(DWORD flags, IShellItem *) override { return flags & TSF_DELETE_RECYCLE_IF_POSSIBLE ? S_OK : E_ABORT; }
    HRESULT STDMETHODCALLTYPE StartOperations() override { return S_OK; }
    HRESULT STDMETHODCALLTYPE FinishOperations(HRESULT) override { return S_OK; }
    HRESULT STDMETHODCALLTYPE PreRenameItem(DWORD, IShellItem *, LPCWSTR) override { return S_OK; }
    HRESULT STDMETHODCALLTYPE PostRenameItem(DWORD, IShellItem *, LPCWSTR, HRESULT, IShellItem *) override { return S_OK; }
    HRESULT STDMETHODCALLTYPE PreMoveItem(DWORD, IShellItem *, IShellItem *, LPCWSTR) override { return S_OK; }
    HRESULT STDMETHODCALLTYPE PostMoveItem(DWORD, IShellItem *, IShellItem *, LPCWSTR, HRESULT, IShellItem *) override { return S_OK; }
    HRESULT STDMETHODCALLTYPE PreCopyItem(DWORD, IShellItem *, IShellItem *, LPCWSTR) override { return S_OK; }
    HRESULT STDMETHODCALLTYPE PostCopyItem(DWORD, IShellItem *, IShellItem *, LPCWSTR, HRESULT, IShellItem *) override { return S_OK; }
    HRESULT STDMETHODCALLTYPE PostDeleteItem(DWORD, IShellItem *, HRESULT, IShellItem *) override { return S_OK; }
    HRESULT STDMETHODCALLTYPE PreNewItem(DWORD, IShellItem *, LPCWSTR) override { return S_OK; }
    HRESULT STDMETHODCALLTYPE PostNewItem(DWORD, IShellItem *, LPCWSTR, LPCWSTR, DWORD, HRESULT, IShellItem *) override { return S_OK; }
    HRESULT STDMETHODCALLTYPE UpdateProgress(UINT, UINT) override { return S_OK; }
    HRESULT STDMETHODCALLTYPE ResetTimer() override { return S_OK; }
    HRESULT STDMETHODCALLTYPE PauseTimer() override { return S_OK; }
    HRESULT STDMETHODCALLTYPE ResumeTimer() override { return S_OK; }
};
/// Returns what is still there.
CALL(jobjectArray, recycle, jlong owner, jobjectArray paths) {
    const auto all = wtexts(env, paths);
    here([&] {
        for (auto &p : all) { // one by one: what can't go doesn't keep the others
            ComPtr<IFileOperation> work; auto what = item(p); if (!what || FAILED(CoCreateInstance(CLSID_FileOperation, nullptr, CLSCTX_ALL, IID_PPV_ARGS(&work)))) continue;
            work->SetOwnerWindow((HWND)owner); work->SetOperationFlags(FOF_ALLOWUNDO | FOF_NOCONFIRMATION | FOF_NOERRORUI | FOF_SILENT | FOFX_RECYCLEONDELETE | FOFX_EARLYFAILURE);
            ComPtr<IFileOperationProgressSink> sink; sink.Attach(new Careful); DWORD token;
            work->Advise(sink.Get(), &token); if (SUCCEEDED(work->DeleteItem(what.Get(), nullptr))) work->PerformOperations(); work->Unadvise(token);
        }
    });
    vector<string> left; for (auto &p : all) if (GetFileAttributesW(long_path(p).c_str()) != INVALID_FILE_ATTRIBUTES) left.push_back(narrow(p));
    return list(env, left);
}

// MARK: Dragging and the clipboard

static ComPtr<IShellItemArray> array_of(const vector<wstring> &paths) {
    vector<PIDLIST_ABSOLUTE> ids; ComPtr<IShellItemArray> out;
    for (auto &p : paths) { PIDLIST_ABSOLUTE id; if (SUCCEEDED(SHParseDisplayName(for_explorer(p).c_str(), nullptr, &id, 0, nullptr))) ids.push_back(id); }
    if (!ids.empty()) SHCreateShellItemArrayFromIDLists((UINT)ids.size(), (PCIDLIST_ABSOLUTE *)ids.data(), &out);
    for (auto id : ids) CoTaskMemFree(id);
    return out;
}
/// What travels when files are dragged.
static ComPtr<IDataObject> parcel(const vector<wstring> &paths) {
    ComPtr<IDataObject> out; ComPtr<IShellItemArray> items = array_of(paths);
    if (!items || SUCCEEDED(items->BindToHandler(nullptr, BHID_DataObject, IID_PPV_ARGS(&out)))) return out;
    // Older ways of Windows, for files of one folder.
    vector<PIDLIST_ABSOLUTE> ids; vector<PCUITEMID_CHILD> names; ComPtr<IShellFolder> folder;
    for (auto &p : paths) { PIDLIST_ABSOLUTE id; if (SUCCEEDED(SHParseDisplayName(for_explorer(p).c_str(), nullptr, &id, 0, nullptr))) { ids.push_back(id); names.push_back(ILFindLastID(id)); } }
    if (!ids.empty() && SUCCEEDED(SHBindToParent(ids[0], IID_PPV_ARGS(&folder), nullptr))) folder->GetUIObjectOf(nullptr, (UINT)names.size(), names.data(), IID_IDataObject, nullptr, (void **)out.GetAddressOf());
    for (auto id : ids) CoTaskMemFree(id);
    return out;
}
/// Goes on while the button is down; Esc calls it off.
struct Hand final : IDropSource {
    std::atomic<ULONG> count{1};
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID id, void **out) override { if (id == IID_IUnknown || id == IID_IDropSource) { *out = this; AddRef(); return S_OK; } *out = nullptr; return E_NOINTERFACE; }
    ULONG STDMETHODCALLTYPE AddRef() override { return ++count; }
    ULONG STDMETHODCALLTYPE Release() override { ULONG n = --count; if (!n) delete this; return n; }
    HRESULT STDMETHODCALLTYPE QueryContinueDrag(BOOL escape, DWORD keys) override { return escape ? DRAGDROP_S_CANCEL : keys & (MK_LBUTTON | MK_RBUTTON) ? S_OK : DRAGDROP_S_DROP; }
    HRESULT STDMETHODCALLTYPE GiveFeedback(DWORD) override { return DRAGDROP_S_USEDEFAULTCURSORS; }
};
/// Drags files out of the window until the button is let go. 0 dropped nowhere, 1 copied, 2 moved, 4 linked, -1 it didn't start. The picture hangs at (x, y) from the mouse.
CALL(jint, dragOut, jlong window, jobjectArray paths, jintArray dots, jint width, jint x, jint y) {
    const auto all = wtexts(env, paths); vector<jint> picture(dots ? env->GetArrayLength(dots) : 0); if (!picture.empty()) env->GetIntArrayRegion(dots, 0, (jsize)picture.size(), picture.data());
    HWND h = (HWND)window; int answer = -1;
    // On the thread the window belongs to: only there does Windows know that the button is pressed.
    on_window(h, [&] {
        ComPtr<IDataObject> data = parcel(all); DWORD effect = DROPEFFECT_NONE;
        // Somebody was quicker: nothing would ever end it.
        if (!data || !is_pressed()) return;
        if (width > 0 && picture.size() >= (size_t)width) {
            SHDRAGIMAGE image{}; image.sizeDragImage = {width, (LONG)(picture.size() / width)}; image.ptOffset = {x, y}; image.crColorKey = CLR_NONE;
            void *to; ComPtr<IDragSourceHelper> helper;
            if ((image.hbmpDragImage = bitmap(width, image.sizeDragImage.cy, &to))) {
                for (size_t i = 0; i < (size_t)width * image.sizeDragImage.cy; i++) { DWORD c = (DWORD)picture[i], a = c >> 24; ((DWORD *)to)[i] = a << 24 | (c >> 16 & 255) * a / 255 << 16 | (c >> 8 & 255) * a / 255 << 8 | (c & 255) * a / 255; }
                if (FAILED(CoCreateInstance(CLSID_DragDropHelper, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&helper))) || FAILED(helper->InitializeFromBitmap(&image, data.Get()))) DeleteObject(image.hbmpDragImage);
            }
        }
        ComPtr<IDropSource> hand; hand.Attach(new Hand);
        HRESULT done = SHDoDragDrop(h, data.Get(), hand.Get(), DROPEFFECT_COPY | DROPEFFECT_LINK, &effect);
        answer = done == DRAGDROP_S_DROP ? (int)effect : SUCCEEDED(done) ? 0 : -1;
    });
    // Windows has swallowed the "let go". Without it the app would think the button is still down.
    if (HWND child = GetWindow(h, GW_CHILD)) PostMessageW(child, WM_LBUTTONUP, 0, MAKELPARAM(-1, -1));
    return answer;
}

/// Somebody else may be busy with it for a moment.
struct Clipboard { bool open = false; Clipboard() { for (int i = 0; i < 20 && !(open = OpenClipboard(listener())); i++) Sleep(10); } ~Clipboard() { if (open) CloseClipboard(); } };
static void put(UINT format, const void *data, size_t size) {
    HGLOBAL memory = GlobalAlloc(GMEM_MOVEABLE, size); if (!memory) return;
    memcpy(GlobalLock(memory), data, size); GlobalUnlock(memory);
    if (!SetClipboardData(format, memory)) GlobalFree(memory);
}
static string taken(UINT format) {
    HGLOBAL memory = GetClipboardData(format); const void *p = memory ? GlobalLock(memory) : nullptr; if (!p) return {};
    string out((const char *)p, GlobalSize(memory)); GlobalUnlock(memory); return out;
}
static UINT png() { static const UINT f = RegisterClipboardFormatW(L"PNG"); return f; }

CALL(jboolean, copyFiles, jobjectArray paths, jboolean move) {
    wstring names; for (auto &p : wtexts(env, paths)) names += for_explorer(p) + L'\0';
    if (names.empty()) return false;
    names += L'\0';
    DROPFILES head{sizeof(DROPFILES), {}, FALSE, TRUE}; string all((const char *)&head, sizeof head); all.append((const char *)names.data(), names.size() * 2); bool done = false;
    on_shell([&] {
        Clipboard c; if (!c.open) return; EmptyClipboard(); put(CF_HDROP, all.data(), all.size());
        DWORD how = move ? DROPEFFECT_MOVE : DROPEFFECT_COPY | DROPEFFECT_LINK; put(RegisterClipboardFormatW(CFSTR_PREFERREDDROPEFFECT), &how, sizeof how); done = true;
    });
    return done;
}
/// "secret" things don't appear in the history of the clipboard and don't travel to other PCs.
CALL(jboolean, copyText, jbyteArray what, jboolean secret) {
    const wstring words = wtext(env, what); bool done = false;
    on_shell([&] {
        Clipboard c; if (!c.open) return; EmptyClipboard(); put(CF_UNICODETEXT, words.c_str(), (words.size() + 1) * 2); done = true;
        if (secret) { DWORD no = 0; put(RegisterClipboardFormatW(L"ExcludeClipboardContentFromMonitorProcessing"), &no, 4); put(RegisterClipboardFormatW(L"CanIncludeInClipboardHistory"), &no, 4); put(RegisterClipboardFormatW(L"CanUploadToCloudClipboard"), &no, 4); }
    });
    return done;
}
/// A picture as PNG for apps that know see-through dots, and as a plain one for all others.
CALL(jboolean, copyPicture, jbyteArray file, jintArray dots, jint width) {
    const string whole = text(env, file); vector<jint> d(env->GetArrayLength(dots)); env->GetIntArrayRegion(dots, 0, (jsize)d.size(), d.data()); if (width <= 0 || d.size() < (size_t)width) return false;
    BITMAPV5HEADER head{}; head.bV5Size = sizeof head; head.bV5Width = width; head.bV5Height = (LONG)(d.size() / width); head.bV5Planes = 1; head.bV5BitCount = 32; head.bV5Compression = BI_BITFIELDS; head.bV5SizeImage = (DWORD)(d.size() * 4);
    head.bV5RedMask = 0xFF0000; head.bV5GreenMask = 0xFF00; head.bV5BlueMask = 0xFF; head.bV5AlphaMask = 0xFF000000; head.bV5CSType = LCS_sRGB; head.bV5Intent = LCS_GM_IMAGES;
    string all((const char *)&head, sizeof head); for (LONG y = head.bV5Height; y--;) all.append((const char *)&d[(size_t)y * width], (size_t)width * 4); // from the bottom up: some programs only know that
    bool done = false;
    on_shell([&] { Clipboard c; if (!c.open) return; EmptyClipboard(); if (!whole.empty()) put(png(), whole.data(), whole.size()); put(CF_DIBV5, all.data(), all.size()); done = true; });
    return done;
}
/// Bits: 1 files, 2 a picture, 4 text.
CALL(jint, clipboardHas) { return (IsClipboardFormatAvailable(CF_HDROP) ? 1 : 0) | (IsClipboardFormatAvailable(png()) || IsClipboardFormatAvailable(CF_DIB) ? 2 : 0) | (IsClipboardFormatAvailable(CF_UNICODETEXT) ? 4 : 0); }
/// Other apps, and this one for very long paths, hand over names like "TIEF~1.TXT".
static wstring whole_name(const wstring &path) {
    if (path.find(L'~') == wstring::npos) return path;
    const wstring full = long_path(path); wstring out(32768, 0); out.resize(GetLongPathNameW(full.c_str(), out.data(), (DWORD)out.size()));
    if (out.empty() || out.size() >= 32768) return path;
    return out.starts_with(L"\\\\?\\UNC\\") ? L"\\\\" + out.substr(8) : out.starts_with(L"\\\\?\\") ? out.substr(4) : out;
}
CALL(jobjectArray, pasteFiles) {
    vector<string> out;
    on_shell([&] {
        Clipboard c; if (!c.open) return; auto drop = (HDROP)GetClipboardData(CF_HDROP); if (!drop) return;
        for (UINT i = 0, n = DragQueryFileW(drop, 0xFFFFFFFF, nullptr, 0); i < n; i++) { wstring p(DragQueryFileW(drop, i, nullptr, 0) + 1, 0); p.resize(DragQueryFileW(drop, i, p.data(), (UINT)p.size())); out.push_back(narrow(whole_name(p))); }
    });
    return list(env, out);
}
CALL(jbyteArray, pasteText) {
    wstring out;
    on_shell([&] { Clipboard c; if (!c.open) return; string t = taken(CF_UNICODETEXT); out.assign((const wchar_t *)t.data(), t.size() / 2); out.resize(wcsnlen(out.c_str(), out.size())); });
    return bytes(env, out);
}
/// A finished picture file: a PNG, or a BMP with what the other app gave.
CALL(jbyteArray, pastePicture) {
    string out;
    on_shell([&] {
        Clipboard c; if (!c.open) return;
        out = taken(png()); if (!out.empty()) return;
        string dib = taken(CF_DIB); if (dib.size() < sizeof(BITMAPINFOHEADER)) return;
        auto head = (const BITMAPINFOHEADER *)dib.data();
        DWORD colours = head->biClrUsed ? head->biClrUsed : head->biBitCount <= 8 ? 1u << head->biBitCount : 0, masks = head->biSize == sizeof(BITMAPINFOHEADER) && head->biCompression == BI_BITFIELDS ? 12 : 0;
        if (head->biSize > dib.size() || colours > 256) return;
        BITMAPFILEHEADER file{}; file.bfType = 0x4D42; file.bfOffBits = (DWORD)sizeof file + head->biSize + masks + colours * 4; file.bfSize = (DWORD)(sizeof file + dib.size());
        out = string((const char *)&file, sizeof file) + dib;
    });
    return bytes(env, out);
}

// MARK: Small pictures

/// Width, then the dots. "only": nothing when Windows has just the symbol of the kind of file.
CALL(jintArray, thumbnail, jbyteArray path, jint size, jboolean only) {
    Com com(true); auto from = item(wtext(env, path)); ComPtr<IShellItemImageFactory> maker; HBITMAP picture = nullptr; DIBSECTION d{};
    if (!from || FAILED(from.As(&maker)) || FAILED(maker->GetImage({size, size}, only ? SIIGBF_THUMBNAILONLY : SIIGBF_RESIZETOFIT, &picture))) return nullptr;
    jintArray out = nullptr;
    if (GetObjectW(picture, sizeof d, &d) && d.dsBm.bmWidth > 0) {
        const int w = d.dsBm.bmWidth, h = abs(d.dsBm.bmHeight); vector<jint> all((size_t)w * h + 1); all[0] = w;
        BITMAPINFO want{}; want.bmiHeader = {sizeof(BITMAPINFOHEADER), w, -h, 1, 32, BI_RGB}; HDC screen = GetDC(nullptr); GetDIBits(screen, picture, 0, h, &all[1], &want, DIB_RGB_COLORS); ReleaseDC(nullptr, screen);
        bool see = false; if (d.dsBm.bmBitsPixel == 32) for (size_t i = 1; i < all.size() && !see; i++) see = (DWORD)all[i] >> 24;
        for (size_t i = 1; i < all.size(); i++) {
            DWORD c = (DWORD)all[i], a = c >> 24; if (!see) { all[i] = (jint)(c | 0xFF000000); continue; }
            auto back = [a](DWORD v) { return a ? std::min<DWORD>(255, v * 255 / a) : 0; }; all[i] = (jint)(a << 24 | back(c >> 16 & 255) << 16 | back(c >> 8 & 255) << 8 | back(c & 255));
        }
        if ((out = env->NewIntArray((jsize)all.size()))) env->SetIntArrayRegion(out, 0, (jsize)all.size(), all.data());
    }
    DeleteObject(picture);
    return out;
}

// MARK: Folders and drives

/// 0 downloads, 1 pictures, 2 music, 3 videos, 4 documents, 5 desktop. Where they really are, also after OneDrive has moved them.
CALL(jbyteArray, folder, jint which) {
    static const KNOWNFOLDERID *ids[] = {&FOLDERID_Downloads, &FOLDERID_Pictures, &FOLDERID_Music, &FOLDERID_Videos, &FOLDERID_Documents, &FOLDERID_Desktop}; Memory path;
    return which >= 0 && which < 6 && SUCCEEDED(SHGetKnownFolderPath(*ids[which], KF_FLAG_DEFAULT, nullptr, (PWSTR *)&path.p)) ? bytes(env, wstring((wchar_t *)path.p)) : nullptr;
}
/// Path, name, kind (2 can be taken out, 3 built in, 4 network, 5 disc), bytes free, bytes in all.
CALL(jobjectArray, drives) {
    vector<string> out; UINT before = SetErrorMode(SEM_FAILCRITICALERRORS); // no "insert a disc" window
    for (DWORD all = GetLogicalDrives(), i = 0; i < 26; i++) if (all >> i & 1) {
        wchar_t path[] = {(wchar_t)('A' + i), ':', '\\', 0}, name[MAX_PATH + 1] = L""; ULARGE_INTEGER free{}, whole{}; UINT kind = GetDriveTypeW(path);
        if (kind == DRIVE_REMOTE) { SHFILEINFOW info{}; if (SHGetFileInfoW(path, 0, &info, sizeof info, SHGFI_DISPLAYNAME)) wcsncpy(name, info.szDisplayName, MAX_PATH); }
        else if (!GetVolumeInformationW(path, name, MAX_PATH, nullptr, nullptr, nullptr, nullptr, 0)) continue; // no disc in it
        GetDiskFreeSpaceExW(path, &free, &whole, nullptr);
        out.push_back(row({narrow(path), narrow(name), std::to_string(kind), std::to_string(free.QuadPart), std::to_string(whole.QuadPart)}));
    }
    SetErrorMode(before);
    return list(env, out);
}

// MARK: Sharing with other apps

using namespace ABI::Windows::ApplicationModel::DataTransfer;
using ABI::Windows::Foundation::IAsyncOperation;
using ABI::Windows::Foundation::ITypedEventHandler;
using ABI::Windows::Foundation::Collections::IIterable;
using ABI::Windows::Foundation::Collections::IIterator;
using ABI::Windows::Storage::IStorageItem;
// The toolchain doesn't describe this one.
MIDL_INTERFACE("5984c710-daf2-43c8-8bb4-a4d3eacfd03f") IFilesByPath : public IInspectable { virtual HRESULT STDMETHODCALLTYPE GetFileFromPathAsync(HSTRING path, IInspectable **operation) = 0; };
__CRT_UUID_DECL(IFilesByPath, 0x5984c710, 0xdaf2, 0x43c8, 0x8b, 0xb4, 0xa4, 0xd3, 0xea, 0xcf, 0xd0, 0x3f)
static const GUID ITERABLE = {0xbb8b8418, 0x65d1, 0x544b, {0xb0, 0x83, 0x6d, 0x17, 0x2f, 0x56, 0x8c, 0x73}}, ITERATOR = {0x3305d6f6, 0xa93e, 0x517f, {0xa1, 0x8f, 0x41, 0x26, 0x91, 0xda, 0x98, 0x62}};
using Items = vector<ComPtr<IStorageItem>>;

/// A list as Windows wants to walk through it.
template <class I> struct Plain : I {
    std::atomic<ULONG> count{1}; const GUID &id; explicit Plain(const GUID &i) : id(i) {}
    virtual ~Plain() = default;
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID want, void **out) override { if (want == id || want == IID_IUnknown || want == __uuidof(IInspectable) || want == IID_IAgileObject) { *out = this; this->AddRef(); return S_OK; } *out = nullptr; return E_NOINTERFACE; }
    ULONG STDMETHODCALLTYPE AddRef() override { return ++count; }
    ULONG STDMETHODCALLTYPE Release() override { ULONG n = --count; if (!n) delete this; return n; }
    HRESULT STDMETHODCALLTYPE GetIids(ULONG *n, IID **all) override { *n = 0; *all = nullptr; return S_OK; }
    HRESULT STDMETHODCALLTYPE GetRuntimeClassName(HSTRING *name) override { *name = nullptr; return S_OK; }
    HRESULT STDMETHODCALLTYPE GetTrustLevel(TrustLevel *level) override { *level = BaseTrust; return S_OK; }
};
struct Walk final : Plain<IIterator<IStorageItem *>> {
    Items all; size_t at = 0; explicit Walk(Items a) : Plain(ITERATOR), all(std::move(a)) {}
    HRESULT STDMETHODCALLTYPE get_Current(IStorageItem **out) override { return at < all.size() ? all[at].CopyTo(out) : E_BOUNDS; }
    HRESULT STDMETHODCALLTYPE get_HasCurrent(boolean *yes) override { *yes = at < all.size(); return S_OK; }
    HRESULT STDMETHODCALLTYPE MoveNext(boolean *yes) override { if (at < all.size()) at++; *yes = at < all.size(); return S_OK; }
    HRESULT STDMETHODCALLTYPE GetMany(UINT32 room, IStorageItem **out, UINT32 *n) override { for (*n = 0; *n < room && at < all.size(); ++*n) all[at++].CopyTo(&out[*n]); return S_OK; }
};
struct Row final : Plain<IIterable<IStorageItem *>> { Items all; explicit Row(Items a) : Plain(ITERABLE), all(std::move(a)) {} HRESULT STDMETHODCALLTYPE First(IIterator<IStorageItem *> **out) override { *out = new Walk(all); return S_OK; } };

/// Opens Windows' own window for sharing: people nearby, mail, all apps that take something. Call it on a thread of its own.
CALL(jboolean, share, jlong window, jbyteArray title, jobjectArray paths, jbyteArray words) {
    Com com; const wstring name = wtext(env, title), says = wtext(env, words); const auto files = wtexts(env, paths); Items items; HWND h = (HWND)window;
    if (!files.empty()) {
        auto from = factory<IFilesByPath>(L"Windows.Storage.StorageFile"); if (!from) return false;
        for (auto &p : files) { ComPtr<IInspectable> work; if (FAILED(from->GetFileFromPathAsync(HText(p), &work)) || !wait(work.Get(), 15000)) continue;
            // All operations look alike: the result comes at the same place, after "tell me when it's done" (twice).
            ComPtr<IUnknown> file; ComPtr<IStorageItem> one; if (SUCCEEDED(((IAsyncOperation<ABI::Windows::Storage::StorageFile *> *)work.Get())->GetResults((ABI::Windows::Storage::IStorageFile **)file.GetAddressOf())) && SUCCEEDED(file.As(&one))) items.push_back(one); }
        if (items.empty()) return false;
    }
    bool done = false;
    on_window(h, [&] {
        auto door = factory<IDataTransferManagerInterop>(RuntimeClass_Windows_ApplicationModel_DataTransfer_DataTransferManager); static std::map<HWND, std::pair<ComPtr<IDataTransferManager>, EventRegistrationToken>> before; ComPtr<IDataTransferManager> manager;
        if (!door || FAILED(door->GetForWindow(h, __uuidof(IDataTransferManager), (void **)manager.GetAddressOf()))) return;
        if (auto old = before.find(h); old != before.end()) old->second.first->remove_DataRequested(old->second.second);
        EventRegistrationToken token;
        manager->add_DataRequested(listen<ITypedEventHandler<DataTransferManager *, DataRequestedEventArgs *>, IDataTransferManager *, IDataRequestedEventArgs *>([=](IDataTransferManager *, IDataRequestedEventArgs *e) {
            ComPtr<IDataRequest> request; ComPtr<IDataPackage> package; ComPtr<IDataPackagePropertySet> facts;
            if (FAILED(e->get_Request(&request)) || FAILED(request->get_Data(&package)) || FAILED(package->get_Properties(&facts))) return;
            facts->put_Title(HText(name.empty() ? L"Transformer" : name));
            if (!says.empty()) package->SetText(HText(says));
            if (!items.empty()) { ComPtr<IIterable<IStorageItem *>> all; all.Attach(new Row(items)); package->SetStorageItemsReadOnly(all.Get()); }
        }).Get(), &token);
        before[h] = {manager, token};
        done = SUCCEEDED(door->ShowShareUIForWindow(h));
    });
    return done;
}
