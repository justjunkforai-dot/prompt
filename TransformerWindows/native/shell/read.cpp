// The PC reads aloud, reads what's written in a picture, and scans paper.
#include "common.h"
#include <elscore.h>
#include <elssrvc.h>
#include <robuffer.h>
#include <sapi.h>
#include <shcore.h>
#include <wia_lh.h>
#include <wiadef.h>
#include <windows.foundation.h>
#include <windows.globalization.h>
#include <windows.graphics.imaging.h>
#include <windows.media.speechsynthesis.h>
#include <windows.storage.streams.h>

using namespace ABI::Windows::Media::SpeechSynthesis;
using namespace ABI::Windows::Graphics::Imaging;
using ABI::Windows::Foundation::IAsyncOperation;
using ABI::Windows::Foundation::Rect;
using ABI::Windows::Foundation::Collections::IVectorView;
using ABI::Windows::Globalization::ILanguage;
using ABI::Windows::Globalization::ILanguageFactory;
using ABI::Windows::Storage::Streams::IBuffer;
using ABI::Windows::Storage::Streams::IBufferFactory;

// MARK: Reading aloud

/// Which language a text is in: "de", "en"… Nothing when Windows isn't sure.
CALL(jbyteArray, languageOf, jbyteArray words) {
    // Loaded when needed; a Windows without it still starts the app.
    static HMODULE m = LoadLibraryExW(L"elscore.dll", nullptr, LOAD_LIBRARY_SEARCH_SYSTEM32); if (!m) return nullptr;
    auto get = (decltype(&MappingGetServices))GetProcAddress(m, "MappingGetServices"); auto recognize = (decltype(&MappingRecognizeText))GetProcAddress(m, "MappingRecognizeText");
    auto free_bag = (decltype(&MappingFreePropertyBag))GetProcAddress(m, "MappingFreePropertyBag"); auto free_services = (decltype(&MappingFreeServices))GetProcAddress(m, "MappingFreeServices");
    if (!get || !recognize || !free_bag || !free_services) return nullptr;
    Com com; const wstring t = wtext(env, words); GUID which = ELS_GUID_LANGUAGE_DETECTION; MAPPING_ENUM_OPTIONS ask{}; ask.Size = sizeof ask; ask.pGuid = &which; MAPPING_SERVICE_INFO *services = nullptr; DWORD n = 0; wstring out;
    if (FAILED(get(&ask, &services, &n)) || !n) return nullptr;
    MAPPING_PROPERTY_BAG bag{}; bag.Size = sizeof bag;
    if (SUCCEEDED(recognize(services, t.c_str(), (DWORD)t.size(), 0, nullptr, &bag))) { if (bag.dwRangesCount && bag.prgResultRanges[0].pData && bag.prgResultRanges[0].dwDataSize > 2) out = (const wchar_t *)bag.prgResultRanges[0].pData; free_bag(&bag); } // the best guess comes first
    free_services(services);
    return out.empty() ? nullptr : bytes(env, out);
}

template <class I> static vector<ComPtr<I>> all_of(IUnknown *view) { // every "view" has the same functions in the same order
    vector<ComPtr<I>> out; auto v = (IVectorView<I *> *)view; unsigned n = 0; if (!v) return out;
    v->get_Size(&n); for (unsigned i = 0; i < n; i++) { ComPtr<I> one; if (SUCCEEDED(v->GetAt(i, &one)) && one) out.push_back(one); } return out;
}
static vector<ComPtr<IVoiceInformation>> voices() {
    ComPtr<IVectorView<VoiceInformation *>> view; auto from = factory<IInstalledVoicesStatic>(L"Windows.Media.SpeechSynthesis.SpeechSynthesizer"); if (!from || FAILED(from->get_AllVoices(&view))) return {};
    vector<ComPtr<IVoiceInformation>> out; unsigned n = 0; view->get_Size(&n); for (unsigned i = 0; i < n; i++) { ComPtr<IVoiceInformation> one; if (SUCCEEDED(view->GetAt(i, &one)) && one) out.push_back(one); } return out;
}
/// Id, name, language (de-DE), 0 a man's or 1 a woman's.
CALL(jobjectArray, voices) {
    Com com; vector<string> out;
    for (auto &v : voices()) { HText id, name, language; VoiceGender g = VoiceGender_Female; v->get_Id(&id); v->get_DisplayName(&name); v->get_Language(&language); v->get_Gender(&g); out.push_back(row({narrow(id.str()), narrow(name.str()), narrow(language.str()), std::to_string(g)})); }
    return list(env, out);
}
static bool write(IStream *from, const wstring &path) {
    HANDLE file = CreateFileW(long_path(path).c_str(), GENERIC_WRITE, 0, nullptr, CREATE_ALWAYS, 0, nullptr); if (file == INVALID_HANDLE_VALUE) return false;
    vector<BYTE> room(1 << 16); ULONG n = 0; DWORD done; bool fine = true; ULONGLONG whole = 0;
    while (fine && SUCCEEDED(from->Read(room.data(), (ULONG)room.size(), &n)) && n) { fine = WriteFile(file, room.data(), n, &done, nullptr) && done == n; whole += n; }
    CloseHandle(file); return fine && whole > 44;
}
static bool speak_new(const wstring &words, const wstring &language, const wstring &voice, double speed, const wstring &path) {
    auto speaker = make<ISpeechSynthesizer>(L"Windows.Media.SpeechSynthesis.SpeechSynthesizer"); if (!speaker) return false;
    // The voice that was asked for, or one for this very country, or one that speaks the language at all.
    ComPtr<IVoiceInformation> best; int points = 0; const wstring plain = language.substr(0, language.find(L'-'));
    for (auto &v : voices()) { HText id, l; v->get_Id(&id); v->get_Language(&l); const wstring has = l.str(); int p = !voice.empty() && id.str() == voice ? 3 : language.empty() ? 0 : !_wcsicmp(has.c_str(), language.c_str()) ? 2 : !_wcsicmp(has.substr(0, has.find(L'-')).c_str(), plain.c_str()) ? 1 : 0; if (p > points) { points = p; best = v; } }
    if (best) speaker->put_Voice(best.Get());
    ComPtr<ISpeechSynthesizer2> two; ComPtr<ISpeechSynthesizerOptions> options; ComPtr<ISpeechSynthesizerOptions2> more;
    if (speed != 1 && SUCCEEDED(speaker.As(&two)) && SUCCEEDED(two->get_Options(&options)) && SUCCEEDED(options.As(&more))) more->put_SpeakingRate(std::clamp(speed, 0.5, 6.0));
    ComPtr<IAsyncOperation<SpeechSynthesisStream *>> work; ComPtr<ISpeechSynthesisStream> sound; ComPtr<IStream> stream;
    return SUCCEEDED(speaker->SynthesizeTextToStreamAsync(HText(words), &work)) && wait(work.Get(), 180000) && SUCCEEDED(work->GetResults(&sound)) && sound && SUCCEEDED(CreateStreamOverRandomAccessStream(sound.Get(), IID_PPV_ARGS(&stream))) && write(stream.Get(), path);
}
static bool speak_old(const wstring &words, const wstring &language, const wstring &path) {
    ComPtr<ISpVoice> speaker; ComPtr<ISpStream> file; WAVEFORMATEX kind{WAVE_FORMAT_PCM, 1, 22050, 44100, 2, 16, 0}; static const GUID wave = {0xC31ADBAE, 0x527F, 0x4FF5, {0xA2, 0x30, 0xF6, 0x2B, 0xB6, 0x1F, 0xF7, 0x0C}};
    if (FAILED(CoCreateInstance(CLSID_SpVoice, nullptr, CLSCTX_ALL, IID_PPV_ARGS(&speaker))) || FAILED(CoCreateInstance(CLSID_SpStream, nullptr, CLSCTX_ALL, IID_PPV_ARGS(&file)))) return false;
    ComPtr<ISpObjectTokenCategory> kinds; ComPtr<IEnumSpObjectTokens> found; ComPtr<ISpObjectToken> token; wchar_t want[40];
    if (LCID id = LocaleNameToLCID(language.c_str(), LOCALE_ALLOW_NEUTRAL_NAMES); id && SUCCEEDED(CoCreateInstance(CLSID_SpObjectTokenCategory, nullptr, CLSCTX_ALL, IID_PPV_ARGS(&kinds))) && SUCCEEDED(kinds->SetId(SPCAT_VOICES, FALSE))) {
        swprintf(want, 40, L"Language=%lX", PRIMARYLANGID(LANGIDFROMLCID(id)) == LANGIDFROMLCID(id) ? MAKELANGID(PRIMARYLANGID(id), SUBLANG_DEFAULT) : LANGIDFROMLCID(id));
        if (SUCCEEDED(kinds->EnumTokens(want, nullptr, &found)) && found && found->Next(1, &token, nullptr) == S_OK) speaker->SetVoice(token.Get());
    }
    bool done = SUCCEEDED(file->BindToFile(path.c_str(), SPFM_CREATE_ALWAYS, &wave, &kind, 0)) && SUCCEEDED(speaker->SetOutput(file.Get(), TRUE)) && SUCCEEDED(speaker->Speak(words.c_str(), SPF_IS_NOT_XML, nullptr));
    file->Close(); return done;
}
/// Into a WAV file. Takes a while.
CALL(jboolean, speak, jbyteArray words, jbyteArray language, jbyteArray voice, jdouble speed, jbyteArray path) {
    Com com; const wstring w = wtext(env, words), l = wtext(env, language), p = wtext(env, path);
    return speak_new(w, l, wtext(env, voice), speed, p) || speak_old(w, l, p);
}

// MARK: Reading pictures. The toolchain knows nothing of this part of Windows.

MIDL_INTERFACE("3c2a477a-5cd9-3525-ba2a-23d1e0a68a1d") IOcrWord : public IInspectable { virtual HRESULT STDMETHODCALLTYPE get_BoundingRect(Rect *) = 0; virtual HRESULT STDMETHODCALLTYPE get_Text(HSTRING *) = 0; };
MIDL_INTERFACE("0043a16f-e31f-3a24-899c-d444bd088124") IOcrLine : public IInspectable { virtual HRESULT STDMETHODCALLTYPE get_Words(IUnknown **) = 0; virtual HRESULT STDMETHODCALLTYPE get_Text(HSTRING *) = 0; };
MIDL_INTERFACE("9bd235b2-175b-3d6a-92e2-388c206e2f63") IOcrResult : public IInspectable { virtual HRESULT STDMETHODCALLTYPE get_Lines(IUnknown **) = 0; virtual HRESULT STDMETHODCALLTYPE get_TextAngle(IInspectable **) = 0; virtual HRESULT STDMETHODCALLTYPE get_Text(HSTRING *) = 0; };
MIDL_INTERFACE("5a14bc41-5b76-3140-b680-8825562683ac") IOcrEngine : public IInspectable { virtual HRESULT STDMETHODCALLTYPE RecognizeAsync(ISoftwareBitmap *, IInspectable **) = 0; virtual HRESULT STDMETHODCALLTYPE get_RecognizerLanguage(ILanguage **) = 0; };
MIDL_INTERFACE("5bffa85a-3384-3540-9940-699120d428a8") IOcrEngineStatics : public IInspectable {
    virtual HRESULT STDMETHODCALLTYPE get_MaxImageDimension(UINT32 *) = 0; virtual HRESULT STDMETHODCALLTYPE get_AvailableRecognizerLanguages(IUnknown **) = 0; virtual HRESULT STDMETHODCALLTYPE IsLanguageSupported(ILanguage *, boolean *) = 0;
    virtual HRESULT STDMETHODCALLTYPE TryCreateFromLanguage(ILanguage *, IOcrEngine **) = 0; virtual HRESULT STDMETHODCALLTYPE TryCreateFromUserProfileLanguages(IOcrEngine **) = 0;
};
__CRT_UUID_DECL(IOcrEngineStatics, 0x5bffa85a, 0x3384, 0x3540, 0x99, 0x40, 0x69, 0x91, 0x20, 0xd4, 0x28, 0xa8)
/// What every "do this and tell me later" looks like from outside.
struct Later : public IInspectable { virtual HRESULT STDMETHODCALLTYPE put_Completed(IUnknown *) = 0; virtual HRESULT STDMETHODCALLTYPE get_Completed(IUnknown **) = 0; virtual HRESULT STDMETHODCALLTYPE GetResults(IUnknown **) = 0; };
static ComPtr<IOcrEngineStatics> reader() { return factory<IOcrEngineStatics>(L"Windows.Media.Ocr.OcrEngine"); }

/// The languages Windows can read here (de-DE), the first row is the longest side of a picture in dots.
CALL(jobjectArray, readingLanguages) {
    Com com; vector<string> out; auto from = reader(); UINT32 most = 0; ComPtr<IUnknown> view; if (!from) return list(env, out);
    from->get_MaxImageDimension(&most); out.push_back(std::to_string(most));
    if (SUCCEEDED(from->get_AvailableRecognizerLanguages(&view))) for (auto &l : all_of<ILanguage>(view.Get())) { HText tag, name; l->get_LanguageTag(&tag); l->get_NativeName(&name); out.push_back(row({narrow(tag.str()), narrow(name.str())})); }
    return list(env, out);
}
/// Every word: number of its line, left, top, width, height, the word. The first row says by how many degrees the text is turned. Null: this PC can't.
CALL(jobjectArray, readPicture, jintArray dots, jint width, jbyteArray language) {
    Com com; const wstring wish = wtext(env, language); auto from = reader(); ComPtr<IOcrEngine> engine; if (!from || width <= 0) return nullptr;
    const jsize size = env->GetArrayLength(dots); const int height = size / width; if (height <= 0) return nullptr;
    if (!wish.empty()) if (auto maker = factory<ILanguageFactory>(L"Windows.Globalization.Language")) { ComPtr<ILanguage> l; if (SUCCEEDED(maker->CreateLanguage(HText(wish), &l))) from->TryCreateFromLanguage(l.Get(), &engine); }
    if (!engine && FAILED(from->TryCreateFromUserProfileLanguages(&engine))) return nullptr;
    if (!engine) { ComPtr<IUnknown> view; from->get_AvailableRecognizerLanguages(&view); for (auto &l : all_of<ILanguage>(view.Get())) if (SUCCEEDED(from->TryCreateFromLanguage(l.Get(), &engine)) && engine) break; }
    auto rooms = factory<IBufferFactory>(L"Windows.Storage.Streams.Buffer"); auto pictures = factory<ISoftwareBitmapStatics>(L"Windows.Graphics.Imaging.SoftwareBitmap"); if (!engine || !rooms || !pictures) return nullptr;
    ComPtr<IBuffer> room; ComPtr<Windows::Storage::Streams::IBufferByteAccess> door; BYTE *to = nullptr; const UINT32 length = (UINT32)width * height * 4;
    if (FAILED(rooms->Create(length, &room)) || FAILED(room.As(&door)) || FAILED(door->Buffer(&to))) return nullptr;
    env->GetIntArrayRegion(dots, 0, width * height, (jint *)to); room->put_Length(length);
    ComPtr<ISoftwareBitmap> picture; ComPtr<IInspectable> work; ComPtr<IUnknown> any, lines; ComPtr<IOcrResult> result; vector<string> out;
    if (FAILED(pictures->CreateCopyFromBuffer(room.Get(), BitmapPixelFormat_Bgra8, width, height, &picture)) || FAILED(engine->RecognizeAsync(picture.Get(), &work)) || !wait(work.Get(), 120000) || FAILED(((Later *)work.Get())->GetResults(&any)) || !any) return nullptr;
    auto found = (IOcrResult *)any.Get(); double angle = 0; ComPtr<IInspectable> turned; if (SUCCEEDED(found->get_TextAngle(&turned)) && turned) ((ABI::Windows::Foundation::IReference<double> *)turned.Get())->get_Value(&angle);
    out.push_back(std::to_string(angle)); int number = 0;
    if (SUCCEEDED(found->get_Lines(&lines))) for (auto &line : all_of<IOcrLine>(lines.Get())) {
        ComPtr<IUnknown> words; if (SUCCEEDED(line->get_Words(&words))) for (auto &word : all_of<IOcrWord>(words.Get())) {
            Rect r{}; HText t; word->get_BoundingRect(&r); word->get_Text(&t);
            out.push_back(row({std::to_string(number), std::to_string(lroundf(r.X)), std::to_string(lroundf(r.Y)), std::to_string(lroundf(r.Width)), std::to_string(lroundf(r.Height)), narrow(t.str())}));
        }
        number++;
    }
    return list(env, out);
}

// MARK: Paper

static const GUID SCANNERS = {0xb6c292bc, 0x7c88, 0x41ee, {0x8b, 0x54, 0x8e, 0xc9, 0x26, 0x17, 0xe5, 0x99}};
/// Whether a scanner (or a camera on a cable) is there. The first time may take seconds: Windows starts a service for it.
CALL(jboolean, canScan) {
    Com com; ComPtr<IWiaDevMgr2> manager; ComPtr<IEnumWIA_DEV_INFO> all; ULONG n = 0;
    return SUCCEEDED(CoCreateInstance(SCANNERS, nullptr, CLSCTX_LOCAL_SERVER, IID_PPV_ARGS(&manager))) && SUCCEEDED(manager->EnumDeviceInfo(WIA_DEVINFO_ENUM_LOCAL, &all)) && all && SUCCEEDED(all->GetCount(&n)) && n;
}
/// Windows' own window for scanning. The pages land in the folder.
CALL(jobjectArray, scan, jlong owner, jbyteArray folder) {
    const wstring where = wtext(env, folder); vector<string> out;
    on_shell([&] {
        ComPtr<IWiaDevMgr2> manager; ComPtr<IWiaItem2> device; BSTR *files = nullptr; LONG n = 0;
        if (FAILED(CoCreateInstance(SCANNERS, nullptr, CLSCTX_LOCAL_SERVER, IID_PPV_ARGS(&manager)))) return;
        BSTR to = SysAllocString(where.c_str()), name = SysAllocString(L"Scan");
        if (manager->GetImageDlg(0, nullptr, (HWND)owner, to, name, &n, &files, &device) == S_OK) for (LONG i = 0; i < n; i++) { out.push_back(narrow(files[i])); SysFreeString(files[i]); }
        CoTaskMemFree(files); SysFreeString(to); SysFreeString(name);
    });
    return list(env, out);
}
