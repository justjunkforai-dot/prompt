// The small tools behind main.cpp, see web.h.
#include "web.h"
#include <cmath>

std::string utf8(const std::wstring &text) {
    if (text.empty()) return "";
    std::string out(size_t(WideCharToMultiByte(CP_UTF8, 0, text.c_str(), int(text.size()), nullptr, 0, nullptr, nullptr)), 0);
    WideCharToMultiByte(CP_UTF8, 0, text.c_str(), int(text.size()), out.data(), int(out.size()), nullptr, nullptr);
    return out;
}
std::wstring wide(const std::string &text) {
    if (text.empty()) return L"";
    std::wstring out(size_t(MultiByteToWideChar(CP_UTF8, 0, text.c_str(), int(text.size()), nullptr, 0)), 0);
    MultiByteToWideChar(CP_UTF8, 0, text.c_str(), int(text.size()), out.data(), int(out.size()));
    return out;
}
std::wstring host(const std::wstring &address) {
    size_t from = address.find(L"://"); if (from == std::wstring::npos) return L"";
    from += 3; std::wstring all = address.substr(from, address.find_first_of(L"/?#", from) - from);
    size_t name = all.rfind(L'@'); return name == std::wstring::npos ? all : all.substr(name + 1);
}
std::wstring problem(HRESULT result) {
    wchar_t text[512] = L"", number[32]; FormatMessageW(FORMAT_MESSAGE_FROM_SYSTEM | FORMAT_MESSAGE_IGNORE_INSERTS, nullptr, DWORD(result), 0, text, 512, nullptr);
    std::wstring all = text; while (!all.empty() && iswspace(all.back())) all.pop_back();
    wsprintfW(number, L"0x%08X", unsigned(result)); return all.empty() ? number : all + L" (" + number + L")";
}
bool looksLikeMedia(const std::wstring &address, const std::wstring &type) {
    if (starts(type, L"video/") || starts(type, L"audio/")) return true;
    std::wstring low = address + L" " + type; CharLowerBuffW(low.data(), DWORD(low.size()));
    for (auto sign : {L".m3u8", L".mpd", L".mp4", L".m4v", L".webm", L".mov", L".mp3", L".m4a", L"mpegurl", L"dash+xml"}) if (low.find(sign) != std::wstring::npos) return true;
    return false;
}
std::string base64(IStream *stream) {
    static const char signs[] = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    STATSTG about{}; stream->Stat(&about, STATFLAG_NONAME); stream->Seek({}, STREAM_SEEK_SET, nullptr);
    std::vector<BYTE> in(size_t(about.cbSize.QuadPart)); ULONG got = 0; stream->Read(in.data(), ULONG(in.size()), &got); in.resize(got);
    std::string out; out.reserve(in.size() * 4 / 3 + 4);
    for (size_t i = 0; i < in.size(); i += 3) {
        unsigned three = in[i] << 16 | (i + 1 < in.size() ? in[i + 1] << 8 : 0) | (i + 2 < in.size() ? in[i + 2] : 0);
        out += signs[three >> 18]; out += signs[three >> 12 & 63]; out += i + 1 < in.size() ? signs[three >> 6 & 63] : '='; out += i + 2 < in.size() ? signs[three & 63] : '=';
    }
    return out;
}

// MARK: Files of a document

/** Where a file really is, after all the links Windows knows. */
static std::wstring truth(HANDLE file) {
    std::wstring path(32768, 0); DWORD length = GetFinalPathNameByHandleW(file, path.data(), DWORD(path.size()), 0);
    path.resize(length < path.size() ? length : 0); return path;
}
static std::wstring anyLength(const std::wstring &path) { return starts(path, L"\\\\?\\") ? path : starts(path, L"\\\\") ? L"\\\\?\\UNC" + path.substr(1) : L"\\\\?\\" + path; }

ComPtr<IStream> fileFor(const std::wstring &address, const std::wstring &folder, std::wstring &type) {
    if (folder.empty() || !starts(address, DOCUMENT)) return nullptr;
    // %20 and the like, as UTF-8.
    std::string bytes = utf8(address.substr(wcslen(DOCUMENT), address.find_first_of(L"?#") == std::wstring::npos ? std::wstring::npos : address.find_first_of(L"?#") - wcslen(DOCUMENT))), plain;
    for (size_t i = 0; i < bytes.size(); i++) {
        if (bytes[i] == '%' && i + 2 < bytes.size() && isxdigit((unsigned char)bytes[i + 1]) && isxdigit((unsigned char)bytes[i + 2])) { plain += char(strtol(bytes.substr(i + 1, 2).c_str(), nullptr, 16)); i += 2; }
        else plain += bytes[i];
    }
    std::wstring name = wide(plain);
    for (wchar_t &c : name) if (c == L'/') c = L'\\'; else if (c < 32 || c == L':' || c == L'*' || c == L'?' || c == L'"' || c == L'<' || c == L'>' || c == L'|') return nullptr;
    if (name.empty() || name[0] == L'\\' || (L"\\" + name + L"\\").find(L"\\..\\") != std::wstring::npos) return nullptr;
    std::wstring root = anyLength(folder); while (!root.empty() && root.back() == L'\\') root.pop_back();
    HANDLE home = CreateFileW(root.size() == 6 ? (root + L"\\").c_str() : root.c_str(), 0, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, nullptr, OPEN_EXISTING, FILE_FLAG_BACKUP_SEMANTICS, nullptr);
    HANDLE file = CreateFileW((root + L"\\" + name).c_str(), GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, nullptr, OPEN_EXISTING, 0, nullptr);
    ComPtr<IStream> stream; LARGE_INTEGER size{};
    if (home != INVALID_HANDLE_VALUE && file != INVALID_HANDLE_VALUE && GetFileSizeEx(file, &size) && size.QuadPart < 1 << 29) {
        std::wstring inside = truth(home), really = truth(file); if (!inside.empty() && inside.back() != L'\\') inside += L'\\';
        // A link in the folder could lead anywhere.
        if (!inside.empty() && starts(really, inside)) {
            std::vector<BYTE> data(size_t(size.QuadPart) + 1); size_t have = 0; DWORD got = 0;
            while (have < size_t(size.QuadPart) && ReadFile(file, data.data() + have, DWORD(std::min<size_t>(size_t(size.QuadPart) - have, 1 << 24)), &got, nullptr) && got) have += got;
            stream.Attach(SHCreateMemStream(data.data(), UINT(have)));
        }
    }
    if (home != INVALID_HANDLE_VALUE) CloseHandle(home);
    if (file != INVALID_HANDLE_VALUE) CloseHandle(file);
    static const std::map<std::wstring, std::wstring> kinds = {{L"html", L"text/html"}, {L"htm", L"text/html"}, {L"xhtml", L"application/xhtml+xml"}, {L"xht", L"application/xhtml+xml"}, {L"xml", L"text/xml"}, {L"mht", L"multipart/related"}, {L"mhtml", L"multipart/related"}, {L"svg", L"image/svg+xml"}, {L"css", L"text/css"}, {L"js", L"text/javascript"}, {L"txt", L"text/plain"}, {L"json", L"application/json"},
        {L"png", L"image/png"}, {L"jpg", L"image/jpeg"}, {L"jpeg", L"image/jpeg"}, {L"gif", L"image/gif"}, {L"webp", L"image/webp"}, {L"avif", L"image/avif"}, {L"bmp", L"image/bmp"}, {L"ico", L"image/x-icon"}, {L"woff", L"font/woff"}, {L"woff2", L"font/woff2"}, {L"ttf", L"font/ttf"}, {L"otf", L"font/otf"},
        {L"mp4", L"video/mp4"}, {L"webm", L"video/webm"}, {L"mp3", L"audio/mpeg"}, {L"m4a", L"audio/mp4"}, {L"ogg", L"audio/ogg"}, {L"wav", L"audio/wav"}};
    std::wstring end = name.substr(name.rfind(L'.') == std::wstring::npos ? name.size() : name.rfind(L'.') + 1); CharLowerBuffW(end.data(), DWORD(end.size()));
    auto found = kinds.find(end); type = found == kinds.end() ? L"application/octet-stream" : found->second;
    return stream;
}

// MARK: JSON

bool Message::read(const std::string &line) {
    size_t i = 0; auto skip = [&] { while (i < line.size() && strchr(" \t\r\n", line[i])) i++; };
    auto sign = [&](std::string &out, unsigned code) {
        if (code < 0x80) out += char(code); else if (code < 0x800) { out += char(0xC0 | code >> 6); out += char(0x80 | (code & 63)); }
        else if (code < 0x10000) { out += char(0xE0 | code >> 12); out += char(0x80 | (code >> 6 & 63)); out += char(0x80 | (code & 63)); }
        else { out += char(0xF0 | code >> 18); out += char(0x80 | (code >> 12 & 63)); out += char(0x80 | (code >> 6 & 63)); out += char(0x80 | (code & 63)); }
    };
    auto words = [&](std::string &out) {
        if (line[i] != '"') return false;
        for (i++; i < line.size() && line[i] != '"'; i++) {
            if (line[i] != '\\') { out += line[i]; continue; }
            if (++i >= line.size()) return false;
            switch (line[i]) {
                case 'n': out += '\n'; break; case 't': out += '\t'; break; case 'r': out += '\r'; break; case 'b': out += '\b'; break; case 'f': out += '\f'; break;
                case 'u': {
                    if (i + 4 >= line.size()) return false;
                    unsigned code = unsigned(strtoul(line.substr(i + 1, 4).c_str(), nullptr, 16)); i += 4;
                    // Everything beyond the first 65536 signs, like 😀, comes in two halves.
                    if (code >= 0xD800 && code < 0xDC00 && i + 6 < line.size() && line[i + 1] == '\\' && line[i + 2] == 'u') { unsigned second = unsigned(strtoul(line.substr(i + 3, 4).c_str(), nullptr, 16)); if (second >= 0xDC00 && second < 0xE000) { code = 0x10000 + ((code - 0xD800) << 10) + (second - 0xDC00); i += 6; } }
                    sign(out, code); break;
                }
                default: out += line[i];
            }
        }
        return i++ < line.size();
    };
    skip(); if (i >= line.size() || line[i++] != '{') return false;
    for (;;) {
        skip(); if (i < line.size() && line[i] == '}') return true;
        std::string name, value; if (i >= line.size() || !words(name)) return false;
        skip(); if (i >= line.size() || line[i++] != ':') return false;
        skip(); if (i >= line.size()) return false;
        if (line[i] == '"') { if (!words(value)) return false; }
        else while (i < line.size() && line[i] != ',' && line[i] != '}') value += line[i++];
        parts[name] = value;
        skip(); if (i < line.size() && line[i] == ',') i++;
    }
}
Line &Line::operator()(const char *name, const std::string &value) {
    std::string out = "\"";
    for (char c : value) if (c == '"' || c == '\\') { out += '\\'; out += c; } else if ((unsigned char)c < 32) { char code[8]; wsprintfA(code, "\\u%04x", c); out += code; } else out += c;
    return raw(name, out + "\"");
}
Line &Line::operator()(const char *name, double value) { char text[64]; snprintf(text, sizeof text, "%.17g", std::isfinite(value) ? value : 0); return raw(name, text); }
void say(const Line &line) {
    std::string all = line.whole() + "\n"; DWORD done = 0; HANDLE out = GetStdHandle(STD_OUTPUT_HANDLE);
    for (size_t at = 0; at < all.size() && WriteFile(out, all.data() + at, DWORD(all.size() - at), &done, nullptr) && done; at += done) {}
}
