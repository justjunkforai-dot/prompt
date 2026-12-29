"""small synthesised layers for the real-people scenes: cloth snaps cut from the recording, cold steel ring, fire roar, reversed iron, print shrinking"""
import numpy as np,soundfile as sf
from scipy.signal import butter,sosfilt
SR=48000;rg=np.random.default_rng(12)
def out(n,x,pk=.9):x=x/np.abs(x).max()*pk;f=96;x[:f]*=np.linspace(0,1,f)[:,None];f=2400;x[-f:]*=np.linspace(1,0,f)[:,None]**1.5;sf.write(f'w/{n}.wav',x.astype('f4'),SR,subtype='FLOAT')
bp=lambda x,a,b,o=2:sosfilt(butter(o,(a,b),'band',fs=SR,output='sos'),x,axis=0)
lp=lambda x,a,o=2:sosfilt(butter(o,a,'low',fs=SR,output='sos'),x,axis=0)
hp=lambda x,a,o=2:sosfilt(butter(o,a,'high',fs=SR,output='sos'),x,axis=0)
# cloth snaps
x,_=sf.read('w/snapx.wav');m=np.abs(x).max(1)
for i,(a,b) in enumerate(((.33,.75),(2.0,2.5))):
    y=x[int(a*SR):int(b*SR)].copy();out(f'snap{i+1}',y)
# cold steel ring: inharmonic plate partials, slightly detuned left / right so it shimmers
n=int(2.2*SR);t=np.arange(n)/SR;y=np.zeros((n,2))
for f,g,d in((412,.5,1.0),(687,.8,.95),(1093,1.,.85),(1511,.7,.7),(2177,.75,.6),(2903,.5,.5),(3851,.45,.38),(5237,.35,.28),(7411,.22,.2),(9170,.12,.14)):
    for c in(0,1):y[:,c]+=g*np.sin(2*np.pi*f*(1+(c-.5)*.0028)*t+rg.uniform(0,6.28))*np.exp(-t/d)
k=rg.normal(size=(n,2))*np.exp(-t/.012)[:,None];y+=hp(k,2500)*2.2;y*=np.minimum(1,t/.0015)[:,None];out('ring1',y)
# fire roar: two breathing noise bands and crackles, 1.6 s
n=int(1.6*SR);t=np.arange(n)/SR;w=rg.normal(size=(n,2));am=.7+.3*lp(rg.normal(size=(n,1)),14)*22;y=bp(w,70,420)*2.4*am+bp(rg.normal(size=(n,2)),420,2600)*.55*np.clip(am,.2,2)
cr=np.zeros((n,2));
for i in range(90):
    j=int(rg.uniform(0,1.45)*SR);l=int(rg.uniform(.001,.005)*SR);p=rg.uniform(.15,.85);g=rg.uniform(.2,1.)**2;b=rg.normal(size=l)*np.exp(-np.arange(l)/(l*.3));cr[j:j+l,0]+=b*g*(1-p);cr[j:j+l,1]+=b*g*p
y+=hp(cr,1200)*3.0;e=np.minimum(1,t/.018)*np.exp(-np.maximum(0,t-.16)/.42);out('roar1',np.tanh(y*e[:,None]*.7))
# iron breathing in
x,_=sf.read('w/iron1.wav');a=int(.06*SR);y=x[a:a+int(.44*SR)][::-1].copy();q=np.linspace(0,1,len(y))[:,None];out('siron1',y*q**2.2)
# the picture shrinks onto cloth: falling band of air with a soft falling tone
n=int(1.0*SR);t=np.arange(n)/SR;f=1500*np.exp(-t*2.6)+70;ph=2*np.pi*np.cumsum(f)/SR;w=rg.normal(size=(n,2));y=np.zeros((n,2));H=960
z=np.zeros((2,2));lo=np.zeros(2);bn=np.zeros(2)
for i in range(n):   # swept state-variable band-pass
    c=2*np.sin(np.pi*min(f[i]*2.2,9000)/SR);h_=w[i]-lo-.35*bn;bn=bn+c*h_;lo=lo+c*bn;y[i]=bn
e=np.minimum(1,t/.012)*np.exp(-t/.34);y=y/np.abs(y).max()*.8*e[:,None]+np.stack([np.sin(ph),np.sin(ph+.5)],1)*.22*e[:,None]*np.exp(-t/.3)[:,None];out('shrink1',y)
