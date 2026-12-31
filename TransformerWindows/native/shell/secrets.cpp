// Keeps the key of the private folder: locked with the account of the user, opened with a face, a finger or a PIN.
#include "common.h"
#include <wincrypt.h>
#include <windows.foundation.h>
#include <windows.security.credentials.ui.h>

using namespace ABI::Windows::Security::Credentials::UI;
using ABI::Windows::Foundation::IAsyncOperation;
// The toolchain doesn't describe this one.
MIDL_INTERFACE("39e050c3-4e74-441a-8dc0-b81104df949c") IVerifyOverWindow : public IInspectable { virtual HRESULT STDMETHODCALLTYPE RequestVerificationForWindowAsync(HWND window, HSTRING message, REFIID id, void **operation) = 0; };
__CRT_UUID_DECL(IVerifyOverWindow, 0x39e050c3, 0x4e74, 0x441a, 0x8d, 0xc0, 0xb8, 0x11, 0x04, 0xdf, 0x94, 0x9c)

/// Only the same user on the same PC gets it back. "extra" has to be the same both times.
static jbyteArray crypt(JNIEnv *env, jbyteArray what, jbyteArray extra, bool lock) {
    string in = text(env, what), more = text(env, extra); DATA_BLOB from{(DWORD)in.size(), (BYTE *)in.data()}, salt{(DWORD)more.size(), (BYTE *)more.data()}, out{};
    const BOOL done = lock ? CryptProtectData(&from, nullptr, &salt, nullptr, nullptr, CRYPTPROTECT_UI_FORBIDDEN, &out) : CryptUnprotectData(&from, nullptr, &salt, nullptr, nullptr, CRYPTPROTECT_UI_FORBIDDEN, &out);
    SecureZeroMemory(in.data(), in.size()); if (!done) return nullptr;
    jbyteArray answer = bytes(env, out.pbData, out.cbData); SecureZeroMemory(out.pbData, out.cbData); LocalFree(out.pbData); return answer;
}
CALL(jbyteArray, protect, jbyteArray what, jbyteArray extra) { return crypt(env, what, extra, true); }
CALL(jbyteArray, unprotect, jbyteArray what, jbyteArray extra) { return crypt(env, what, extra, false); }

/// 0 ready, 1 this PC can't, 2 not set up, 3 forbidden by whoever looks after this PC, 4 busy, -1 unknown.
CALL(jint, helloState) {
    Com com; auto from = factory<IUserConsentVerifierStatics>(L"Windows.Security.Credentials.UI.UserConsentVerifier"); ComPtr<IAsyncOperation<UserConsentVerifierAvailability>> work; UserConsentVerifierAvailability answer;
    return from && SUCCEEDED(from->CheckAvailabilityAsync(&work)) && wait(work.Get(), 10000) && SUCCEEDED(work->GetResults(&answer)) ? answer : -1;
}
/// 0 it's really the user, 1 to 4 as above, 5 tried too often, 6 changed their mind, -1 it didn't work. Takes as long as the user does.
CALL(jint, hello, jlong window, jbyteArray why) {
    Com com; const HText words(wtext(env, why)); ComPtr<IAsyncOperation<UserConsentVerificationResult>> work; UserConsentVerificationResult answer;
    auto from = factory<IVerifyOverWindow>(L"Windows.Security.Credentials.UI.UserConsentVerifier"); if (!from) return -1;
    HRESULT asked = E_FAIL; HWND h = (HWND)window;
    if (!on_window(h, [&] { asked = from->RequestVerificationForWindowAsync(h, words, __uuidof(IAsyncOperation<UserConsentVerificationResult>), (void **)work.GetAddressOf()); }) || FAILED(asked)) return -1;
    return wait(work.Get(), 300000) && SUCCEEDED(work->GetResults(&answer)) ? answer : -1;
}
