"""Saragarhi photos: clean open mattes (<name>_f.png) from the 3x BiRefNet pass, and a sharper print for _2 and _4 (<name>_s.png; only the printed area, skin and hair keep the photo's own pixels)"""
import cv2,numpy as np
S='/tmp/claude-0/s/605899061506/scratchpad/';C=S+'assets/ppl/cut/'
for k in(0,2,4):
    m=cv2.imread(S+f'w_h2/saragarhi-1897_{k}_biref.png',0).astype('f4')/255.;m=cv2.GaussianBlur(m,(0,0),1.3);m=np.clip((m-.52)/.42,0,1)   # about a pixel of the old photo further in
    cv2.imwrite(C+f'saragarhi-1897_{k}_f.png',(m*255).round().astype('u1'))
for k,b,(xa,xb) in((2,(.255,.12,.885,.885),(.262,.792)),(4,(.29,.27,.80,.87),(.293,.792))):
    p=cv2.imread(S+f'assets/ppl/orig/saragarhi-1897_{k}.png');h,w=p.shape[:2];x0,y0,x1,y1=int(b[0]*w),int(b[1]*h),int(b[2]*w),int(b[3]*h);A=cv2.imread(S+f'assets/ppl/art_{k}.png').astype('f4');print(k,A.shape,(x1-x0)*4,(y1-y0)*4)
    H,W=h*4,w*4;L=cv2.resize(p,(W,H),interpolation=cv2.INTER_LANCZOS4).astype('f4');L+=.35*(L-cv2.GaussianBlur(L,(0,0),3.2));o=L.copy();Y,X=np.mgrid[0:H,0:W].astype('f4');X/=W;Y/=H
    f=lambda v:np.clip(v/.012,0,1);M=f(X-xa)*f(xb-X)*f(Y-b[1]-.004)*f(b[3]-.004-Y);M=(M*M*(3-2*M))[...,None]
    y=y0*4;x=x0*4;Q=L.copy();Q[y:y+A.shape[0],x:x+A.shape[1]]=A;d=(cv2.GaussianBlur(L,(0,0),14)-cv2.GaussianBlur(Q,(0,0),14))   # keep the photo's own tones
    o=L*(1-M)+(Q*.86+L*.14+d*.8)*M;cv2.imwrite(C+f'saragarhi-1897_{k}_s.png',o.clip(0,255).astype('u1'))
