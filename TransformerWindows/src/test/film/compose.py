"""Two small pieces of music for the film, made from nothing but sums."""
import numpy as np, wave, sys
R=48000; rng=np.random.default_rng(7)
def note(n): return 440*2**((n-69)/12)
def lowpass(x,cut,res=0.0):
    f=np.fft.rfftfreq(len(x),1/R); H=1/np.sqrt(1+(f/cut)**6); H*=1+res*np.exp(-((f-cut)/(cut*.25))**2)
    return np.fft.irfft(np.fft.rfft(x)*H,len(x))
def highpass(x,cut):
    f=np.fft.rfftfreq(len(x),1/R); return np.fft.irfft(np.fft.rfft(x)*(f/cut)**2/(1+(f/cut)**2),len(x))
def saw(f,n,phase=0.0):
    t=(np.arange(n)*f/R+phase)%1; d=f/R; y=2*t-1
    a=t<d; y[a]-=-(t[a]/d-1)**2; b=t>1-d; y[b]-=((t[b]-1)/d+1)**2
    return y
def env(n,a,d,s,r):
    e=np.ones(n)*s; A=int(a*R); D=int(d*R); Q=int(r*R)
    e[:A]=np.linspace(0,1,A); m=min(n,A+D); e[A:m]=s+(1-s)*np.exp(-4*np.arange(m-A)/D); e[-Q:]*=np.linspace(1,0,Q)**1.5
    return e
def reverb(x,secs=2.4,wet=.25):
    n=int(secs*R); out=[]
    for c in range(2):
        ir=rng.standard_normal(n)*np.exp(-5.5*np.arange(n)/n); ir=lowpass(highpass(ir,250),5200); ir/=np.sqrt((ir**2).sum())
        L=len(x)+n; out.append(np.fft.irfft(np.fft.rfft(x[:,c],L)*np.fft.rfft(ir,L),L)[:len(x)])
    return x+wet*np.stack(out,1)
def piece(path,bpm,chords,bass,lead,bars,house):
    beat=60/bpm; bar=4*beat; N=int(bars*bar*R)+R*3; pad=np.zeros((N,2)); arp=np.zeros((N,2)); low=np.zeros(N); drums=np.zeros((N,2)); mel=np.zeros((N,2)); duck=np.ones(N)
    def put(to,at,x,pan=0.0,g=1.0):
        i=int(at*R); m=min(len(x),N-i)
        if m<=0: return
        if to.ndim==1: to[i:i+m]+=x[:m]*g
        else: to[i:i+m,0]+=x[:m]*g*np.cos((pan+1)*np.pi/4); to[i:i+m,1]+=x[:m]*g*np.sin((pan+1)*np.pi/4)
    kick=(lambda n:np.sin(2*np.pi*np.cumsum(46+130*np.exp(-np.arange(n)/R*38))/R)*np.exp(-np.arange(n)/R*8.5))(int(.42*R)); kick[:60]*=np.linspace(0,1,60)
    snap=(lambda n:(highpass(rng.standard_normal(n),1300)*np.exp(-np.arange(n)/R*19)*.55+np.sin(2*np.pi*190*np.arange(n)/R)*np.exp(-np.arange(n)/R*26)*.5))(int(.3*R))
    def hat(d): n=int(.16*R); return highpass(rng.standard_normal(n),7500)*np.exp(-np.arange(n)/R*d)
    plucks={}
    def pluck(k):
        if k not in plucks:
            n=int(.5*R); x=saw(note(k),n)+.6*saw(note(k)*1.006,n,.3); e=np.exp(-np.arange(n)/R*7.5); b=lowpass(x,900); h=lowpass(x,3800); plucks[k]=(b*e+h*e**2.4)*np.minimum(1,np.arange(n)/90)*.5
        return plucks[k]
    for b in range(bars):
        at=b*bar; ch=chords[b%len(chords)]; full=b>=4; drop=b%16 in(12,13) and b>8; n=int((bar+.5)*R)
        for k in ch:
            for side,det in((-.75,-.07),(.75,.07),(0,0)):
                put(pad,at,lowpass(saw(note(k+det),n,rng.random()),1100+700*np.sin(b/8*np.pi)**2)*env(n,.35,.6,.8,.5),side,.11)
        root=bass[b%len(bass)]
        for s in range(8 if house else 6):
            t=at+(s+.5)*beat/2 if house else at+[0,1.5,2,2.75,3,3.5][s]*beat; ln=int(beat*(.42 if house else .5)*R)
            if b>=2: x=np.sin(2*np.pi*note(root)*np.arange(ln)/R)+.28*lowpass(saw(note(root),ln),420); put(low,t,x*env(ln,.006,.2,.75,.05),0,.42)
        seq=sorted(ch)+[k+12 for k in sorted(ch)]
        for s in range(16):
            k=seq[[0,2,4,1,3,5,2,4,0,3,5,2,4,1,3,5][s]%len(seq)]+12
            for echo in range(3): put(arp,at+(s+echo*3)*beat/4,pluck(k),(-.5,.55,-.3)[echo]*(1 if s%2 else -1),(.17,.07,.035)[echo]*(1.1 if s%4==0 else .8)*(1 if b>=1 else .5))
        if full and not drop:
            for s in range(4) if house else (0,1.75,2.5): put(drums,at+s*beat,kick,0,.85); i=int((at+s*beat)*R); m=int(.3*R); duck[i:i+m]=np.minimum(duck[i:i+m],1-.62*np.exp(-np.arange(m)/R*11))
            for s in(1,3): put(drums,at+s*beat,snap,.05,.33)
            for s in range(16): put(drums,at+s*beat/4,hat(24 if s%4==2 and house else 60),.3 if s%2 else -.2,(.15 if s%4==2 else .065)*(.8+.3*rng.random()))
        if b>=8 and b%8<7:
            for (s,l,k) in lead[b%len(lead)]:
                n=int((l*beat+.3)*R); t=np.arange(n)/R; f=note(k)*(1+.004*np.sin(2*np.pi*5.2*t)*np.minimum(1,t*2)); ph=2*np.pi*np.cumsum(f)/R
                x=(np.sin(ph)+.35*np.sin(2*ph)+.12*np.sin(3*ph))*env(n,.03,.3,.7,.25); put(mel,at+s*beat,x,.1,.13); put(mel,at+(s+.75)*beat,x,-.5,.04)
    d=duck[:,None]; out=reverb(pad*d*1.15+arp*(.4+.6*d)+mel,2.6,.3)+low[:,None]*d+drums
    out=np.tanh(out*1.15)/1.05; fade=np.ones(N); fade[-R*4:]=np.linspace(1,0,R*4)**1.5; fade[:600]=np.linspace(0,1,600); out=out*fade[:,None]; out*=.89/np.abs(out).max()
    with wave.open(path,'wb') as w: w.setnchannels(2); w.setsampwidth(2); w.setframerate(R); w.writeframes((out*32767).astype('<i2').tobytes())
    print(path,round(N/R,1),'s, rms',round(float(np.sqrt((out**2).mean())),3))
o=sys.argv[1]
# F maj7, G, A min7, E min7
piece(o+'/film-a.wav',94,[[53,57,60,64],[55,59,62,67],[57,60,64,67],[52,55,59,62]],[29,31,33,28],[[(0,1.5,76),(2,1,74),(3,1,72)],[(0,2.5,71),(3,1,74)],[(0,1.5,72),(1.5,1,69),(3,1,67)],[(0,3,71)]],76,False)
piece(o+'/film-b.wav',120,[[50,57,60,65],[46,53,58,62],[48,55,60,64],[45,52,57,60]],[38,34,36,33],[[(0,.75,69),(.75,.75,72),(1.5,1.5,74),(3,1,77)],[(0,2,74),(2.5,1,72)],[(0,.75,67),(.75,.75,72),(1.5,2,76)],[(0,3,72)]],96,True)
