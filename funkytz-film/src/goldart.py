"""battle artwork rebuilt from the real print (faces readable), registered to the 3d layer masks of p_gold; 2x size"""
import cv2,numpy as np,sys
S='/tmp/claude-0/s/605899061506/scratchpad/';sys.path.insert(0,S+'bl')
T=S+'tex' if 0 else __import__('eng').T
p=cv2.imread(T+'/p_gold.png',-1);h,w=p.shape[:2];al=p[...,3].astype('f4')/255.;pc=p[...,:3].astype('f4')*al[...,None];pg=pc.clip(0,255).astype('u1');pg=cv2.cvtColor(pg,cv2.COLOR_BGR2GRAY)
sf=cv2.SIFT_create(9000,contrastThreshold=.015);kp,dp=sf.detectAndCompute(pg,None);cl=cv2.createCLAHE(3.,(10,10));e=lambda x:cl.apply(cv2.GaussianBlur(x,(0,0),1.6))
K=2;W2,H2=w*K,h*K;yy,xx=np.mgrid[0:H2,0:W2].astype('f4')
def reg(g):
    ka,da=sf.detectAndCompute(g,None);m=[x for x,y in cv2.BFMatcher().knnMatch(da,dp,k=2) if x.distance<.78*y.distance];P=np.float32([ka[x.queryIdx].pt for x in m]);Q=np.float32([kp[x.trainIdx].pt for x in m]);H,k=cv2.findHomography(P,Q,cv2.RANSAC,7.);wg=cv2.warpPerspective(g,H,(w,h))
    d=cv2.DISOpticalFlow_create(cv2.DISOPTICAL_FLOW_PRESET_MEDIUM);d.setFinestScale(1);d.setVariationalRefinementAlpha(40.);f=d.calc(e(pg),e(wg),None);f=np.dstack([cv2.GaussianBlur(cv2.medianBlur(f[...,i],5),(0,0),11) for i in(0,1)]);print(g.shape,int(k.sum()),'flow',np.abs(f).mean().round(1),np.abs(f).max().round(1),flush=True)
    f2=cv2.resize(f,(W2,H2),interpolation=cv2.INTER_CUBIC);qx=(xx+.5)/K-.5+f2[...,0];qy=(yy+.5)/K-.5+f2[...,1];Hi=np.linalg.inv(H);z=Hi[2,0]*qx+Hi[2,1]*qy+Hi[2,2];return ((Hi[0,0]*qx+Hi[0,1]*qy+Hi[0,2])/z).astype('f4'),((Hi[1,0]*qx+Hi[1,1]*qy+Hi[1,2])/z).astype('f4')
b=(.23,.16,.77,.89);cr=lambda a:a[int(b[1]*a.shape[0]):int(b[3]*a.shape[0]),int(b[0]*a.shape[1]):int(b[2]*a.shape[1])]
a=cr(cv2.imread(S+'assets/ppl/orig/saragarhi-1897_0.png')).max(2);z_=cr(cv2.imread(S+'assets/ppl/cut/saragarhi-1897_0_s.png')).max(2);a=cv2.resize(a,None,fx=4,fy=4,interpolation=cv2.INTER_LANCZOS4);z_=cv2.resize(z_,(a.shape[1],a.shape[0]),interpolation=cv2.INTER_CUBIC);a=(a*.55+z_*.45).clip(0,255).astype('u1')
mx,my=reg(a);v=cv2.remap(a,mx,my,cv2.INTER_CUBIC,borderMode=cv2.BORDER_REPLICATE).astype('f4');lo,hi=np.percentile(v[1250:2200,150:1950],(4,99.3));n=(v-lo)/(hi-lo)
o=cv2.resize(pg,(W2,H2),interpolation=cv2.INTER_CUBIC).astype('f4')
# tone: the print's own range, shadows opened, then the gold ramp of the artwork
n=np.clip(n,0,1.1)**.66;s1=n-cv2.GaussianBlur(n,(0,0),3.4);s2=n-cv2.GaussianBlur(n,(0,0),12.);n=np.clip(n+s1*.38,0,1.1)
# fine grain of the sharper old file on walls and cloth, never on faces
hf=(o-cv2.GaussianBlur(o,(0,0),2.4))/255.;sm=np.clip(cv2.GaussianBlur(np.abs(hf),(0,0),12)*14,0,1);yy2=np.clip((1560-yy)/200,0,1);n=np.clip(n+hf*.55*yy2,0,1.1)
ramp=np.array([[8,6,10],[34,20,30],[40,62,120],[62,120,200],[110,176,240],[176,226,255.]]);kx=np.array([0,.14,.38,.62,.84,1.1]);c=np.dstack([np.interp(n,kx,ramp[:,i]) for i in range(3)])
u=cv2.GaussianBlur(c,(0,0),1.6);c=np.clip(c+(c-u)*.35,0,255)
A=cv2.resize(p[...,3],(W2,H2),interpolation=cv2.INTER_CUBIC);A=np.maximum(A.astype('f4'),255*np.clip((yy-1240)/120,0,1)*np.clip(n*4,0,1))
cv2.imwrite(T+'/p_gold2.png',np.dstack([c,A]).clip(0,255).astype('u1'))
v=c[1180:2364,200:2128].astype('u1');cv2.imwrite(S+'out/pg.jpg',np.vstack([cv2.resize(v,None,fx=.8,fy=.8,interpolation=cv2.INTER_AREA)]),[1,92])
r=cv2.resize(n,(w,h),interpolation=cv2.INTER_AREA);cv2.imwrite(S+'out/reg.jpg',np.dstack([(r*255).clip(0,255),pg,(r*255).clip(0,255)]).astype('u1')[430:])
