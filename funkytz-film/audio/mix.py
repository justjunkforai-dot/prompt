import numpy as np,soundfile as sf,sys,subprocess,glob,os
sys.path.insert(0,'../bl')
from pedalboard import Pedalboard,Reverb,Compressor,Limiter,HighpassFilter,LowpassFilter,LowShelfFilter,HighShelfFilter,Gain,Distortion,PeakFilter
from scipy.signal import resample_poly,butter,sosfilt
SR=48000;D=76.;N=int(D*SR);rng=np.random.default_rng(3)
L={};SEC=[(0,3.9,2.),(14.1,15.95,6.),(16.2,17.9,4.),(18,21.9,5.5),(24,24.9,3.),(38.4,41.9,4.),(42,45.6,4.),(52,53.9,2.),(48,49.6,2.),(58,61.9,3.),(32.49,33.7,1.5)]
AL=dict(shutter='shutter',crowd='crowd',shing='thin-steel-blade-shing',punch='needle-punching-through-thick',pull='thread-pulled-very-fast',sew='industrial-sewing-machine-starting',whoosh='heavy-cloth-whoosh-passing',rip='thick-denim-ripping-apart',slam='huge-heavy-stuffed-leather',sub='massive-deep-sub-bass',spark='electric-spark-arc-zap',balloon='squeaky-rubber-balloon-inflating',hang='many-clothes-hangers-sliding',snip='large-tailor-s-fabric-scissors',riser='reversed-suction-riser-air',shout='group-of-men-shouting',fire='fire-burst-ignition-whoosh',click='single-premium-soft-mechanical',slap='slap',peel='peel',embro='embro',ting='ting',buzz='buzz',pop='pop',chime='chime',iron='iron',thunder='thunder',snap='snap',ring='ring',roar='roar',siron='siron',shrink='shrink')
# anchor (s) inside each file: the moment that must meet the picture
AN={'shutter1':.012,'shutter2':.012,'crowd1':.05,'shing1':.095,'shing2':.095,'punch1':.018,'punch2':.026,'pull1':1.05,'pull2':.82,'whoosh1':.508,'whoosh2':.38,'whoosh3':.373,'whoosh4':.426,'rip1':.33,'rip2':.32,'slam1':.33,'slam2':.335,'slam3':.27,'slam4':.36,'sub1':.02,'sub2':.10,'spark1':.268,'spark2':.330,'snip1':.642,'snip2':.273,'riser1':3.16,'riser2':3.16,'shout1':.30,'shout2':.43,'fire1':.40,'fire2':.30,'click1':.18,'click2':.077,'slap1':.286,'slap2':.226,'slap4':.241,'peel1':.45,'ting1':.66,'ting2':.634,'balloon1':.35,'balloon2':.44,'embro1':.33,'embro2':.35,'sew1':0,'sew2':0,'hang1':0.,'hang2':0.,'iron1':.06,'thunder1':.12,'snap1':.13,'snap2':.19,'ring1':.003,'roar1':.02,'siron1':.44,'shrink1':.01}
def attack(n):
    x=np.abs(load(n)).max(1);h=48;e=x[:len(x)//h*h].reshape(-1,h).max(1);e=np.convolve(e,np.ones(6)/6,'same');k=np.argmax(e);return max(0,(np.argmax(e[:k+1]>.6*e[k])-2))*h/SR
def load(n):
    if n not in L:
        b,i=n[:-1],n[-1];x,_=sf.read(f'w/{AL[b]}{i}.wav');x=x.astype('f4');L[n]=x/(np.abs(x).max()+1e-9)
    return L[n]
dry=np.zeros((N,2),'f4');wet=np.zeros((N,2),'f4');duck=np.zeros(N,'f4');LOG=[]
def put(n,t,g=0.,pan=0.,rate=1.,rev=-60.,a=None,b=None,fi=.002,fo=.01,hp=None,lp=None,dk=0.):
    """place file n so its anchor lands at film time t; g dB; a,b crop in file seconds (before rate)"""
    x=load(n);an=AN.get(n,0.);g=g+next((v for a_,b_,v in SEC if a_<=t<b_),0.)
    if a is not None or b is not None:a=a or 0.;x=x[int(a*SR):None if b is None else int(b*SR)];an=max(0.,an-a)
    if rate!=1.:m=int(len(x)/rate);k=np.linspace(0,len(x)-1,m);x=np.stack([np.interp(k,np.arange(len(x)),x[:,c]) for c in(0,1)],1).astype('f4');an/=rate
    x=x.copy();f=min(len(x)//2,int(fi*SR));x[:f]*=np.linspace(0,1,f)[:,None];f=min(len(x)//2,max(1,int(fo*SR)));x[-f:]*=np.linspace(1,0,f)[:,None]**1.5
    for q,ty in((hp,'high'),(lp,'low')):
        if q:x=sosfilt(butter(2,q,ty,fs=SR,output='sos'),x,axis=0).astype('f4')
    p=np.clip(pan,-1,1);x=x*np.array([np.cos((p+1)*np.pi/4),np.sin((p+1)*np.pi/4)],'f4')*1.414*10**(g/20);i=int(round((t-an)*SR));j=max(0,-i);i0=max(0,i);x=x[j:];x=x[:max(0,N-i0)]
    dry[i0:i0+len(x)]+=x
    if rev>-50:wet[i0:i0+len(x)]+=x*10**(rev/20)
    if dk:
        k=np.arange(N)/SR-t;e=np.where(k<0,np.clip(1+k/.012,0,1),np.exp(-k/.16));np.maximum(duck,dk*e,out=duck)
    LOG.append((round(t,3),n))
for q in('slam','slap','punch','snip','click','spark','fire','ting','sub','iron','thunder','snap'):
    for i in range(1,5):
        n=f'{q}{i}'
        if n in AN:o=AN[n];AN[n]=attack(n) if q!='sub' else min(attack(n),.06);print(n,o,'->',round(AN[n],3),end='; ')
print()
c=lambda b,i:f'{b}{i}'
W=lambda i:f'whoosh{1+i%4}';SL=lambda i:f'slam{1+i%4}';SP=lambda i:['slap1','slap2','slap4'][i%3]
# --- S1 the eye (0-4)
put('sub1',.05,-15,lp=90,rev=-20);put('sub2',2.0,-19,rate=.7,lp=120,rev=-20)
put('shing1',.55,-21,pan=-.5,rate=.72,rev=-6);put('shing2',1.55,-19,pan=.45,rate=.85,rev=-6);put('shing1',2.55,-18,rate=1.12,pan=.2,rev=-5)
put('pull2',2.75,-24,rate=.6,pan=.5,rev=-10);put('riser1',4.0,-11,rev=-14);put('whoosh1',3.96,-7,rate=.8,rev=-12,dk=3)
# --- S2 dolphin (4-10)
from importlib import import_module
s2=import_module('s02');ts=np.linspace(0,6,6001);ph=np.array([s2.phase(x) for x in ts])*2;P=[ts[np.argmax(ph>=k)] for k in range(int(np.ceil(ph[0])),int(ph[-1])+1)];P=[p for p in P if .02<p<5.2];print('pierces',np.round(P,2))
put('sub1',4.0,-9,rev=-18,dk=3)
for i,p in enumerate(P):
    q=4+p;pan=.5*np.sin(p*2.1);put(c('punch',1+i%2),q,-3.5,pan=pan,rate=rng.uniform(.85,1.08),rev=-12);put(SL(i),q,-14,pan=pan*.6,rate=1.35,hp=60);put(c('pull',1+i%2),q+.12,-17,pan=-pan,rate=1.35,rev=-14,hp=500)
    if i%2:put(c('shing',1+(i//2)%2),q+.06,-24,pan=pan,rate=rng.uniform(1.1,1.5),rev=-10)
put('whoosh2',9.18,-6,rate=.85,rev=-10,dk=3);put('shing2',9.42,-10,rate=.9,rev=-2);put('riser2',10.,-9,rate=1.5,rev=-14)
# --- S3 the drop (10-14)
put('sub1',10.,-3.5,rev=-22,dk=6);put('rip2',10.,-15,rev=-20)
for i in range(7):put(SL(i),10+i*.25,-5.5 if i else -2.5,pan=-.6+.2*i,rate=.92+.04*i,rev=-18,dk=3.5);put('balloon1',10+i*.25+.02,-24,pan=-.6+.2*i,rate=1.5+.12*i,a=.33,b=.75)
put('whoosh3',11.72,-10,rev=-16)
for i,h in enumerate((12.,12.5,13.,13.5)):put(SL(i+1),h,-3.5,rate=.95,rev=-18,dk=4);put(SL(i+2),h,-8,rate=.7);put(W(i),h+.02,-13,pan=(-.6,.6)[i%2],rev=-18);put('balloon2',h+.05,-25,rate=1.8,a=.42,b=.8)
# --- S4 type (14-18)
put('rip1',14.,-10,rev=-18,dk=4);put(SL(0),14.,-6,rate=1.1)
for i,h in enumerate((14.25,14.5,14.75)):put(W(i),h,-12,pan=(-.8,.8,-.8)[i],rate=1.35,rev=-20)
for i in range(4):put('click1',15+i*.25,-9,pan=(-.7,.7,.7,-.7)[i],rate=.7,rev=-20);put(SL(i),15+i*.25,-11,rate=1.35,pan=(-.4,.4)[i%2]);put(W(i+1),15+i*.25,-15,rate=1.6,pan=(.8,-.8)[i%2])
put('sub2',16.,-7,rate=1.2,dk=5);put(SL(1),16.,-4,rev=-18)
for i,h in enumerate((16.,16.5,17.,17.5)):put('balloon1',h+.03,-20,rate=1.0+.1*i,a=.33,b=1.0,pan=(-.4,.4)[i%2],rev=-20);put(W(i),h,-12,rate=1.1,rev=-20);i and put(SL(i),h,-9,rate=1.15)
# --- S5 spin (18-22)
put('whoosh1',18.08,-7,rate=1.05,rev=-16,dk=3);put('hang2',18.6,-27,a=.55,b=1.6,hp=900)
for i in range(6):h=19+i*.5;put(W(i),h-.02,-5.5,pan=(-.75,.75)[i%2],rate=1.12,rev=-18,dk=2.5);put(SL(i),h+.04,-11,rate=1.25);put('click2',h+.05,-14,rate=.8,rev=-18)
for i in range(6):put(c('shutter',1+i%2),19+i*.5+.015,-11,pan=(.4,-.4)[i%2],rate=1.+.05*(i%2),rev=-14)
for i,h in enumerate((.52,1.08,1.58)):put('whoosh4',h,-17,rate=1.55+.1*i,pan=(.4,-.3,.3)[i],rev=-14)   # the prints whip along the needle
put('shing2',1.08,-24,rate=1.25,pan=-.3,rev=-7)
# --- S6 dragon, focus (22-26)
put('whoosh4',22.3,-9,rate=.8,rev=-14);put(SL(2),22.34,-10,rate=.8,rev=-16)
for i,(h,g) in enumerate(((22.95,-25),(23.08,-22),(23.2,-20),(23.3,-18),(23.4,-16))):put(c('spark',1+i%2),h,g,pan=rng.uniform(-.6,.6),rate=rng.uniform(1.1,1.6),rev=-14)
put('riser1',23.5,-13,rate=1.8,rev=-16);put('spark1',23.5,-2.5,rev=-8,dk=6);put('spark2',23.52,-5,pan=.3,rate=.8,rev=-8);put('sub2',23.5,-4,rev=-20)
for i in range(4):put(c('shing',1+i%2),24+i*.25,-13,rate=.75+.12*i,pan=(-.5,.5)[i%2],rev=-6);put(SL(i),24+i*.25,-9,rate=1.05,rev=-18,dk=2);put(W(i),24+i*.25-.05,-13,rate=1.4)
put(SL(3),25.,-3.5,rate=.85,rev=-16,dk=5);put('shing1',25.,-11,rate=.7,rev=-4);put('spark1',25.5,-10,rev=-12);put(SL(0),25.5,-4,rate=.85,rev=-16,dk=4)
# --- S7 embroidery, battle (26-34)
put('punch1',26.,-3,rev=-14,dk=2)
for k in range(1):put('embro1',26.,-7,a=.33,b=2.5,rate=1.05,pan=.15,fo=.3,rev=-22);put('sew1',26.,-17,a=2.2,b=4.3,fo=.4,fi=.2,pan=-.2)
put('pull1',28.02,-9,rate=1.05,rev=-12);put('whoosh2',28.05,-9,rate=.8,rev=-12)
for i in range(14):put(c('click',1+i%2),28.12+i*.107,-15,pan=np.sin(i*2.4)*.8,rate=.8+.03*i,rev=-16);put(c('punch',1+i%2),28.12+i*.107,-14,pan=np.sin(i*2.4)*.8,rate=1.1)
put('riser2',30.,-12,rate=1.4,rev=-16);put('fire1',30.,-3,rev=-14,dk=5);put('sub1',30.,-4.5,rev=-20);put('shout1',30.,-5,rev=-9);put('shout2',31.,-4,rev=-8,rate=.96);put('shout1',30.5,-8,rev=-9,rate=1.04,pan=-.3)
for i,h in enumerate((30.,30.5,31.)):put(SL(i),h,-4,rate=.8,rev=-14,dk=4)
put('fire2',31.95,-7,rate=.8,rev=-14,dk=2);put('whoosh1',31.98,-7,rate=.75,rev=-14);put('sub2',32.,-7,rate=.8,rev=-16,b=.75,fo=.3)
# the battle tee on a real back: bronze = fire, storm blue = thunder, silver = cold steel; 18 | 97 slams in from both sides on each
for i,h in enumerate((32.5,33.,33.5)):
    put('siron1',h-.01,-6 if i==0 else -9,rate=1. if i==0 else 1.5,rev=-14)
    put(W(i),h-.01,-10,pan=-.9,rate=1.35,rev=-18);put(W(i+1),h+.01,-10,pan=.9,rate=1.3,rev=-18)
    put('iron1',h,(-3.,-3.5,-3.)[i],rate=(1.,.92,1.12)[i],b=(1.0,.95,.95)[i],fo=.42,rev=-13,dk=6);put('iron1',h+.02,-13,pan=(-.8,.8,-.8)[i],rate=1.6,b=.5,fo=.2,hp=500,rev=-10)
    put(SL(i+1),h,-6,rate=.85,rev=-20);put('sub1',h,(-6,-7,-7.5)[i],rate=1.2,b=.42,fo=.2,rev=-30);put(c('snap',1+i%2),h+.05,-13,pan=(.3,-.3,.3)[i],rev=-20)
put('roar1',32.5,-6,b=.85,fo=.4,rev=-16);put('fire1',32.52,-7,rate=.95,rev=-14)
put('thunder1',33.,-3.5,b=.75,fo=.3,rev=-12);put('spark1',33.02,-15,pan=.5,rate=1.3,rev=-12)
put('ring1',33.5,-9.5,b=1.3,fo=.6,rev=-6);put('shing2',33.53,-13,rate=1.2,pan=-.3,rev=-5)
put('riser2',34.,-10,rate=2.6,rev=-16);put('whoosh2',33.95,-9,rate=1.1,rev=-16)
# --- S8 build (34-38)
put('whoosh3',34.02,-8,rev=-18);put('sew2',34.,-13,a=1.0,b=4.45,fi=.1,fo=.02,rate=1.0)
for i,h in enumerate((34.,34.5,35.,35.5)):put(SL(i),h,-4.5,rate=.95+.03*i,rev=-18,dk=4);put(W(i),h,-13,rate=1.3,pan=(-.6,.6)[i%2])
put('snip2',34.27,-11,pan=-.4,rev=-16);put('snip1',34.77,-12,pan=.4,rate=1.1,rev=-16)
for i in range(4):h=36+i*.25;put('click1',h,-6,rate=1-.08*i,rev=-18);put(SL(i),h,-7-.5*i+i,rate=1.35-.13*i,pan=.4,dk=3)
put(SL(1),37.,-4,rev=-18,dk=3);put(SL(2),37.25,-4,rate=1.05,rev=-18,dk=3);put('embro2',37.,-14,a=.35,b=.85,rate=1.2);put('snip2',37.5,-3,rev=-3);put('pull2',37.98,-19,rate=1.6,rev=-10)
# --- S9 rail (38-42), customiser (42-46)
put('sub1',38.,-3.5,rev=-22,dk=6);put(SL(3),38.,-3,rate=.8,rev=-16);
# the lookbook: a camera goes off on every person, everybody pops up on 41
for i,h in enumerate((38.,38.5,39.,39.5,40.,40.25,40.5,40.75)):put(c('shutter',1+i%2),h,-7.5,pan=(-.45,.45)[i%2],rate=1.+.04*(i%3),rev=-14)
for h in(40.25,40.75):put(W(1),h,-11,pan=.6,rate=1.35,rev=-18);put(SL(2),h,-9,rate=1.35)
put('crowd1',41.02,-11.5,a=0.,b=1.25,fo=.45,rev=-14);put(SL(3),41.,-3.5,rate=.85,rev=-14,dk=4);put('sub2',41.,-7,rate=1.1,dk=2)
for i,dl in enumerate((.0,.02,.05,.07,.08,.10,.12,.13)):put(SL(i),41.03+dl*1.25,-19,rate=1.7+.07*i,pan=(-.7,.7,-.4,.0,.4,-.8,.8,0.)[i],hp=350)
for i in range(1,8):h=38+i*.5;put(W(i),h,-9.5,pan=(-.8,.8)[i%2],rate=1.15,rev=-18,dk=2);put(SL(i),h,-11,rate=1.3)
put('whoosh1',41.98,-7,rate=.9,rev=-16)
for i in range(9):put(c('click',1+i%2),42.12+i*.105,-7,pan=.45,rate=rng.uniform(.95,1.25),rev=-24)
for i in range(7):put('click2',43.08+i*.06,-11,pan=.4,rate=1.3+.05*i)
put(SL(0),43.5,-5,rate=1.0,rev=-18,dk=4);put('click1',43.5,-5,pan=.4)
for i,h in enumerate((44.,44.5,45.)):put('click1',h-.02,-4.5,pan=.4,rate=1.05);put(W(i),h+.06,-6,pan=-.4,rate=1.1,rev=-18,dk=3);put('rip2',h+.04,-22,pan=-.3,rate=1.3)
put('click1',45.3,-5,pan=.4,rate=1.15);put('click1',45.5,-3,pan=.4,rate=.85,rev=-14);put('ting1',45.53,-13,rate=1.0,a=.6,b=1.1,fo=.3,rev=-6);put('riser1',46.,-13,rate=2.4,rev=-18)
# --- S9c YOUR stickers (46-50), YOUR embroidery (50-52), anything (52-54)
put('sub2',46.,-7,dk=5,rate=1.1)
xs=(-.4,.35,0,-.5,.45,0,.5,-.2)
for i in range(8):h=46+i*.25;put(SP(i),h,-1.5,pan=xs[i],rate=rng.uniform(.92,1.12),rev=-18,dk=3);put(W(i),h-.06,-13,pan=xs[i],rate=1.7);i%2==0 and put('peel1',h+.16,-13,pan=-xs[i],rate=1.5,a=.35,b=.7);put(SL(i),h,-12,rate=1.3)
for i in range(12):h=48+i*.125;put(SP(i),h,-6 if i%4 else -3,pan=np.sin(i*2.3)*.85,rate=1.0+.035*i,rev=-18,dk=1.5)
for i,h in enumerate((47.,48.,48.5,49.,49.25)):put(SL(i),h,-5,rate=.95,rev=-18,dk=4)
for h in(47.86,48.88):put('whoosh2',h+.02,-9,rate=1.2,rev=-18)
put('whoosh1',49.95,-6,rate=.9,rev=-14,dk=2);put('riser2',50.,-15,rate=2.,rev=-18);put('punch1',50.,-2,rev=-14)
put('embro1',50.02,-5.5,a=.33,b=2.0,rate=1.0,pan=.1,fo=.25,rev=-22);put('sew1',50.02,-18,a=3.,b=4.6,fo=.3,pan=-.2);put('pull2',50.95,-12,rev=-14,rate=.9);put('shing1',51.55,-15,rate=1.1,rev=-5);put('embro2',50.95,-15,a=.4,b=1.2,rate=1.4,pan=.4);put('whoosh4',51.96,-8,rev=-16)
# the rose holds still (same small bell every beat), the person and the garment snap round it
for i,h in enumerate((52.,52.5,53.)):
    put(SL(i),h,-4,rate=.9+.04*i,rev=-18,dk=4.5);put(W(i),h+.035,-6.5,pan=(-.75,.75)[i%2],rate=1.4,rev=-18);put(c('snap',1+i%2),h+.075,-6.5 if i<2 else -10,pan=(.35,-.35)[i%2],rate=(1.,1.06,.94)[i],rev=-18);put(c('snap',2-i%2),h+.13,-16,pan=(-.4,.4)[i%2],rate=1.3,rev=-16)
    put('ting1',h+.01,-19,rate=1.2,a=.6,b=1.15,fo=.35,rev=-8)
# four colour panels slam in from top and bottom, then ANYTHING
put(SL(3),53.5,-6,rate=1.02,rev=-18,dk=4);put('ting1',53.51,-22,rate=1.2,a=.6,b=1.15,fo=.35,rev=-8)
for i in range(4):
    h=53.5+.045*i;x_=(-.8,-.28,.28,.8)[i];put(W(i),h+.05,-14,pan=x_,rate=1.7+.1*i,rev=-20);put(SL(i),h+.10,-12.5,pan=x_*.8,rate=1.25+.09*i,hp=90,rev=-20);put(SP(i),h+.10,-16,pan=x_,rate=.8+.06*i,rev=-20)
# die-cut letters slap on one by one; varsity patches land soft
k_=0
for h,n_ in((46.,4),(47.,8),(48.,5),(48.5,2),(49.,5),(49.25,5)):
    for j in range(n_):put(SP(k_),h+.03*j+.012,-14.5-.25*j,pan=-.55+1.1*j/max(1,n_-1),rate=rng.uniform(1.12,1.5),rev=-22,hp=300);k_+=1
for i,h in enumerate((52.05,52.55,53.05,53.735)):put(SL(i+2),h,-8 if i<3 else -2.5,rate=.62+.05*i,lp=420,rev=-20,dk=0. if i<3 else 5.);i==3 and put('sub2',h,-9,rate=1.3,b=.4,fo=.2);put('punch2',h+.01,-16,rate=.7,lp=1400,pan=(-.25,.25)[i%2])
# --- S10 the zoom out (54-62)
# the whole picture shrinks onto somebody's back, then that onto the next one: air falls away, the cloth takes the print
for i,h in enumerate((54.,55.5)):put('shrink1',h+.02,-11 if i==0 else -9.5,rate=1.-.1*i,pan=0.,rev=-12);put(c('snap',1+i),h+.62,-20,pan=(.3,-.3)[i],rate=.8,rev=-12,lp=5000);put(c('pull',2-i),h+.95,-24,rate=.9,pan=(-.4,.4)[i],rev=-10)
for i,h in enumerate((54.,55.5,57.)):put(c('riser',1+i%2),h+.02,-17,rate=2.4,rev=-16);put(W(i),h+.12,-5,rate=.95-.12*i,rev=-12,dk=3);put(SL(i),h,-6,rate=.85-.06*i,rev=-14,dk=3);put('sub2',h,-10+i,rate=1.2-.15*i)
for i,h in enumerate((57.7,58.2,58.7,59.2)):put(W(i),h,-14,pan=(-.8,.8)[i%2],rate=.7,rev=-9)
put('sub1',58.9,-9,rate=.8,rev=-12);put('shing2',59.3,-20,rate=.6,rev=-2);put('pull1',59.6,-19,rate=.6,rev=-8,pan=.4)
put('whoosh1',60.22,-4.5,rate=.8,rev=-10,dk=3);put('shing1',60.55,-12,rate=.85,rev=-3,pan=-.3);put('shing2',61.1,-13,rate=1.05,rev=-3,pan=.3);put('riser1',62.,-7,rate=1.25,rev=-14)
# --- S11 finale (62-70)
put('punch1',62.,-1,rev=-10,dk=6);put('punch2',62.,-3,rate=.7,rev=-10);put(SL(0),62.,-3,rate=.8,rev=-14);put('sub1',62.,-6,rate=1.2)
put('embro1',62.06,-5,a=.33,b=2.35,rate=1.12,pan=0.,fo=.1,rev=-20);put('sew1',62.06,-15,a=3.2,b=5.1,rate=1.0,fo=.1);put('pull2',63.2,-14,rev=-12);put('whoosh2',63.86,-6,rate=1.0,rev=-14);put('pull1',63.97,-13,rate=1.4,rev=-12)
put('sub1',64.,-1.5,rev=-16,dk=7);put(SL(1),64.,-1,rate=.75,rev=-10);put(SL(3),64.,-3,rate=.95,rev=-12);put('slap1',64.,-4,rate=.7,rev=-10);put('shing2',64.03,-13,rate=.7,rev=0);put('shout2',64.,-7,rate=.92,rev=-6)
put('embro2',64.5,-15,a=.4,b=1.45,rate=1.25,fo=.15,rev=-18);put('snip1',66.62,-2.5,rev=-4,dk=2);put('pull2',66.8,-17,rate=.8,rev=-8);put('ting2',66.94,-6,rev=-3)
# the loop: glint runs up the needle, star on the beat, one breath, then the fall through the eye on 69.5
# the WhatsApp bubble (67.25-71.25): buzz, cord, slam, buttons typing, digits, ticks
put('buzz1',67.27,-7,pan=.35,rev=-18);put('pull1',67.62,-9,rate=1.3,pan=.4,rev=-14);put('pull2',67.80,-12,rate=1.1,pan=-.4,rev=-14);put('whoosh3',67.93,-9,rate=1.2,rev=-14,dk=2)
put('sub1',68.,-4,rev=-26,b=.55,fo=.25,dk=6);put(SL(1),68.,-3,rate=1.05,rev=-20);put(SL(2),68.,-8,rate=1.2);put('slap1',68.,-7,rate=.8,rev=-12);put('pop1',68.02,-8,rate=.85,rev=-10)
for i in range(3):
    for k in range(3):
        q=68.23+.07*i+.25*k
        if q<68.78:put(c('click',1+(i+k)%2),q,-13-3*k,rate=1.25+.18*i,pan=-.1+.25*i,rev=-14);put('pop1',q,-22-2*k,rate=1.3+.2*i,pan=-.1+.25*i,rev=-14)
    put(W(i),68.92+.03*i,-15,rate=1.5,pan=(-.7,0,.7)[i],rev=-16)
put('shing1',68.70,-15,rate=1.2,pan=.3,rev=-6);put('whoosh1',68.96,-12,rate=1.3,pan=-.3,rev=-14)
for i,q in enumerate((69.,69.03,69.06,69.25,69.29,69.33,69.37,69.41,69.5,69.54,69.58,69.62,69.66)):put(c('punch',1+i%2),q+.03,(-10 if i in(0,3,8) else -15),rate=1.15+.03*i,pan=-.5+.08*i,rev=-16);put('click1',q+.03,-17,rate=1.4+.05*i,pan=-.5+.08*i)
for q in(69.,69.25,69.5):put(SL(int(q*4)),q,-15,rate=1.3,rev=-18,dk=2)
put('embro1',69.,-19,a=.33,b=1.35,rate=1.3,fo=.1,rev=-20);put('whoosh2',69.98,-12,rate=1.1,pan=.4,rev=-14);put('ting2',70.25,-10,rate=1.15,pan=.35,rev=-4);put('whoosh4',70.35,-14,rate=.7,rev=-12)
put('click2',70.02,-9,rate=1.7,pan=.45,rev=-12);put('click2',70.13,-8,rate=1.9,pan=.5,rev=-12);put('chime1',70.5,-9,pan=.4,rev=-6)
put('shing2',73.62,-17,rate=1.55,pan=.35,rev=-4,hp=1800);put('ting1',74.00,-5,rate=1.35,pan=.55,rev=-2,a=.6);put('ting2',74.00,-9,rate=1.9,pan=.5,rev=-1)
put('riser1',75.50,-3.5,rate=2.0,rev=-14);put('riser2',75.50,-11,rate=1.35,rev=-14,hp=700);put('whoosh2',74.66,-5.5,rate=.95,pan=-.45,rev=-14);put('whoosh4',75.06,-7,rate=.9,pan=.35,rev=-12,dk=2);put('whoosh1',75.46,-2.5,rate=.95,rev=-10,dk=3)
put('shing1',75.50,-8,rate=.72,rev=0,hp=500);put('sub2',75.50,-6,rate=.75,rev=-14,lp=140,fo=.4)
put('shing2',72.42,-16,rate=1.35,pan=-.2,rev=-4,hp=1500);put('chime1',72.5,-15,rate=1.25,pan=.2,rev=-5)
for h,(p1,p2) in((.55,(-.3,.3)),(1.55,(.3,-.3)),(2.55,(-.2,.4))):put('slap1',h,-11,rate=1.15,pan=p1,rev=-14);put('punch1',h,-10,rev=-18);put('click2',h+.083,-10,rate=1.5,pan=p2,rev=-14);put('slap1',h+.083,-13,rate=1.4,pan=p2,rev=-14)
sf.write('sfx_dry76.wav',dry,SR,subtype='FLOAT')
# --- music edit (120 BPM, joins on downbeats)
m1,_=sf.read('m1.wav');b1,_=sf.read('w/b1.wav');b2,_=sf.read('w/b2.wav');mus=np.zeros((N+SR,2))
def seg(x,a,b,t,g=0.,fi=.004,fo=.012,hp=None):
    p=int(.004*SR);i=int(a*SR)-p;y=x[max(0,i):int(b*SR)].copy();t0=t-(int(a*SR)-max(0,i))/SR
    if hp:y=sosfilt(butter(2,hp,'high',fs=SR,output='sos'),y,axis=0)
    f=int(fi*SR);y[:f]*=np.linspace(0,1,f)[:,None];f=int(fo*SR);y[-f:]*=np.linspace(1,0,f)[:,None];j=int(round(t0*SR));k=max(0,-j);j=max(0,j);y=y[k:][:len(mus)-j];mus[j:j+len(y)]+=y*10**(g/20)
rb=lambda x:20*np.log10(np.sqrt((x**2).mean()));gb=rb(m1[16*SR:32*SR])-rb(b2[0:8*SR]);gb1=rb(m1[16*SR:32*SR])-rb(b1[0:8*SR]);print('breakdown trim',round(gb,1),round(gb1,1))
seg(m1,6,16,0,1.5,fi=1.2);seg(m1,16,32,10);seg(b2,0,11.5,26,gb-.3,fo=.02);seg(m1,40,48,38);seg(m1,32,40,46);seg(b1,0,8,46,gb1-9,hp=180);seg(m1,48,56,54);seg(b1,4,5.75,62,gb1-2.5,fo=.03);seg(m1,56,60.0,64,.5,fo=.4);seg(m1,52,54,68,-3.);seg(m1,54,56,70,-.5);seg(m1,52,54,72,-1.5);seg(m1,56,57.52,74,.5,fo=.03)
mus=mus[:N].astype('f4')
# the music is sucked into the eye: closes down to a rumble over the last beat, then stops dead
i0,i1=int(74.9*SR),int(75.52*SR);q_=mus[i0:i1];k_=np.linspace(0,1,i1-i0)[:,None]
for f_,a_,b_ in((2600,.0,.45),(700,.4,.85)):y_=sosfilt(butter(2,f_,'low',fs=SR,output='sos'),mus[i0-SR//2:i1],axis=0)[SR//2:];w_=np.clip((k_-a_)/(b_-a_),0,1);q_=q_*(1-w_)+y_*w_
mus[i0:i1]=q_.astype('f4');duck=np.convolve(duck,np.ones(96)/96,'same');mus*=10**(-duck/20)[:,None]
gap=np.zeros(N,'f4');k0=np.arange(N)/SR
for h,w_ in((32.5,.10),(33.,.08),(33.5,.08),(53.735,.035),(38.,.0),(46.,.0)):
    if w_:gap=np.maximum(gap,np.clip(np.minimum((k0-(h-w_-.012))/.012,(h-.001-k0)/.004),0,1).astype('f4'))
mus*=10**(-15*gap/20)[:,None]
lo=Pedalboard([HighpassFilter(28),LowShelfFilter(90,.8),HighShelfFilter(9000,1.)])
mus=lo(mus,SR)
room=Pedalboard([HighpassFilter(180),Reverb(room_size=.82,damping=.45,wet_level=1.,dry_level=0.,width=1.)])(wet,SR)
fx=Pedalboard([HighpassFilter(24),Compressor(-10,3,2,80)])(dry+room*1.1,SR);fx=fx*10**(-4.5*gap/20)[:,None]
# --- voice
v,_=sf.read('vo/w2.wav');o2=len(v)/SR;v=np.concatenate([v,sf.read('vo/wa1.wav')[0]]).astype('f4');VO=np.zeros((N,2),'f4');vd=np.zeros(N,'f4')
v=Pedalboard([HighpassFilter(95),LowShelfFilter(230,2.),PeakFilter(480,-1.5,1.),PeakFilter(3000,2.,.8),PeakFilter(7200,-2.,2.),HighShelfFilter(10500,2.),Compressor(-24,3.5,4,90)])(v[None],SR)[0]
for a_,b_,on,t_,g_ in((.12,2.80,.19,.60,-1.),(3.68,5.00,3.75,42.05,1.2),(5.66,6.92,5.74,46.58,1.6),(7.37,8.75,7.45,50.72,.4),(9.18,10.45,9.26,53.08,1.8),(11.05,12.46,11.13,64.80,0.),(o2+.12,o2+2.24,o2+.19,68.27,3.)):
    y_=v[int(a_*SR):int(b_*SR)].copy();y_=y_/np.sqrt((y_[np.abs(y_)>.02]**2).mean())*.145*10**(g_/20);y_[:240]*=np.linspace(0,1,240);y_[-2400:]*=np.linspace(1,0,2400);j=int((t_-(on-a_))*SR);VO[j:j+len(y_)]+=y_[:,None];k0=np.arange(N)/SR;vd=np.maximum(vd,np.clip(np.minimum((k0-(t_-.12))/.12,(t_+b_-on+.22-k0)/.30),0,1).astype('f4'))
vr=Pedalboard([HighpassFilter(250),Reverb(room_size=.62,damping=.55,wet_level=1.,dry_level=0.,width=1.)])(VO,SR);VO=VO+vr*.13
def window(x,g):  # up to g dB off 600-5200 Hz, keyed by her line; lows and air stay
    q=sosfilt(butter(1,(600,5200),'band',fs=SR,output='sos'),x,axis=0);return x-q*(vd*(1-10**(-g/20)))[:,None]
mus=window(mus,4.)*10**(-6.8*vd/20)[:,None];fx=window(fx,6.)*10**(-4.2*vd/20)[:,None]
mixd=VO*1.22+mus*10**(-3.2/20)+fx*10**(float(sys.argv[1] if len(sys.argv)>1 else -4.)/20)
if os.environ.get('STEMS'):np.savez('stems76.npz',vo=(VO*1.22).astype('f4'),mus=(mus*10**(-3.2/20)).astype('f4'),fx=(fx*10**(float(sys.argv[1] if len(sys.argv)>1 else -4.)/20)).astype('f4'))
mixd=Pedalboard([Compressor(-13,1.8,12,140),PeakFilter(300,-.8,.8)])(mixd,SR)
def lufs(f):
    o=subprocess.run(['ffmpeg','-hide_banner','-i',f,'-af','ebur128=peak=true','-f','null','-'],capture_output=True,text=True).stderr.split('Summary:')[1];import re;return float(re.search(r'I:\s*(-?[\d.]+)',o)[1]),float(re.search(r'Peak:\s*(-?[\d.]+)',o)[1])
sf.write('/tmp/_p.wav' if 0 else 'pre76.wav',mixd,SR,subtype='FLOAT');I,_=lufs('pre76.wav');g=-13.2-I
def limit(x,th):
    u=resample_poly(x,4,1,axis=0);p=np.abs(u).max(1).reshape(-1,4).max(1)[:len(x)];from scipy.ndimage import minimum_filter1d,uniform_filter1d
    gr=np.minimum(1,th/(p+1e-9));gr=minimum_filter1d(gr,241);gr=uniform_filter1d(gr,241);r=np.empty_like(gr);v=1.;a=np.exp(-1/(.06*SR))
    for i in range(len(gr)):v=min(gr[i],1-(1-v)*a);r[i]=v
    return x*uniform_filter1d(r,97)[:,None]
y=limit(mixd*10**(g/20),10**(-1.7/20));f=int(.42*SR);y[-f:]*=np.linspace(1,0,f)[:,None]**1.3;sf.write('master76.wav',y,SR,subtype='PCM_24');print('master LUFS, peak',lufs('master76.wav'),'gain',round(g,1),'sfx',len(LOG))
print([round(20*np.log10(np.sqrt((y[i*SR:(i+1)*SR]**2).mean())+1e-6)) for i in range(76)])
print('vo/bed dB',[(t_,round(20*np.log10(np.sqrt((VO[int(t_*SR):int((t_+.9)*SR)]**2).mean())*1.35/np.sqrt(((mus*.69+fx*.63)[int(t_*SR):int((t_+.9)*SR)]**2).mean())),1)) for t_ in(.6,2.,42.05,46.7,50.8,53.2,64.9,68.2,69.5)]);print('sfx',[round(20*np.log10(np.sqrt((fx[i*SR:(i+1)*SR]**2).mean())+1e-6)) for i in range(76)]);print('mus',[round(20*np.log10(np.sqrt((mus[i*SR:(i+1)*SR]**2).mean())+1e-6)) for i in range(76)])
