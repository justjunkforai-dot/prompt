// The media buttons of Windows: keyboard, headphones, the little window over the volume, the lock screen.
#include "common.h"
#include <shcore.h>
#include <windows.foundation.h>
#include <windows.media.h>
#include <windows.storage.streams.h>
#include <systemmediatransportcontrolsinterop.h>

using namespace ABI::Windows::Media;
using ABI::Windows::Foundation::ITypedEventHandler;
using ABI::Windows::Foundation::TimeSpan;
using ABI::Windows::Storage::Streams::IRandomAccessStream;
using ABI::Windows::Storage::Streams::IRandomAccessStreamReference;
using ABI::Windows::Storage::Streams::IRandomAccessStreamReferenceStatics;

static ComPtr<ISystemMediaTransportControls> controls;   // only on the thread of the hidden window
static ComPtr<ISystemMediaTransportControls2> more;

template <class Args, class Interface> using Handler = ITypedEventHandler<SystemMediaTransportControls *, Args *>;
template <class Args, class Interface, class F> static auto on(F work) { return listen<Handler<Args, Interface>, ISystemMediaTransportControls *, Interface *>(work); }

static bool ready() {
    static bool tried; if (tried) return !!controls; tried = true;
    auto from = factory<ISystemMediaTransportControlsInterop>(RuntimeClass_Windows_Media_SystemMediaTransportControls);
    if (!from || FAILED(from->GetForWindow(listener(), __uuidof(ISystemMediaTransportControls), (void **)controls.GetAddressOf())) || !controls) { controls.Reset(); return false; }
    EventRegistrationToken token;
    controls->add_ButtonPressed(on<SystemMediaTransportControlsButtonPressedEventArgs, ISystemMediaTransportControlsButtonPressedEventArgs>([](auto *, auto *e) {
        SystemMediaTransportControlsButton b; if (e && SUCCEEDED(e->get_Button(&b))) tell(MEDIA_BUTTON, {}, b);
    }).Get(), &token);
    if (SUCCEEDED(controls.As(&more))) {
        more->add_PlaybackPositionChangeRequested(on<PlaybackPositionChangeRequestedEventArgs, IPlaybackPositionChangeRequestedEventArgs>([](auto *, auto *e) {
            TimeSpan t; if (e && SUCCEEDED(e->get_RequestedPlaybackPosition(&t))) tell(MEDIA_SEEK, {}, t.Duration / 10000);
        }).Get(), &token);
        more->add_ShuffleEnabledChangeRequested(on<ShuffleEnabledChangeRequestedEventArgs, IShuffleEnabledChangeRequestedEventArgs>([](auto *, auto *e) {
            boolean yes; if (e && SUCCEEDED(e->get_RequestedShuffleEnabled(&yes))) tell(MEDIA_SHUFFLE, {}, yes);
        }).Get(), &token);
        more->add_AutoRepeatModeChangeRequested(on<AutoRepeatModeChangeRequestedEventArgs, IAutoRepeatModeChangeRequestedEventArgs>([](auto *, auto *e) {
            MediaPlaybackAutoRepeatMode m; if (e && SUCCEEDED(e->get_RequestedAutoRepeatMode(&m))) tell(MEDIA_REPEAT, {}, m);
        }).Get(), &token);
        more->add_PlaybackRateChangeRequested(on<PlaybackRateChangeRequestedEventArgs, IPlaybackRateChangeRequestedEventArgs>([](auto *, auto *e) {
            double r; if (e && SUCCEEDED(e->get_RequestedPlaybackRate(&r))) tell(MEDIA_SPEED, {}, (long long)(r * 1000));
        }).Get(), &token);
    }
    return true;
}

/// The song. "cover" is a finished picture file (JPEG, PNG) in memory.
CALL(void, mediaSong, jbyteArray title, jbyteArray artist, jbyteArray album, jbyteArray cover, jboolean previous, jboolean next) {
    const wstring t = wtext(env, title), a = wtext(env, artist), b = wtext(env, album); const string picture = text(env, cover);
    on_shell_later([=] {
        if (!ready()) return;
        controls->put_IsEnabled(true); controls->put_IsPlayEnabled(true); controls->put_IsPauseEnabled(true); controls->put_IsStopEnabled(true);
        controls->put_IsPreviousEnabled(previous); controls->put_IsNextEnabled(next);
        ComPtr<ISystemMediaTransportControlsDisplayUpdater> shown; if (FAILED(controls->get_DisplayUpdater(&shown))) return;
        shown->put_Type(MediaPlaybackType_Music);
        ComPtr<IMusicDisplayProperties> music; ComPtr<IMusicDisplayProperties2> album;
        if (SUCCEEDED(shown->get_MusicProperties(&music))) {
            music->put_Title(HText(t)); music->put_Artist(HText(a)); music->put_AlbumArtist(HText(a));
            if (SUCCEEDED(music.As(&album))) album->put_AlbumTitle(HText(b));
        }
        ComPtr<IStream> memory; ComPtr<IRandomAccessStream> stream; ComPtr<IRandomAccessStreamReference> reference;
        if (!picture.empty()) memory.Attach(SHCreateMemStream((const BYTE *)picture.data(), (UINT)picture.size()));
        if (memory && SUCCEEDED(CreateRandomAccessStreamOverStream(memory.Get(), BSOS_DEFAULT, __uuidof(IRandomAccessStream), (void **)stream.GetAddressOf())))
            if (auto from = factory<IRandomAccessStreamReferenceStatics>(RuntimeClass_Windows_Storage_Streams_RandomAccessStreamReference)) from->CreateFromStream(stream.Get(), &reference);
        shown->put_Thumbnail(reference.Get());
        shown->Update();
    });
}
/// How far it is, in milliseconds. "state" as Windows counts: 0 closed, 1 changing, 2 stopped, 3 playing, 4 paused. "repeat": 0 no, 1 this song, 2 all.
CALL(void, mediaState, jint state, jlong position, jlong duration, jdouble speed, jboolean shuffle, jint repeat) {
    on_shell_later([=] {
        if (!ready()) return;
        if (more) {
            auto time = [](jlong ms) { TimeSpan t; t.Duration = std::max<jlong>(ms, 0) * 10000; return t; };
            if (auto line = make<ISystemMediaTransportControlsTimelineProperties>(RuntimeClass_Windows_Media_SystemMediaTransportControlsTimelineProperties)) {
                line->put_StartTime(time(0)); line->put_MinSeekTime(time(0)); line->put_EndTime(time(duration)); line->put_MaxSeekTime(time(duration)); line->put_Position(time(std::min(position, duration)));
                more->UpdateTimelineProperties(line.Get());
            }
            more->put_PlaybackRate(speed); more->put_ShuffleEnabled(shuffle); more->put_AutoRepeatMode((MediaPlaybackAutoRepeatMode)repeat);
        }
        controls->put_PlaybackStatus((MediaPlaybackStatus)state);
    });
}
/// Nothing is playing any more: the buttons go away.
CALL(void, mediaGone) {
    on_shell_later([] {
        if (!controls) return;
        ComPtr<ISystemMediaTransportControlsDisplayUpdater> shown; if (SUCCEEDED(controls->get_DisplayUpdater(&shown))) { shown->ClearAll(); shown->Update(); }
        controls->put_PlaybackStatus(MediaPlaybackStatus_Closed); controls->put_IsEnabled(false);
    });
}
CALL(jboolean, hasMedia) { bool yes = false; on_shell([&] { yes = ready(); }); return yes; }
