# Transformer

An iPhone app that streams music, and downloads, opens, unpacks and converts files. It opens with Music; everything else is in the Files tab. Everything happens on the phone: no account, no uploads, no ads.

## Install it on your iPhone

You need the `Transformer.ipa` file and a computer (Windows or Mac) once.

1. **Get the file.** On GitHub open **Actions**, choose the latest green *Transformer iOS app* run, and download **Transformer-ipa-xcode-27** at the bottom (the other **Transformer-ipa** files are the same app, built with older tools). Unzip it to get `Transformer.ipa`.
2. **Install [Sideloadly](https://sideloadly.io)** on the computer and connect the iPhone with a cable. On Windows, also install iTunes from Apple's website (not the Microsoft Store version).
3. **Drag `Transformer.ipa` into Sideloadly**, enter your Apple ID and press **Start**.
4. On the iPhone: **Settings → General → VPN & Device Management**, tap your Apple ID, **Trust**.
5. **Settings → Privacy & Security → Developer Mode**: turn it on and restart when asked.

The widgets are a small second app inside the first, so they take one more of the ten App IDs a free Apple ID gets per week. In Sideloadly leave *Remove app extensions* off. If the installation stops because of them, use **Transformer-without-widgets** from the same page.

With a free Apple ID, Apple makes the app expire after **7 days**. Your files stay; repeat step 3, or let Sideloadly refresh it automatically over Wi-Fi. A paid Apple Developer account ($99 a year) makes that a year.

Have a Mac? Run `scripts/build-deps.sh iphoneos`, then `xcodegen` (`brew install xcodegen`), open `Transformer.xcodeproj`, choose your team and press Run.

## What it handles

| Kind | Opens | Converts to |
|---|---|---|
| Archives and disk images | zip, 7z, rar, tar, gz, bz2, xz, zst, lz, iso, dmg, img, wim, vhd, vmdk, qcow2, cab, msi, exe, deb, rpm, pkg, apk, ipa, jar, cbz, cbr, arj, lzh, chm, squashfs… including passwords and multi-part files | 24 archive formats, with passwords for zip and 7z |
| Pictures | jpg, png, heic, webp, avif, gif, tiff, svg, psd, ico, camera raw, jp2, tga, exr, hdr, jxl… | 30+ picture formats, PDF, Word, PowerPoint, text (reads the words in the picture), video |
| Video | mp4, mov, mkv, webm, avi, wmv, flv, mpg, vob, ts, 3gp, rm… | 24 video formats, GIF, WebP, any audio format, still pictures |
| Audio | mp3, m4a, wav, flac, ogg, opus, wma, ac3, dts, ape, amr… | 29 audio formats, video with a sound wave |
| Documents | docx, doc, pdf, rtf, odt, html, md, epub, mobi, fb2, pptx, ppt, odp, pages, key, txt, code… | pdf, docx, rtf, txt, html, md, epub, odt, fb2, tex, pptx, pictures, read aloud as audio |
| Tables and data | xlsx, xls, ods, csv, tsv, numbers, sqlite, json, yaml, xml, plist | each other, SQL, PDF, Word, pictures |
| Subtitles, 3D, fonts | srt, vtt, ass; obj, stl, ply, usdz; ttf, otf | each other; pictures; sample sheets |
| Anything else | shown as text or bytes | any archive, base64, hex, readable text |

### Looking after your files

Hold a file, or open it and tap •••, for everything that can be done with it.

- **Recently deleted.** What you delete stays for 30 days. The first folder leads there as long as there's something in it. Songs you get back are in your music again, too.
- **Private.** A folder that only opens with Face ID, Touch ID or the code of your iPhone, and closes when you leave the app. Other apps and the Files app can't see it, and what's in it doesn't show up in your music. Deleting something in there is final.
- **Duplicate, Info, Pin to the top**, and folders as a list or a grid. Info also tells the size and length of pictures and videos, how they're encoded and the SHA-256; every line can be copied.
- **Cut…** for videos and sounds: two handles over the pictures or the sound wave, exact to a tenth of a second (move the finger away from them to be more precise). Saves the part as a new file without losing quality, or as an *exact cut*; also as a ringtone, a single picture, or the video without its sound.
- **Edit…** for pictures: cut out a part (freely, square, 4:3 or 16:9), rotate, mirror, straighten, make it smaller, and remove the place and the camera from the file. Saves a copy, or over the original, which then goes to *Recently deleted*.
- **Pages…** for PDFs: drag pages to sort them, rotate or delete them, take some out into a PDF of their own, add other PDFs and pictures, and lock the PDF with a password or remove the one it has.
- **Send to a computer** (••• in the Files tab). As long as this screen is open, a computer in the same Wi-Fi finds your files in its browser: it shows an address and a code. The page downloads files and whole folders, and takes files you drop on it. Private is never shown there, and ten wrong codes close it.
- **Scan paper** (+ in the Files tab) with the camera. All pages become one PDF.

### Downloading from links

Tap the link button in the Files tab and paste a link. Transformer finds videos and music (yt-dlp, over a thousand sites), pictures and albums (gallery-dl), profiles, and plain files, and offers what's there.

- **Profiles** (Instagram, TikTok, X, Facebook, Bluesky, YouTube and others): the profile picture, or posts, reels, stories, highlights… the newest 25, 100 or everything, skipping what you already have.
- **Sites that need an account:** open them with the globe button, sign in once, and tap Download on the page.
- **When a site stops working:** ••• → *Update the downloader* fetches the newest yt-dlp and gallery-dl without reinstalling the app.
- `transformer:https://…` opens the app with a link, which is handy in Shortcuts.

Copy-protected services (Netflix, Spotify and the like) don't work, and only download what you're allowed to keep.

### Music

The Music tab finds songs, artists, albums, playlists and videos on YouTube Music and YouTube, uploads on SoundCloud, live radio stations from all over the world, and plays your own audio files from the Files tab. Paste a link in the search field to play it: Bandcamp, Internet Archive, a direct file, or an album or playlist from any of these.

- **Sound quality.** *Original* plays the best version the site has, bit for bit; the player shows what it is (for example "Opus · 131 kbps"). YouTube and SoundCloud store compressed music themselves, so that is the most there is on those sites. *Fast start* takes the best version that can start at once, *Data saver* a small one. The first song of a search, an album or a playlist is looked up while you're still reading, so it starts sooner.
- **Playing.** In the background and on the lock screen, queue with reordering, shuffle, repeat, similar songs without end, synced lyrics, music videos with picture in picture, AirPlay, equalizer, *Sing* (the microphone next to the lyrics turns the singer down; it works with stereo mixes, and echoes and choirs partly stay), crossfade and even loudness (both off unless you want them), speed, sleep timer.
- **Everything moves.** The cover melts into the next one like liquid glass, ripples under a finger, tilts with the phone, and glows with the beat. Tap it twice to like the song. Hold it, and it turns into a record; turn the record with a finger to wind the song (hold its label to get the cover back). Covers fly into the queue, and the position bar grows into the song's own waveform when you grab it. The beat and the waveform are worked out from the saved file on the side, so the sound isn't touched; songs that stream straight from an address don't have them.
- **120 frames a second** on iPhones with a 120 Hz screen (60 on the others, and in Low Power Mode, which is iOS's own limit). Music settings → *Motion* shows the frames per second on screen, and lets slow movements save battery. *Reduce Motion* in the iPhone's settings turns the big movements off.
- **Music Haptics.** The phone taps with the drums and hums with the sound, for every song whose file is on the phone: it's worked out from the song itself. The button is in the player, and the one in Control Center switches it too. Feel the whole song, only drums and bass, or voice and melody; strength and timing are in the music settings. While the screen is locked, Apple's own Music Haptics takes over for songs it knows, if it's on in Control Center (iOS 18 and later); to find them, song names are looked up at Deezer. There's nothing to feel in live radio and videos.
- **Saving.** Every song, album or playlist can be saved to *Files → Music*: in its original format, as MP3 (320 kbps), M4A or MP4 (the music video), with name, artist, album and cover. MP3 is a conversion; the original is not.
- **Made for you.** Daily Mixes, Discover Weekly (new every Monday), New Releases, On Repeat, Rediscover and quick picks for the time of day. YouTube Music knows which songs people play together; what *you* like is worked out on the phone from what you finish, skip, like and save, and never leaves it. *Your taste* shows what was learned, with your top songs and artists, and lets you correct or forget it.
- **What plays next.** The queue follows the session: it asks what goes with the songs you finished and liked, moves away from what you skip (the rest of the queue is picked again at once, starting with something safe), keeps artists apart, and mixes known and new songs. Steer it with *Favourites*, *Balanced* or *New music* in the queue. Songs you queued yourself are never moved.
- **Offline.** Without a connection, or with *Offline mode* on, only what's on the phone is shown and played: downloads, songs you played before, and your files. Turn on *Keep on this iPhone* for a playlist or your liked songs and new ones are fetched by themselves, on Wi-Fi unless you allow mobile data. *Smart downloads* keeps your first mix ready. iPhones only let apps download for a short while in the background, so leave Transformer open for long playlists, or play music meanwhile.
- **Siri, Shortcuts and the app's icon.** "Play my mix in Transformer", "Next song in Transformer", "Like this song in Transformer". Hold the icon for your mix, liked songs, the search, or the link you just copied. In the Shortcuts app, *Play a link* and *Download a link* take a link from any app: make a shortcut with one of them, turn on *Show in Share Sheet*, and it's in every app's share menu.
- **Library.** Liked songs, playlists, history, saved albums and artists, with a backup you can keep in iCloud or send to another phone.
- **Several songs at once.** *Select songs* in the menu of every list: play them next, queue them, put them in a playlist, download, like or remove them. What you remove from a playlist, or a playlist you delete, comes back with *Undo*.
- **Your playlists.** Give one a cover from your photos. Share it as a file for other players (`.m3u8`, with names and links), as one that brings every song back in another Transformer (`.json`, Library → Transfer opens it), or as text. The queue can be kept as a playlist too.
- **Replay.** Your weeks, months, years and all time in music: minutes, songs, artists and albums, your longest row of days, and the hour you listen most. It's in the library, comes to the front page on Mondays and on the first of the month, and can be shared as a picture. It's counted on the phone, from the last 4000 songs you heard.
- **Lyrics to share.** Hold a line in the lyrics, choose up to five, and get a picture in the colours of the cover.
- **Song details and parts.** *Song details* shows what a song really sounds like (format, bitrate, sample rate, loudness, and whether it comes from a file or the internet), how often you played it, and since when you have it. *Repeat a part* in the player plays from one place to another again and again, for practising or for that one solo.
- **New songs come in by themselves.** *Just Out* collects every new song of the artists you play, like or follow. The app looks a few times a day while you use it, and in the background whenever iOS allows. Turn on *Tell me about new songs* for a notification, and *Keep on this iPhone* to have them downloaded too. New albums, videos and what's trending are on the Discover page, and anything new can be searched for as soon as it's out.
- **Moving in from Apple Music, Spotify and others.** Library → Transfer. Songs you add over there later follow by themselves, for playlists from the Apple Music library and for those brought by link. Files exported from Spotify are a snapshot: export again to add what's new.
  - *Apple Music:* one tap reads every playlist in the phone's music library, after you allow it.
  - *Spotify:* paste links to public playlists (a link shows only the first 100 songs), or take everything at once with a file: the ZIP Spotify sends when you ask for your account data, or the one a tool like Exportify saves. Spotify's own ZIP also brings liked songs, albums, artists and your listening history, which your mixes then start from.
  - *Everything else:* links from YouTube Music, SoundCloud and Deezer; CSV, JSON, text, M3U, PLS, XSPF and iTunes library files; or a pasted list of "Artist - Title".
  - Only names come over. Each song is found again on YouTube Music while you can already use the app, and those that could be several songs are collected under *need a look*. Bringing the same playlist again adds only what's new in it.
- **Widgets** (iOS 18 and newer). For the Home Screen: *Now playing* with buttons that work in place, *Made for you* (a tap plays the mix and the app stays closed), *Just Out*, and *Quick buttons* you choose yourself. For the Lock Screen: the song, a play button with the song's progress around it, and a quick button. For Control Center and the Action button: play and pause, next song, my mix, liked songs, search, paste a link, and Music Haptics. Music settings → *Widgets* shows them all with your own music and tells where to add them.
- **When songs stop playing:** Music settings → *Update the music engine*. If YouTube asks whether you're human, sign in there as well.

### What it can't do

- Create `.rar` (only WinRAR's makers can), or invent content that isn't there: a song can't become a spreadsheet.
- Open copy-protected books, music or films.
- Keep a PDF's exact layout when turning it into Word: the text comes across, the design doesn't. PowerPoint made from a PDF has one picture per slide.
- `svg` output wraps the picture; it doesn't trace it into shapes.

## How it's built

The widgets (`Widgets/`, with what they share with the app in `Shared/`) only draw what the app wrote down for them. It gets to them through an App Group, whose name is read from the provisioning profile because installing tools change it. Without one, the app hands it over itself, encrypted, on a port only this phone can reach (`Shared/Board.swift`).

SwiftUI on top of three engines compiled into the app: FFmpeg 7.1 (media), libarchive and 7-Zip (archives). The downloader (`Downloader/grab.py`) and the music finder (`Downloader/music.py`, with ytmusicapi) run on a built-in Python 3.13 with yt-dlp and gallery-dl. `scripts/build-deps.sh` builds them, `.github/workflows/transformer.yml` tests the app on a simulator and packages the `.ipa`.
