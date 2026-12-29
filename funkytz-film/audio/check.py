import numpy as np,soundfile as sf
from scipy.signal import butter,sosfilt,resample_poly
SR=48000;s=np.load('stems76.npz');VO,mus,fx=s['vo'],s['mus'],s['fx'];y,_=sf.read('master76.wav');db=lambda x:20*np.log10(np.sqrt((x**2).mean())+1e-7)
kw=lambda x:sosfilt(butter(2,(200,6000),'band',fs=SR,output='sos'),x,axis=0)
V,B=kw(VO),kw(mus+fx);h=int(.05*SR);n=len(V)//h;ev=np.array([db(V[i*h:(i+1)*h]) for i in range(n)]);on=ev>ev.max()-22
i=0
print('line: full-band ratio while speaking | speech-band ratio | worst 0.3 s window (speech band)')
while i<n:
    if on[i]:
        j=i;last=i
        while j<n and j-last<12:
            if on[j]:last=j
            j+=1
        k=[q for q in range(i,last+1) if on[q]];cat=lambda X:np.concatenate([X[q*h:(q+1)*h] for q in k])
        w=[(db(V[q*h:(q+6)*h])-db(B[q*h:(q+6)*h]),q) for q in range(i,max(i+1,last-5)) if all(on[q:q+6])]
        print(f'{i*.05:6.2f}-{(last+1)*.05:6.2f}  {db(cat(VO))-db(cat(mus+fx)):5.1f}  {db(cat(V))-db(cat(B)):5.1f}  {min(w)[0] if w else 0:5.1f} at {min(w)[1]*.05 if w else 0:.2f}  (sfx {db(cat(kw(fx))):.0f} mus {db(cat(kw(mus))):.0f})');i=last+1
    else:i+=1
# clicks: second difference far above its neighbourhood
d=np.abs(np.diff(y,2,axis=0)).max(1);m=np.sqrt(np.convolve(d**2,np.ones(961)/961,'same'))+1e-5;r=d/m;c=np.where((r>14)&(d>.05))[0];print('clicks',np.round(c/SR,3)[:20])
p=np.abs(resample_poly(y,4,1,axis=0)).max();print('true peak',round(20*np.log10(p),2),'mono/stereo loss dB',round(db(y.mean(1))-db(y),1))
for a,b in((66.6,67.2),(67.25,67.6),(67.6,67.95),(67.95,68.),(68.,68.15)):print('drop',a,b,round(db(y[int(a*SR):int(b*SR)]),1),end=' ')
print('\nloop end',[round(db(y[int(t*SR):int((t+.05)*SR)])) for t in np.arange(75.5,75.96,.05)],'start',[round(db(y[int(t*SR):int((t+.05)*SR)])) for t in np.arange(0,.3,.05)],'last/first',y[-1],y[0])
print('0.25 s levels 31.5-34.5',[round(db(y[int(t*SR):int((t+.25)*SR)])) for t in np.arange(31.5,34.5,.25)]);print('0.25 s levels 51.5-57.5',[round(db(y[int(t*SR):int((t+.25)*SR)])) for t in np.arange(51.5,57.5,.25)])
X=np.abs(np.fft.rfft(y.mean(1)))**2;f=np.fft.rfftfreq(len(y),1/SR);b=(20,40,80,160,320,640,1250,2500,5000,10000,20000);e=[X[(f>=a)&(f<c)].sum() for a,c in zip(b,b[1:])];print('octaves',dict(zip(b,np.round(10*np.log10(np.array(e)/sum(e)),1))))
lv=np.array([db(y[int(i*SR):int((i+3)*SR)]) for i in range(0,74)]);print('3 s loudness spread',round(lv.min(),1),int(lv.argmin()),round(lv.max(),1),int(lv.argmax()))
