#!/bin/bash
# film.sh FOLDER  makes a film of the app into FOLDER/film.mp4, on a Linux computer without a screen or a graphics chip.
#
# The app runs for real, in its own window, but its clock stands still until the next picture is drawn: so there's one
# picture for every 1/PACE second, however slow the computer is. It shows what the app looks like, and says nothing
# about how fast a computer draws it. The way through the app is in src/test/kotlin/…/film/Film.kt.
#
# CLASSES: the class path of the app and its tests, NATIVE: the folder with the app's native parts for Linux.
# Needs Xvfb, gcc, ffmpeg, Python with numpy, and JAVA_HOME (21).
set -e
cd "$(dirname "$0")/.."; HERE=$PWD; OUT=$(realpath -m "$1"); SIZE=${SIZE:-1920x1080}; PACE=${PACE:-120}
: "${CLASSES:?}" "${NATIVE:?}" "${JAVA_HOME:?}"
mkdir -p "$OUT/songs" "$OUT/home"
[ -f "$OUT/songs/film-b.wav" ] || python3 src/test/film/compose.py "$OUT/songs"
gcc -O2 -Wall -shared -fPIC -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" src/test/film/clock.c -o "$OUT/libfilmclock.so" -ldl
SCREEN=:${SCREEN:-180}; Xvfb $SCREEN -screen 0 ${SIZE}x24 >/dev/null 2>&1 & X=$!; trap 'kill $X' EXIT; sleep 1
( cd "$OUT"; DISPLAY=$SCREEN LD_PRELOAD=$OUT/libfilmclock.so "$JAVA_HOME/bin/java" -Xmx4g -Djava.library.path="$NATIVE" -Dtransformer.home="$OUT/home" -Dtransformer.samples=samples,online \
  -Dfilm.clock="$OUT/libfilmclock.so" -Dfilm.pace=$PACE -Dfilm.size=$SIZE -Dskiko.renderApi=SOFTWARE_FAST -Dsun.awt.noerasebackground=true -cp "$CLASSES" com.transformer.anyformat.film.Film "$OUT" "$OUT/songs" ) 2>&1 | tee "$OUT/run.log"
ffmpeg -v error -y -i "$OUT/pictures.mkv" -f f32le -ar 48000 -ac 2 -i "$OUT/sound.f32" -c:v libx264 -preset slow -crf 18 -maxrate 16M -bufsize 32M -pix_fmt yuv420p -color_range tv -c:a aac -b:a 192k -movflags +faststart "$OUT/film.mp4"
