# Funkytz — "Through the Eye of the Needle"

76-second motion-graphics film for [funkytz.com](https://funkytz.com). 1920×1080, 60 fps, 120 BPM.

- `src/eng.py` – the renderer: sub-frame accumulation for motion blur, depth of field, soft shadows and anti-aliasing. Runs on CPU only.
- `src/s01.py` … `src/s12.py` – the shots. `src/conform.py` adds transitions, grade and grain, then encodes.
- `audio/mix.py` – music edit, ~450 beat-synced sound effects, voice, master.

Music, sound effects and voice were generated with ElevenLabs. Garment models and print artwork come from the brand's own site and are not duplicated here, so the scripts need those assets to run.
