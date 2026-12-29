"""verify.py film.mp4 : format, loudness, contact sheets, flash count, loop, black/frozen frames"""
import subprocess as sp,sys,numpy as np,cv2,os
f=sys.argv[1];O='/tmp/claude-0/s/605899061506/scratchpad/out/'
print(sp.run(['ffprobe','-v','error','-count_packets','-show_entries','stream=codec_name,profile,width,height,r_frame_rate,nb_read_packets,duration,sample_rate,channels,pix_fmt:format=duration,size,bit_rate','-of','default=nw=1',f],capture_output=True,text=True).stdout)
print('\n'.join(sp.run(['ffmpeg','-hide_banner','-nostats','-i',f,'-vn','-af','ebur128=peak=true','-f','null','-'],capture_output=True,text=True).stderr.split('\n')[-14:]))
p=sp.Popen(['ffmpeg','-v','error','-threads','3','-i',f,'-vf','scale=192:108','-f','rawvideo','-pix_fmt','bgr24','-'],stdout=sp.PIPE);L=[];prev=None;D=[];first=last=None
while True:
    b=p.stdout.read(192*108*3)
    if len(b)<192*108*3:break
    a=np.frombuffer(b,'u1').reshape(108,192,3).astype('f4');first=a if first is None else first;last=a
    s=(a[...,::-1]/255.)**2.2;l=(s@np.array([.2126,.7152,.0722],'f4'));L.append(l);D.append(0 if prev is None else float(np.abs(a-prev).mean()));prev=a
L=np.stack(L);n=len(L);print('decoded frames',n,'loop difference first/last',round(float(np.abs(first-last).mean()),2))
fro=[i for i in range(1,n) if D[i]<.02];print('frozen frames',len(fro),fro[:10]);bl=[i for i in range(n) if L[i].mean()<.0008];print('near-black frames',len(bl),bl[:6],bl[-6:])
# general flash: pairs of opposite luminance changes >=.10 (darker <.80) over a quarter of the screen, per second
g=L.reshape(n,-1);worst=(0,0)
ev=[];ref=g[0].copy();dr=np.zeros(g.shape[1])
for i in range(1,n):
    d=g[i]-ref;up=(d>=.10)&(ref<.8);dn=(d<=-.10)&(g[i]<.8)
    if (up&(dr<=0)).mean()>.25:ev.append((i,1))
    elif (dn&(dr>=0)).mean()>.25:ev.append((i,-1))
    ref=np.where(up|dn,g[i],np.where(dr>0,np.maximum(ref,g[i]),np.where(dr<0,np.minimum(ref,g[i]),ref)));dr=np.where(up,1,np.where(dn,-1,dr))
fl=[]
for (a,s1),(b,s2) in zip(ev,ev[1:]):
    if s1!=s2:fl.append(b)
c=[(sum(1 for x in fl if i<=x<i+60),i/60) for i in range(0,n,6)];c.sort(reverse=True);print('most opposite luminance changes in one second (6 or fewer is within the 3-flash guideline)',c[:6])
