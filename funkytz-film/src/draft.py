import cv2,numpy as np,subprocess,os
S='/tmp/claude-0/s/605899061506/scratchpad';TL=[('s01',4),('s02',6),('s03',4),('s04',4),('s05',4),('s06',4),('s07',8),('s08',4),('s09',8),('s12',8),('s10',8),('s11',8)]
p=subprocess.Popen(['ffmpeg','-v','error','-y','-f','rawvideo','-pix_fmt','bgr24','-s','960x540','-r','15','-i','-','-i',S+'/audio/master.wav','-c:v','libx264','-crf','20','-preset','fast','-pix_fmt','yuv420p','-r','30','-c:a','aac','-b:a','256k','-movflags','+faststart','-shortest',S+'/out/funkytz_draft_lowres.mp4'],stdin=subprocess.PIPE);last=np.zeros((540,960,3),'u1');miss=0
for n,d in TL:
    for i in range(d*15):
        a=cv2.imread(f'{S}/draft/{n}/{i:04d}.jpg')
        if a is None:a=cv2.imread(f'{S}/draft/{n}/{i+1:04d}.jpg');miss+=1
        if a is not None:last=cv2.resize(a,(960,540),interpolation=cv2.INTER_CUBIC)
        p.stdin.write(last.tobytes())
p.stdin.close();p.wait();print('missing',miss,os.path.getsize(S+'/out/funkytz_draft_lowres.mp4')/1e6)
