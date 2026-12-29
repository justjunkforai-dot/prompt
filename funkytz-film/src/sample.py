"""1080p sample from the finished 30 fps frames, with the finishing pass and the real mix"""
import conform as C,cv2,numpy as np,os,subprocess,multiprocessing as mp,soundfile as sf,time
S=C.S;C.FPS=30;PARTS=[(0,18),(22,32),(46,54)];miss=mp.Value('i',0)
def src(f):
    t=f/30
    for n,a,b in C.TL:
        if a<=t+1e-6<b:
            i=int(round((t-a)*30));im=cv2.imread(f'{S}/final/{n}/{i:04d}.png')
            if im is None:im=cv2.imread(f'{S}/old/s12_low/{i:04d}.png') if n=='s12' else None
            if im is None:
                with miss.get_lock():miss.value+=1
                im=np.zeros((1080,1920,3),'u1')
            return im.astype('f4')
C.src=src
if __name__=='__main__':
    T=time.time();os.makedirs(S+'/seg',exist_ok=True);J=[(0,9),(9,18),(22,27),(27,32),(46,50),(50,54)];O=[f'{S}/seg/smp_{k}.mp4' for k in range(len(J))]
    P=[mp.Process(target=C.seg,args=(k,a*30,b*30,19,O[k])) for k,(a,b) in enumerate(J)];[p.start() for p in P];[p.join() for p in P]
    x,sr=sf.read(S+'/audio/master.wav');y=[]
    for k,(a,b) in enumerate(PARTS):
        z=x[int(a*sr):int(b*sr)].copy();f=int((.35 if k==2 else .012)*sr);z[:240]*=np.linspace(0,1,240)[:,None];z[-f:]*=np.linspace(1,0,f)[:,None];y.append(z)
    sf.write(S+'/seg/smp.wav',np.concatenate(y),sr);open(S+'/seg/smp.txt','w').write(''.join(f"file '{o}'\n" for o in O));out=S+'/out/Funkytz_Sample_1080p.mp4'
    subprocess.run(['ffmpeg','-v','error','-y','-f','concat','-safe','0','-i',S+'/seg/smp.txt','-i',S+'/seg/smp.wav','-map','0:v','-map','1:a','-c:v','copy','-c:a','aac','-b:a','256k','-shortest','-movflags','+faststart',out]);print('missing',miss.value,round(os.path.getsize(out)/1e6,1),'MB',round(time.time()-T),'s')
