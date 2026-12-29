"""the embroidered rose (second version) sewn on plain clothes of real people. Only the cloth changes: print off, rose on, cords back on top.
writes cut/rv-NAME_c.png (photo), _i.png (outline) and tex/rv-NAME_t.png (thread direction in photo pixels, for the moving shine)"""
import cv2,numpy as np,math,sys
from eng import S,T
C=S+'/assets/ppl/cut/'
#        photo, factor, art, art units -> share of photo height, where the rose's heart (0,.46) goes (photo px), turn, squeeze across
J=dict(hood=('goku-dragon-warrior-hoodie_2',3,'chest',.0905,(263.5,314),-1.5,.95),tee=('balance_1',3,'std',.0530,(381,289),3.,.94),shirt=('shirt-maroon',1.4,'climb',.0545,(690,560),1.5,.97),jacket=('jacket-teal',1.4,'pocket',.0415,(722,474),2.,.97))
OLD=dict(hood=(190,240,376,372),tee=(340,258,416,294))
def plain(n,a,rng):
    """take the old print out (same way as roses.py)"""
    if n not in OLD:return a
    h,w=a.shape[:2];x0,y0,x1,y1=OLD[n];p=a[y0:y1,x0:x1].astype('f4');bg=np.median(a[y0-6:y0,x0:x1].reshape(-1,3),0) if n=='tee' else np.median(p.reshape(-1,3)[p.reshape(-1,3).max(1)<60],0);d=np.abs(p-bg).max(2);M=np.zeros((h,w),'u1');M[y0:y1,x0:x1]=cv2.dilate((d>(26 if n=='tee' else 22)).astype('u1'),np.ones((9,9)));M=cv2.dilate(M,np.ones((7,7)))
    if n=='hood':M[:]=0;cv2.ellipse(M,(283,304),(96,58),-12,0,360,1,-1)
    u=a.astype('f4')*(1-M[...,None]);v=(1-M).astype('f4');b=np.zeros_like(u);d=np.zeros((h,w),'f4')
    for sg in(3,7,15,30,60):g=cv2.GaussianBlur(v,(0,0),sg);c_=cv2.GaussianBlur(u,(0,0),sg)/np.maximum(g,1e-4)[...,None];q_=np.clip((g-.18)/.2,0,1)*(1-d);b+=c_*q_[...,None];d+=q_
    b/=np.maximum(d,1e-3)[...,None];s=cv2.GaussianBlur(b,(0,0),4);k=cv2.GaussianBlur(M.astype('f4'),(0,0),1.6)[...,None];A=a.astype('f4');t=A-cv2.GaussianBlur(A,(0,0),3);tx=cv2.GaussianBlur(rng.normal(0,3.4,(h,w,1)).astype('f4'),(0,0),.7)[...,None] if n=='hood' else np.roll(t,-(y1-y0),0)
    o=A*(1-k)+(s+np.clip(tx,-9,9))*k
    if n=='hood':   # black cloth: no colour of the old print may stay behind; one bright speck on the pocket goes
        z=np.zeros((h,w),'f4');cv2.ellipse(z,(283,304),(118,80),-12,0,360,1,-1);z=cv2.GaussianBlur(z,(0,0),7)[...,None];ref=a[395:410,200:260].reshape(-1,3).astype('f4').mean(0);o=o*(1-z)+(o.min(2,keepdims=True)*.6+o.mean(2,keepdims=True)*.4)*ref/ref.mean()*z;q=o[452:476,282:298];q[:]=q*0+cv2.GaussianBlur(o,(0,0),5)[452:476,282:298]*.5+o[452:476,264:280]*.5
    return o.clip(0,255).astype('u1')
def folds(A,H):
    """light on the cloth (1 = average) and how far a fold pushes the stitches sideways"""
    g=cv2.cvtColor(A.clip(0,255).astype('u1'),cv2.COLOR_BGR2GRAY).astype('f4');L=cv2.GaussianBlur(g,(0,0),H*.0042);B=cv2.GaussianBlur(g,(0,0),H*.05);r=(L+9)/(B+9);G=cv2.GaussianBlur(g,(0,0),H*.007);gy,gx=np.gradient(G/(B+9));return r,gx*H,gy*H
def pucker(m,H,rng,s=.010):
    """small radial gathers where the thread pulls the cloth: a height field, 0 far away"""
    d,l=cv2.distanceTransformWithLabels((m<.5).astype('u1'),cv2.DIST_L2,5,labelType=cv2.DIST_LABEL_PIXEL);h,w=m.shape;ys,xs=np.where(m>=.5);n=cv2.GaussianBlur(rng.normal(0,1,(h,w)).astype('f4'),(0,0),H*.0042);n/=n.std()+1e-6;val=np.zeros(l.max()+1,'f4');val[l[ys,xs]]=n[ys,xs];r=cv2.GaussianBlur(val[l],(0,0),H*.0008);x=d/(H*s);return -np.exp(-x*.9)*1.3+.55*r*np.exp(-((x-.9)/.95)**2),d
def cord(A,x0,ys,xe,ye,K,H,lean):
    """hoodie cord laid back over the embroidery: its own upper part carried on to the metal tip. x0,ys clean start; xe,ye end (photo px)"""
    h,w=A.shape[:2];n=int((ye-ys)*K);hw=int(4.6*K);src=[];y0=int((ys-46)*K);L=int(44*K)
    row=lambda y:x0*K   # centre of the clean part
    P=np.stack([A[y,int(round(row(y)))-hw:int(round(row(y)))+hw+1] for y in range(y0,y0+L)]);bgc=np.median(np.concatenate([P[:,:3],P[:,-3:]],1),axis=1,keepdims=True);prof=np.clip(1-np.abs(np.arange(-hw,hw+1))/(2.75*K),-1,1);a=np.clip(prof*3.2,0,1)
    P=P-P.mean((0,1),keepdims=True);k=np.concatenate([np.arange(L),np.arange(L)[::-1]]);xx=np.arange(-hw,hw+1)/(2.75*K);rnd=np.sqrt(np.clip(1-xx**2,0,1))
    for i in range(n):
        u=i/n;y=int(ys*K)+i;cx=(x0*(1-u)+xe*u+lean*math.sin(u*math.pi))*K;ci=int(round(cx));tip=i>n-int(7.5*K);fade=min(1.,i/(8*K));wv=.5+.5*np.sin(i*.9+np.arange(-hw,hw+1)*1.1)*.5
        base=np.array([33,31,32.])*(.50+.95*rnd[:,None]*(.72+.42*np.clip(-xx+.35,0,1)[:,None]))+(wv[:,None]-.5)*11+P[k[i%len(k)]]*.35
        if tip:base=np.array([92,94,98.])*(.30+1.05*(np.exp(-((xx+.32)/.30)**2))[:,None]);
        aa=(a*(1 if not tip or i<n-3 else (n-i)/3))[:,None]*fade;s=slice(ci-hw,ci+hw+1);A[y,s]=A[y,s]*(1-aa)+base.clip(0,255)*aa
    return A
def cordmask(sh,x0,ys,xe,ye,c_,K):
    m=np.zeros(sh,'f4');n=int((ye-ys)*K)
    for i in range(n):u=i/n;cx=(x0*(1-u)+xe*u+c_*math.sin(u*math.pi))*K;m[int(ys*K)+i,int(cx-2.6*K):int(cx+2.6*K)]=1
    return m
CORDS=[(225.3,254,225.6,339,.3),(300.9,234,300.4,313,-1.0)]
def pocket(A,K):
    """a stitched mouth for the chest pocket, borrowed from its own lower seam"""
    f=lambda v:int(round(v*K));x0,x1=f(655),f(778);ys0,ys1=f(686),f(706);y=f(546);p=A[ys0:ys1,x0:x1].copy();p=p-cv2.GaussianBlur(p,(0,0),K*9);b=cv2.GaussianBlur(A[y:y+ys1-ys0,x0:x1],(0,0),K*2.);t=A[y:y+ys1-ys0,x0:x1]-b;h,w=p.shape[:2];yy=np.minimum(np.arange(h),np.arange(h)[::-1])/(K*4.);xx=np.minimum(np.arange(w),np.arange(w)[::-1])/(K*5.);k=np.clip(yy,0,1)[:,None,None]*np.clip(xx,0,1)[None,:,None];A[y:y+h,x0:x1]=A[y:y+h,x0:x1]*(1-k)+(b+t*.6+p*1.35)*k;z=np.zeros(A.shape[:2],'f4');cv2.line(z,(f(657),f(551.5)),(f(777),f(550)),1.,int(K*1.5));z2=np.roll(z,int(K*2.2),0);A*=(1-.50*cv2.GaussianBlur(z,(0,0),K*.75))[...,None];A*=(1+.16*cv2.GaussianBlur(z2,(0,0),K*.7))[...,None];return A
HAIR=dict(shirt=(.375,(22,20,24),(.10,.80)),tee=(.27,(26,22,22),(.22,.78)))   # down to this height, hair colour (BGR), wall noise .. solid
def hair_plain(n,A,M):
    """plain wall behind dark hair: outline strand by strand from the light of the wall, the wall's light taken out of the strands"""
    yb,F,(lo,hi)=HAIR[n];H,W=A.shape[:2];o=(M<6).astype('f4');o=cv2.erode(o,np.ones((15,15)));g=cv2.GaussianBlur(o,(0,0),H*.03);B=cv2.GaussianBlur(A*o[...,None],(0,0),H*.03)/np.maximum(g,1e-4)[...,None];F=np.array(F,'f4')
    raw=((B-A)/np.maximum(B-F,25)).mean(2);al=np.clip((raw-lo)/(hi-lo),0,1);near=cv2.GaussianBlur(cv2.dilate((M>70).astype('f4'),cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(int(H*.022)|1,)*2)),(0,0),H*.004);core=cv2.GaussianBlur(cv2.erode((M>235).astype('u1'),cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(int(H*.011)|1,)*2)).astype('f4'),(0,0),H*.0016)
    hsv=cv2.cvtColor(A.clip(0,255).astype('u1'),cv2.COLOR_BGR2HSV).astype('f4');skin=np.clip((hsv[...,1]-70)/40,0,1)*np.clip((hsv[...,2]-80)/40,0,1);skin=cv2.GaussianBlur(skin,(0,0),H*.002)*(M/255.);z=np.clip((yb-np.arange(H)/H)/.02,0,1)[:,None]*(1-skin)
    m=np.maximum(al*near,core);M2=M/255.*(1-z)+m*z;q=np.clip(al,.10,1)[...,None];c=np.clip((A-(1-q)*B)/q,0,255);k=np.clip((.97-al)/.35,0,1)[...,None];c=c*(1-k)+(F*.8+c.clip(0,70)*.35)*k;zz=(z*(1-core))[...,None];return A*(1-zz)+c*zz,(M2*255).clip(0,255)
def dress(n,out=True):
    f,K,kind,sc_,(px,py),rot,sq=J[n];rng=np.random.default_rng(3);a0=cv2.imread(C+f+'_c.png');m=cv2.imread(C+f+'_i.png',0);a=plain(n,a0,rng);h,w=a.shape[:2]
    A=cv2.resize(a,None,fx=K,fy=K,interpolation=cv2.INTER_LANCZOS4).astype('f4');A+=(.5 if K>2 else .15)*(A-cv2.GaussianBlur(A,(0,0),2.2 if K>2 else 1.2));A=A.clip(0,255);H,W=A.shape[:2]
    if n=='jacket':A=pocket(A,K)
    art=cv2.imread(T+f'/rv_{kind}.png',-1).astype('f4')/255.;tan=cv2.imread(T+f'/rv_{kind}_t.png').astype('f4')/255.;bx=np.load(T+f'/rv_{kind}_box.npy');AS=330.
    r_,gx,gy=folds(A,H);u=sc_*H;ca,sa=math.cos(math.radians(rot)),math.sin(math.radians(rot));Y,X=np.mgrid[:H,:W].astype('f4')
    amp=.0075 if n!='hood' else .005
    X2=X+np.clip(gx*amp*H*.10,-H*.004,H*.004);Y2=Y+np.clip(gy*amp*H*.10,-H*.004,H*.004);dx=(X2-px*K)/u;dy=-(Y2-py*K)/u;ax=(dx*ca+dy*sa)/sq;ay=-dx*sa+dy*ca+.46   # photo -> art units
    sx=((ax-bx[0])*AS).astype('f4');sy=((bx[3]-ay)*AS).astype('f4');q=art.copy();q[...,:3]*=q[...,3:];sg=max(.1,.40*AS/u);q=cv2.GaussianBlur(q,(0,0),sg);z=cv2.remap(q,sx,sy,cv2.INTER_LINEAR,borderMode=cv2.BORDER_CONSTANT);tz=cv2.remap(cv2.GaussianBlur(tan,(0,0),sg),sx,sy,cv2.INTER_LINEAR,borderMode=cv2.BORDER_CONSTANT)
    if n=='jacket':cutk=1/(1+np.exp((Y-(551.*K+.6*(X-718*K)*0))/.9));z*=cutk[...,None];tz*=cutk[...,None]
    al=z[...,3];hf,d=pucker(al,H,rng);py_,px_=np.gradient(hf*H*.0036);ps=np.clip(1-(px_*.62+py_*.78)*dict(hood=.75,tee=.16,shirt=.40,jacket=.30)[n],.72,dict(hood=1.35,tee=1.03,shirt=1.16,jacket=1.12)[n])   # light from the upper left
    ca_=cv2.GaussianBlur(al,(0,0),H*.0022);da=cv2.warpAffine(cv2.GaussianBlur(al,(0,0),H*.0034),np.float32([[1,0,H*.0026],[0,1,H*.0042]]),(W,H));sh=1-(.62 if n in('hood','shirt') else .46)*np.clip(da*.75+ca_*.35,0,1)
    A=A*ps[...,None]*sh[...,None]
    li=np.clip(1+(r_-1)*(1.5 if n!='hood' else 1.0),.70,1.18);col=z[...,:3]*255.;hp=col-cv2.GaussianBlur(col,(0,0),1.6);col=col+.45*hp;gain=dict(hood=.98,tee=1.0,shirt=.97,jacket=.97)[n]
    A=A*(1-al[...,None])+np.clip(col,0,255)*li[...,None]*gain
    if n=='hood':
        cm=sum(cordmask((H,W),*c,K) for c in CORDS).clip(0,1);ss_=cv2.warpAffine(cv2.GaussianBlur(cm,(0,0),K*1.5),np.float32([[1,0,K*1.7],[0,1,K*1.6]]),(W,H));A*=(1-.55*np.clip(ss_,0,1)*al)[...,None]
        for c in CORDS:A=cord(A,c[0],c[1],c[2],c[3],K,H,c[4])
        tz*=(1-cv2.GaussianBlur(cm,(0,0),1.5))[...,None]
    M=cv2.resize(m,(W,H),interpolation=cv2.INTER_CUBIC).astype('f4')
    if n in HAIR:A,M=hair_plain(n,A.clip(0,255).astype('f4'),M)
    if out:
        cv2.imwrite(C+f'rv-{n}_c.png',A.clip(0,255).astype('u1'));cv2.imwrite(C+f'rv-{n}_i.png',M.astype('u1'));ys,xs=np.where(al>.05);b=(max(0,xs.min()-4),max(0,ys.min()-4),min(W,xs.max()+5),min(H,ys.max()+5));cv2.imwrite(T+f'/rv-{n}_t.png',(tz[b[1]:b[3],b[0]:b[2]]*255).clip(0,255).astype('u1'));np.save(T+f'/rv-{n}_tb.npy',np.array([b[0]/W,b[1]/H,b[2]/W,b[3]/H]));print(n,W,H,b,[round((b[0]+b[2])/2/W,4),round((b[1]+b[3])/2/H,4)],'heart',round(px/w,4),round(py/h,4),flush=True)
    return A,M
if __name__=='__main__':
    import ppl
    for n in sys.argv[1:] or list(J):
        A,M=dress(n);H,W=A.shape[:2];_,K,_,sc_,(px,py),_,_=J[n];x=int(px*K);y=int(py*K);k=int(.27*H);z=A[max(0,y-k):y+k+int(.06*H),max(0,x-k):x+k].clip(0,255);cv2.imwrite(f'../out/rv/d_{n}.jpg',cv2.resize(z,(int(z.shape[1]*1000/z.shape[0]),1000),interpolation=cv2.INTER_AREA))
        q=ppl.cutimg('rv-'+n);np.savez(T+f'/ppl_rv-{n}.npz',a=q);bg=np.array(dict(hood=(20,168,181),tee=(242,127,180),shirt=(240,165,58),jacket=(255,84,20))[n]);v=q[...,:3]*(q[...,3:]/255.)+bg*(1-q[...,3:]/255.);cv2.imwrite(f'../out/rv/c_{n}.jpg',cv2.resize(v,(int(v.shape[1]*1000/v.shape[0]),1000),interpolation=cv2.INTER_AREA)[...,::-1])
