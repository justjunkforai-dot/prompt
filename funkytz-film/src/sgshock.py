"""ink-crisp edges without halos: coherence shock filter on the flat print (faces keep their drawing, soft ramps between light and dark become clean strokes). w_h2/fused3.npy -> w_h2/fused4.npy at 3x"""
import cv2,numpy as np
S='/tmp/claude-0/s/605899061506/scratchpad/';G=lambda a,s:cv2.GaussianBlur(a,(0,0),s)
def shock(u,it,sg,st,dt=.35):
    for _ in range(it):
        v=G(u,sg);gx=cv2.Sobel(v,cv2.CV_32F,1,0,ksize=3)/8;gy=cv2.Sobel(v,cv2.CV_32F,0,1,ksize=3)/8
        J=[G(q,st) for q in(gx*gx,gx*gy,gy*gy)];th=.5*np.arctan2(2*J[1],J[0]-J[2]);c,s=np.cos(th),np.sin(th)   # across the stroke
        xx=cv2.Sobel(v,cv2.CV_32F,2,0,ksize=3)/4;yy=cv2.Sobel(v,cv2.CV_32F,0,2,ksize=3)/4;xy=cv2.Sobel(v,cv2.CV_32F,1,1,ksize=3)/4;w=c*c*xx+2*c*s*xy+s*s*yy
        k=np.ones((3,3),'u1');k[0,0]=k[0,2]=k[2,0]=k[2,2]=0;D=cv2.dilate(u,k)-u;E=u-cv2.erode(u,k);t=np.tanh(w*260.);u=u+dt*np.where(t<0,-t*D,-t*E)
    return u
if __name__=='__main__':
    n=np.load(S+'w_h2/fused3.npy');K=1.5;a=cv2.resize(n,None,fx=K,fy=K,interpolation=cv2.INTER_CUBIC).clip(0,1.1);b=shock(a,9,2.0,4.);b=G(b,.7);o=a*.30+b*.70+.35*(a-G(a,2.2));Y,X=np.mgrid[0:a.shape[0],0:a.shape[1]].astype('f4')/(2*K);fm=np.zeros_like(a)   # faces keep the print's own softness
    for x,y,r in((338,722,44),(145,868,40),(62,905,34),(532,884,36),(640,880,46),(720,882,30),(785,880,42),(874,892,32),(955,892,40)):fm=np.maximum(fm,np.exp(-(((X-x)**2+(Y-y)**2)/r**2)**2))
    fm=fm[...,None][...,0]*.72;o=(o*(1-fm)+a*fm).clip(0,1.1).astype('f4');np.save(S+'w_h2/fused4.npy',cv2.resize(o,(n.shape[1],n.shape[0]),interpolation=cv2.INTER_AREA))
    c=lambda q,x,y:(np.clip(q[y:y+720,x:x+1000]/.95,0,1)**.9*255).astype('u1');cv2.imwrite(S+'out/h2_t.jpg',np.vstack([np.hstack([c(q,x,y) for q in(a,o)]) for x,y in((620,1880),(1500,2370))]))
