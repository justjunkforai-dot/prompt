// The volume of the PC, what it plays through, and the motors of game controllers.
#include <initguid.h> // the names of what one can ask a device
#include "common.h"
#include <mmdeviceapi.h>
#include <endpointvolume.h>
#include <functiondiscoverykeys_devpkey.h>
#include <xinput.h>
#include <setupapi.h>
#include <hidsdi.h>

// MARK: Volume

static ComPtr<IMMDeviceEnumerator> devices;          // only on the thread of the hidden window
static ComPtr<IAudioEndpointVolume> volume;
static void take_default();

template <class I> struct Notified : I {
    std::atomic<ULONG> count{1};
    virtual ~Notified() = default;
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID id, void **out) override { if (id == IID_IUnknown || id == __uuidof(I)) { *out = this; AddRef(); return S_OK; } *out = nullptr; return E_NOINTERFACE; }
    ULONG STDMETHODCALLTYPE AddRef() override { return ++count; }
    ULONG STDMETHODCALLTYPE Release() override { ULONG n = --count; if (!n) delete this; return n; }
};
struct Louder final : Notified<IAudioEndpointVolumeCallback> { HRESULT STDMETHODCALLTYPE OnNotify(AUDIO_VOLUME_NOTIFICATION_DATA *d) override { if (d) tell(VOLUME, {}, llround(d->fMasterVolume * 10000), d->bMuted); return S_OK; } };
struct Plugged final : Notified<IMMNotificationClient> {
    static HRESULT changed() { on_shell_later([] { take_default(); tell(DEVICES); }); return S_OK; }
    HRESULT STDMETHODCALLTYPE OnDeviceStateChanged(LPCWSTR, DWORD) override { return changed(); }
    HRESULT STDMETHODCALLTYPE OnDeviceAdded(LPCWSTR) override { return changed(); }
    HRESULT STDMETHODCALLTYPE OnDeviceRemoved(LPCWSTR) override { return changed(); }
    HRESULT STDMETHODCALLTYPE OnDefaultDeviceChanged(EDataFlow flow, ERole role, LPCWSTR) override { return flow == eRender && role == eMultimedia ? changed() : S_OK; }
    HRESULT STDMETHODCALLTYPE OnPropertyValueChanged(LPCWSTR, const PROPERTYKEY) override { return S_OK; }
};
static void take_default() {
    static ComPtr<IAudioEndpointVolumeCallback> ear = [] { ComPtr<IAudioEndpointVolumeCallback> e; e.Attach(new Louder); return e; }();
    if (volume) volume->UnregisterControlChangeNotify(ear.Get());
    volume.Reset(); ComPtr<IMMDevice> device;
    if (devices && SUCCEEDED(devices->GetDefaultAudioEndpoint(eRender, eMultimedia, &device)) && SUCCEEDED(device->Activate(__uuidof(IAudioEndpointVolume), CLSCTX_INPROC_SERVER, nullptr, (void **)volume.GetAddressOf()))) volume->RegisterControlChangeNotify(ear.Get());
}
static bool sound() {
    static bool tried; if (tried) return !!devices; tried = true;
    if (FAILED(CoCreateInstance(__uuidof(MMDeviceEnumerator), nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&devices)))) return false;
    ComPtr<IMMNotificationClient> ear; ear.Attach(new Plugged); devices->RegisterEndpointNotificationCallback(ear.Get()); // it stays as long as the app
    take_default(); return true;
}
/// From 0 to 1, as the slider of Windows shows it; negative: nothing to hear with. Muted adds 2.
CALL(jdouble, volume) { double out = -1; on_shell([&] { float v; BOOL quiet = FALSE; if (sound() && volume && SUCCEEDED(volume->GetMasterVolumeLevelScalar(&v))) { volume->GetMute(&quiet); out = v + (quiet ? 2 : 0); } }); return out; }
CALL(void, setVolume, jdouble to) { on_shell_later([=] { if (sound() && volume) { volume->SetMasterVolumeLevelScalar((float)std::clamp(to, 0.0, 1.0), nullptr); if (to > 0) volume->SetMute(FALSE, nullptr); } }); }
CALL(void, mute, jboolean on) { on_shell_later([=] { if (sound() && volume) volume->SetMute(on, nullptr); }); }
/// Id, name, what it is (Windows' number: 1 loudspeakers, 3 headphones, 5 headset, 8 digital, 9 HDMI…), 1 for the one in use.
CALL(jobjectArray, outputs) {
    vector<string> out;
    on_shell([&] {
        ComPtr<IMMDeviceCollection> all; ComPtr<IMMDevice> device; Memory now; UINT n = 0; if (!sound()) return;
        if (SUCCEEDED(devices->GetDefaultAudioEndpoint(eRender, eMultimedia, &device))) device->GetId((LPWSTR *)&now.p);
        if (FAILED(devices->EnumAudioEndpoints(eRender, DEVICE_STATE_ACTIVE, &all))) return; all->GetCount(&n);
        for (UINT i = 0; i < n; i++) {
            ComPtr<IPropertyStore> facts; Memory id; PROPVARIANT name, kind; PropVariantInit(&name); PropVariantInit(&kind);
            if (FAILED(all->Item(i, device.ReleaseAndGetAddressOf())) || FAILED(device->GetId((LPWSTR *)&id.p)) || FAILED(device->OpenPropertyStore(STGM_READ, &facts))) continue;
            facts->GetValue(PKEY_Device_FriendlyName, &name); facts->GetValue(PKEY_AudioEndpoint_FormFactor, &kind);
            out.push_back(row({narrow((wchar_t *)id.p), name.vt == VT_LPWSTR ? narrow(name.pwszVal) : "", std::to_string(kind.vt == VT_UI4 ? kind.ulVal : 10), now.p && !wcscmp((wchar_t *)now.p, (wchar_t *)id.p) ? "1" : "0"}));
            PropVariantClear(&name); PropVariantClear(&kind);
        }
    });
    return list(env, out);
}

// MARK: Motors

static DWORD checksum(const BYTE *data, size_t size) { // as PlayStation's controllers want it without a cable; it starts with a byte that isn't sent
    DWORD c = 0xFFFFFFFF; auto add = [&](BYTE b) { c ^= b; for (int i = 0; i < 8; i++) c = c >> 1 ^ (c & 1 ? 0xEDB88320 : 0); };
    add(0xA2); for (size_t i = 0; i < size; i++) add(data[i]); return ~c;
}
struct Pad { HANDLE file; int kind; USHORT size; BYTE turn = 0; }; // kind: 4 DualShock 4, 5 DualSense, +10 without a cable
static vector<Pad> playstation() {
    vector<Pad> out; GUID hid; HidD_GetHidGuid(&hid);
    HDEVINFO all = SetupDiGetClassDevsW(&hid, nullptr, nullptr, DIGCF_PRESENT | DIGCF_DEVICEINTERFACE); if (all == INVALID_HANDLE_VALUE) return out;
    SP_DEVICE_INTERFACE_DATA one{sizeof one};
    for (DWORD i = 0; SetupDiEnumDeviceInterfaces(all, nullptr, &hid, i, &one); i++) {
        DWORD size = 0; SetupDiGetDeviceInterfaceDetailW(all, &one, nullptr, 0, &size, nullptr); if (!size) continue;
        vector<BYTE> room(size); auto detail = (SP_DEVICE_INTERFACE_DETAIL_DATA_W *)room.data(); detail->cbSize = sizeof *detail;
        if (!SetupDiGetDeviceInterfaceDetailW(all, &one, detail, size, nullptr, nullptr)) continue;
        // The path names the maker, so other devices needn't be opened at all.
        wstring path = detail->DevicePath; CharLowerW(path.data()); if (path.find(L"054c") == wstring::npos) continue;
        HANDLE file = CreateFileW(detail->DevicePath, GENERIC_READ | GENERIC_WRITE, FILE_SHARE_READ | FILE_SHARE_WRITE, nullptr, OPEN_EXISTING, 0, nullptr); if (file == INVALID_HANDLE_VALUE) continue;
        HIDD_ATTRIBUTES who{sizeof who}; PHIDP_PREPARSED_DATA parsed; HIDP_CAPS caps{}; int kind = 0;
        if (HidD_GetAttributes(file, &who) && who.VendorID == 0x054C) kind = who.ProductID == 0x05C4 || who.ProductID == 0x09CC || who.ProductID == 0x0BA0 ? 4 : who.ProductID == 0x0CE6 || who.ProductID == 0x0DF2 ? 5 : 0;
        if (kind && HidD_GetPreparsedData(file, &parsed)) { HidP_GetCaps(parsed, &caps); HidD_FreePreparsedData(parsed); }
        if (!kind || caps.Usage != 5 || caps.UsagePage != 1 || caps.OutputReportByteLength < 32) { CloseHandle(file); continue; }
        out.push_back({file, kind + (caps.OutputReportByteLength > 100 ? 10 : 0), caps.OutputReportByteLength});
    }
    SetupDiDestroyDeviceInfoList(all); return out;
}
static bool feel(Pad &pad, BYTE low, BYTE high) {
    vector<BYTE> r(std::max<size_t>(pad.size, 78)); size_t checked = 0;
    switch (pad.kind) {
    case 4: r[0] = 0x05; r[1] = 0x01; r[4] = high; r[5] = low; break;
    case 5: r[0] = 0x02; r[1] = 0x03; r[3] = high; r[4] = low; break;
    case 14: r[0] = 0x11; r[1] = 0xC0; r[3] = 0x01; r[6] = high; r[7] = low; checked = 74; break;
    case 15: r[0] = 0x31; r[1] = (BYTE)(pad.turn++ << 4); r[2] = 0x10; r[3] = 0x03; r[5] = high; r[6] = low; checked = 74; break;
    }
    if (checked) { DWORD c = checksum(r.data(), checked); memcpy(&r[checked], &c, 4); }
    DWORD n; return WriteFile(pad.file, r.data(), pad.size, &n, nullptr);
}

static std::atomic<int> wanted{0}, pads{0}; static std::atomic<ULONGLONG> asked{0}; static HANDLE wake;
static DWORD WINAPI motors(void *) {
    using Set = DWORD(WINAPI *)(DWORD, XINPUT_VIBRATION *); using Get = DWORD(WINAPI *)(DWORD, XINPUT_STATE *);
    HMODULE x = LoadLibraryExW(L"xinput1_4.dll", nullptr, LOAD_LIBRARY_SEARCH_SYSTEM32); auto set = x ? (Set)GetProcAddress(x, "XInputSetState") : nullptr; auto get = x ? (Get)GetProcAddress(x, "XInputGetState") : nullptr;
    vector<Pad> sony; bool there[4]{}; int now = 0; ULONGLONG looked = 0;
    for (;;) {
        WaitForSingleObject(wake, now ? 100 : INFINITE);
        const ULONGLONG time = GetTickCount64(); int want = wanted; if (time - asked > 400) want = 0; // whoever stops asking wants it quiet
        if (time - looked > 3000 || !looked) { // looking for controllers takes long, so not every time
            looked = time; int n = 0; XINPUT_STATE s; for (int i = 0; i < 4; i++) n += there[i] = get && get(i, &s) == ERROR_SUCCESS;
            for (auto &p : sony) CloseHandle(p.file); sony = playstation(); pads = n + (int)sony.size();
        }
        if (want == now && !want) continue;
        now = want; const BYTE low = (BYTE)(want >> 8), high = (BYTE)want; XINPUT_VIBRATION v{(WORD)(low * 257), (WORD)(high * 257)};
        for (int i = 0; i < 4; i++) if (there[i] && set) there[i] = set(i, &v) == ERROR_SUCCESS;
        for (auto &p : sony) feel(p, low, high);
        Sleep(12); // more often than eighty times a second is felt by nobody
    }
}
/// Both from 0 to 1: the heavy motor and the light one. Stops by itself when nobody calls any more. Returns how many controllers there are.
CALL(jint, rumble, jdouble low, jdouble high) {
    static std::once_flag once; std::call_once(once, [] { wake = CreateEventW(nullptr, FALSE, FALSE, nullptr); CloseHandle(CreateThread(nullptr, 1 << 18, motors, nullptr, 0, nullptr)); });
    wanted = (int)lround(std::clamp(low, 0.0, 1.0) * 255) << 8 | (int)lround(std::clamp(high, 0.0, 1.0) * 255); asked = GetTickCount64(); SetEvent(wake); return pads;
}
