#!/bin/bash
# lighter copy (under 100 MB) for the repository and for WhatsApp / phones
S=/tmp/claude-0/s/605899061506/scratchpad; cd $S/out
ffmpeg -v error -y -i Funkytz_Film_Final_1080p60.mp4 -c:v libx264 -preset medium -b:v 8800k -maxrate 16000k -bufsize 24000k -profile:v high -pix_fmt yuv420p -color_primaries bt709 -color_trc bt709 -colorspace bt709 -c:a copy -movflags +faststart Funkytz_Film_Final_1080p60_light.mp4
ls -la Funkytz_Film_Final_1080p60_light.mp4 | awk '{print "LIGHTDONE",$5/1e6,"MB"}'
