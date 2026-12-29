"""battle artwork, third pass: three real photos of the same print (gold, blue, grey shirt) registered on each other and fused, so that lines and faces come from what all three agree on"""
import cv2,numpy as np,sys
S='/tmp/claude-0/s/605899061506/scratchpad/';T=S+'tex'
p=cv2.imread(T+'/p_gold.png',-1);h,w=p.shape[:2];al=p[...,3].astype('f4')/255.;pg=cv2.cvtColor((p[...,:3]*al[...,None]).clip(0,255).astype('u1'),cv2.COLOR_BGR2GRAY)
sf=cv2.SIFT_create(12000,contrastThreshold=.012);kp,dp=sf.detectAndCompute(pg,None);cl=cv2.createCLAHE(3.,(10,10));e=lambda x:cl.apply(cv2.GaussianBlur(x,(0,0),1.6))
K=2;W2,H2=w*K,h*K;yy,xx=np.mgrid[0:H2,0:W2].astype('f4')
def raw(k):
    b={0:(.215,.27,.76,.88),2:(.255,.12,.885,.885),4:(.29,.27,.80,.87)}[k];a=cv2.imread(S+f'assets/ppl/orig/saragarhi-1897_{k}.png');H_,W_=a.shape[:2];a=a[int(b[1]*H_):int(b[3]*H_),int(b[0]*W_):int(b[2]*W_)];return cv2.resize(a,None,fx=4,fy=4,interpolation=cv2.INTER_LANCZOS4).max(2)
def reg(g,ref=None,also=()):
    ka,da=sf.detectAndCompute(cv2.resize(g,None,fx=.75,fy=.75,interpolation=cv2.INTER_AREA),None);m=[x for x,y in cv2.BFMatcher().knnMatch(da,dp,k=2) if x.distance<.78*y.distance];P=np.float32([ka[x.queryIdx].pt for x in m])/.75;Q=np.float32([kp[x.trainIdx].pt for x in m]);H,k=cv2.findHomography(P,Q,cv2.RANSAC,7.);wg=cv2.warpPerspective(g,H,(w,h),flags=cv2.INTER_AREA)
    d=cv2.DISOpticalFlow_create(cv2.DISOPTICAL_FLOW_PRESET_MEDIUM);d.setFinestScale(0);d.setVariationalRefinementAlpha(30.);R_=pg if ref is None else ref
    f=d.calc(e(R_),e(wg),None);f=np.dstack([cv2.GaussianBlur(cv2.medianBlur(f[...,i],5),(0,0),7) for i in(0,1)]);print(g.shape,int(k.sum()),'flow',np.abs(f).mean().round(1),np.abs(f).max().round(1),flush=True)
    f2=cv2.resize(f,(W2,H2),interpolation=cv2.INTER_CUBIC);qx=(xx+.5)/K-.5+f2[...,0];qy=(yy+.5)/K-.5+f2[...,1];Hi=np.linalg.inv(H);z=Hi[2,0]*qx+Hi[2,1]*qy+Hi[2,2];mx,my=((Hi[0,0]*qx+Hi[0,1]*qy+Hi[0,2])/z).astype('f4'),((Hi[1,0]*qx+Hi[1,1]*qy+Hi[1,2])/z).astype('f4')
    return [cv2.remap(q,mx,my,cv2.INTER_CUBIC,borderMode=cv2.BORDER_REPLICATE).astype('f4') for q in (g,)+tuple(also)]
A={k:cv2.imread(S+f'assets/ppl/art_{k}.png').max(2) for k in(4,2,0)}
V={};U={};V[4],U[4]=reg(A[4],None,(raw(4),));ref=cv2.resize(V[4].clip(0,255).astype('u1'),(w,h),interpolation=cv2.INTER_AREA)
for k in(2,0):V[k],U[k]=reg(A[k],ref,(raw(k),))
def nrm(v):
    r=v[1250:2100,200:1900];lo,hi=np.percentile(r,(4,99.4));return np.clip((v-lo)/(hi-lo),0,1.15)
V={k:nrm(v) for k,v in V.items()};U={k:nrm(v) for k,v in U.items()};np.savez(S+'w_h2/reg.npz',**{f'v{k}':v.astype('f4') for k,v in V.items()},**{f'u{k}':v.astype('f4') for k,v in U.items()})
M=(U[4]+U[2]+U[0])/3;G=cv2.GaussianBlur
def sharp(m):
    for s_,a in((5.,.9),(2.6,.9)):m=m+a*(m-G(m,(0,0),s_))
    return m
cr=lambda v,x,y,a,b:(v[y:y+b,x:x+a]*255).clip(0,255).astype('u1')
X=[V[4],sharp(M),sharp(M)*.5+V[4]*.25+V[2]*.15+V[0]*.10]
cv2.imwrite(S+'out/h2_r.jpg',np.vstack([np.hstack([cr(v,x,y,640,480) for v in X]) for x,y in((440,1230),(1080,1500),(0,1500))]))
