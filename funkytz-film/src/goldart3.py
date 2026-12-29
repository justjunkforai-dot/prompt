"""fuse the three registered photos: true detail from their average (deconvolved), edge crispness from the enlarged grey print, faces only from the average"""
import cv2,numpy as np
S='/tmp/claude-0/s/605899061506/scratchpad/';T=S+'tex';z=np.load(S+'w_h2/reg.npz');V={k:z[f'v{k}'] for k in(4,2,0)};U={k:z[f'u{k}'] for k in(4,2,0)};G=lambda a,s:cv2.GaussianBlur(a,(0,0),s);H2,W2=V[4].shape;yy,xx=np.mgrid[0:H2,0:W2].astype('f4')
# same local brightness in all three before averaging
def eq(a,r):
    s=26.;ma,mr=G(a,s),G(r,s);va,vr=np.sqrt(np.maximum(G(a*a,s)-ma*ma,1e-5)),np.sqrt(np.maximum(G(r*r,s)-mr*mr,1e-5));return (a-ma)*np.clip(vr/va,.5,2.)+mr
r0=(U[4]+U[2]+U[0])/3;M=(eq(U[4],r0)*1.2+eq(U[2],r0)*.9+eq(U[0],r0)*1.)/3.1;M=np.clip(M,.004,1.3).astype('f4')
def rl(d,s,n):
    x=d.copy()
    for i in range(n):x=x*G(d/np.maximum(G(x,s),1e-3),s);x=np.clip(x,.002,1.6);x=G(x,.8) if i%4==3 else x
    return x
D=rl(M,4.2,9)
v4=eq(V[4],D);v2=eq(V[2],D);sm=(v4*.62+v2*.38)
# where the enlarged prints disagree with the true average, keep the average
er=G(np.abs(v4-D),5.);tr=np.clip(1-(er-.05)/.13,0,1);tr=G(tr,4.)
F=np.zeros((H2,W2),'f4')
for x,y,a,b in((338,722,44,66),(145,868,36,46),(62,905,34,46),(532,884,30,44),(640,880,44,52),(720,882,30,42),(785,880,40,50),(874,892,28,40),(955,892,36,46)):F=np.maximum(F,np.clip(1.35-np.hypot((xx-2*x)/(2*a),(yy-2*y)/(2*b)),0,.35)/.35)
F=G(F,9.);w4=(.30+.40*tr)*(1-.86*F);n=D*(1-w4)+sm*w4
n=n+.16*(n-G(n,2.2));n=np.clip(n,0,1.25)
np.save(S+'w_h2/fused.npy',n.astype('f4'));cr=lambda v,x,y,a,b:(v[y:y+b,x:x+a]*255).clip(0,255).astype('u1')
if __name__=='__main__':cv2.imwrite(S+'out/h2_r.jpg',np.vstack([np.hstack([cr(v,x,y,640,480) for v in (V[4],D,n)]) for x,y in((440,1230),(1080,1500),(0,1500))]));cv2.imwrite(S+'out/h2_r2.jpg',cv2.resize((n*255).clip(0,255).astype('u1'),None,fx=.62,fy=.62,interpolation=cv2.INTER_AREA))
