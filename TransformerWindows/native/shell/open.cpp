// TransformerOpen.exe: what Explorer, links and the taskbar start. Hands everything to the app that runs already, or starts it. Without Java this takes a few milliseconds.
//   TransformerOpen FILE… | transformer:LINK | --convert FILE…      --quit      --explorer on|off      --forget
#include "one.h"
#include <shellapi.h>

static std::string narrow(const wchar_t *text) {
    std::string out(WideCharToMultiByte(CP_UTF8, 0, text, -1, nullptr, 0, nullptr, nullptr), 0);
    WideCharToMultiByte(CP_UTF8, 0, text, -1, out.data(), (int)out.size(), nullptr, nullptr);
    if (!out.empty()) out.pop_back();
    return out;
}
/// As programs take their command line apart again: quotes around it, and care for the ones inside.
static std::wstring quoted(const std::wstring &word) {
    std::wstring out = L"\""; size_t slashes = 0;
    for (wchar_t c : word) {
        if (c == '\\') { slashes++; continue; }
        out.append(c == '"' ? slashes * 2 + 1 : slashes, '\\'); slashes = 0; out += c;
    }
    return out.append(slashes * 2, '\\') + L"\"";
}

int WINAPI wWinMain(HINSTANCE, HINSTANCE, LPWSTR, int) {
    int count; wchar_t **words = CommandLineToArgvW(GetCommandLineW(), &count);
    const std::wstring what = count > 1 ? words[1] : L"";
    if (what == L"--explorer") { one::explorer(count < 3 || wcscmp(words[2], L"off")); return 0; }
    if (what == L"--forget") { one::forget(L"Transformer.AnyFormat"); return 0; }
    if (what == L"--quit") {
        HWND window = one::running(); DWORD id = 0;
        if (!window || !GetWindowThreadProcessId(window, &id)) return 0;
        HANDLE process = OpenProcess(SYNCHRONIZE, FALSE, id);
        one::send(one::QUIT, "", 0);
        DWORD ended = process ? WaitForSingleObject(process, 20000) : WAIT_FAILED;
        return ended == WAIT_OBJECT_0 ? 0 : 1;
    }
    std::vector<std::string> all;
    std::wstring line = quoted(one::own_path());
    for (int i = 1; i < count; i++) {
        std::wstring word = words[i];
        // The app that runs already has another current folder.
        if (GetFileAttributesW(word.c_str()) != INVALID_FILE_ATTRIBUTES) { std::wstring full(32768, 0); DWORD n = GetFullPathNameW(word.c_str(), (DWORD)full.size(), full.data(), nullptr); if (n && n < full.size()) word = full.substr(0, n); }
        all.push_back(narrow(word.c_str())); line += L" " + quoted(word);
    }
    // Explorer starts one of these for every file that was selected. The first starts the app, the others wait until it listens.
    HANDLE turn = CreateMutexW(nullptr, FALSE, L"Local\\Transformer.opening");
    WaitForSingleObject(turn, 20000);
    int answer = 0;
    if (one::running()) answer = one::send(one::ARGUMENTS, one::pack(all), 0) ? 0 : 1;
    else {
        STARTUPINFOW start{}; start.cb = sizeof start; PROCESS_INFORMATION made{};
        if (!CreateProcessW(one::own_path().c_str(), line.data(), nullptr, nullptr, FALSE, 0, nullptr, nullptr, &start, &made)) answer = 2;
        else { AllowSetForegroundWindow(made.dwProcessId); for (int i = 0; i < 1500 && !one::running() && WaitForSingleObject(made.hProcess, 10) == WAIT_TIMEOUT; i++) {} }
    }
    ReleaseMutex(turn);
    return answer;
}
