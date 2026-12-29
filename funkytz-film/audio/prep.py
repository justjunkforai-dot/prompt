import glob,subprocess,numpy as np,soundfile as sf,os
os.makedirs('w',exist_ok=True)
fs=sorted(glob.glob('sfx/*.mp3'))+['b1.mp3','b2.mp3']
for f in fs:
    o='w/'+os.path.basename(f)[:-4]+'.wav';subprocess.run(['ffmpeg','-v','error','-y','-i',f,'-ar','48000','-ac','2',o])
    x,sr=sf.read(o);m=np.abs(x).max(1);e=np.convolve(m,np.ones(240)/240,'same');pk=m.max();on=np.argmax(e>.25*e.max())/sr;pe=np.argmax(e)/sr
    en=[(20*np.log10(np.sqrt((x[int(i*len(x)/10):int((i+1)*len(x)/10)]**2).mean())+1e-5)) for i in range(10)]
    if 'b1' in o or 'b2' in o:
        from scipy.signal import stft
        _,t,Z=stft(x.mean(1),sr,nperseg=1024,noverlap=784);fl=np.maximum(0,np.diff(np.log1p(200*abs(Z)),axis=1)).sum(0);b=max((np.interp(np.arange(int(12/(60/bp)))*60/bp+ph,t[1:],fl).mean(),bp,ph) for bp in np.arange(116,124,.1) for ph in np.arange(0,.5,.01));print(o,'grid',b);en=[20*np.log10(np.sqrt((x[int(i*sr):int((i+1)*sr)]**2).mean())+1e-5) for i in range(16)]
    print(f"{o[2:-4]:36s} len {len(x)/sr:.2f} pk {pk:.2f} onset {on:.3f} peak {pe:.3f} |",' '.join(f'{v:.0f}' for v in en))
