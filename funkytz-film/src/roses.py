"""plain clothes + the embroidered rose from the film: only the print on the cloth changes"""
import cv2,numpy as np
from eng import S,T
C=S+'/assets/ppl/cut/';rose=cv2.imread(T+'/rose2.png',-1).astype('f4');ys,xs=np.where(rose[...,3]>30);rose=rose[ys.min():ys.max()+1,xs.min():xs.max()+1];ra=rose.shape[0]/rose.shape[1]
#      photo, factor, old print box (x0,y0,x1,y1), rose centre (share of w,h), rose width / photo height
J=dict(hood=('goku-dragon-warrior-hoodie_2',3,(190,240,376,372),(262/574.,.590),.215/1.38),tee=('balance_1',3,(340,258,416,294),(303/655.,.580),.215/1.38),shirt=('shirt-maroon',1.4,None,(.6015,.515),.215/1.5),jacket=('jacket-teal',1.4,None,(.6165,.520),.215/1.5))
if __name__=='__main__':
    o=[];rng=np.random.default_rng(3)
    for n,(f,K,bx,(cx,cy),rw) in J.items():
        a=cv2.imread(C+f+'_c.png');m=cv2.imread(C+f+'_i.png',0);h,w=a.shape[:2]
        if bx:
            x0,y0,x1,y1=bx;p=a[y0:y1,x0:x1].astype('f4');bg=np.median(a[y0-6:y0,x0:x1].reshape(-1,3),0) if n=='tee' else np.median(p.reshape(-1,3)[p.reshape(-1,3).max(1)<60],0)
            d=np.abs(p-bg).max(2);M=np.zeros((h,w),'u1');M[y0:y1,x0:x1]=cv2.dilate((d>(26 if n=='tee' else 22)).astype('u1'),np.ones((9,9)));M=cv2.dilate(M,np.ones((7,7)));
            if n=='hood':M[:]=0;cv2.ellipse(M,(283,304),(96,58),-12,0,360,1,-1)
            u=a.astype('f4')*(1-M[...,None]);v=(1-M).astype('f4');b=np.zeros_like(u);d=np.zeros((h,w),'f4')
            for sg in(3,7,15,30,60):g=cv2.GaussianBlur(v,(0,0),sg);c_=cv2.GaussianBlur(u,(0,0),sg)/np.maximum(g,1e-4)[...,None];q_=np.clip((g-.18)/.2,0,1)*(1-d);b+=c_*q_[...,None];d+=q_
            b/=np.maximum(d,1e-3)[...,None];b=cv2.GaussianBlur(b,(0,0),4);s=b;k=cv2.GaussianBlur(M.astype('f4'),(0,0),1.6)[...,None];b=a.astype('f4')*(1-0)*1.;t=a.astype('f4')-cv2.GaussianBlur(a.astype('f4'),(0,0),3);tx=cv2.GaussianBlur(rng.normal(0,3.4,(h,w,1)).astype('f4'),(0,0),.7)[...,None] if n=='hood' else None;sh=(0,-(y1-y0)) if n=='tee' else (0,(y1-y0));tx=tx if n=='hood' else np.roll(t,sh[1],0)  # weave borrowed from just above / below
            a=(b*(1-k)+(s+np.clip(tx,-9,9))*k).clip(0,255).astype('u1')
        A=cv2.resize(a,None,fx=K,fy=K,interpolation=cv2.INTER_LANCZOS4).astype('f4');A+=(.5 if K>2 else .15)*(A-cv2.GaussianBlur(A,(0,0),2.2 if K>2 else 1.2));H,W=A.shape[:2]
        W0=rw*H;k=W0/rose.shape[1];R=np.array([[k,0,cx*W-W0/2],[0,k,cy*H-W0*ra/2]]);q=rose.copy();q[...,:3]*=q[...,3:]/255.;z=cv2.warpAffine(cv2.GaussianBlur(q,(0,0),max(.1,.42/k)),R,(W,H));al=z[...,3:]/255.
        L=cv2.GaussianBlur(cv2.cvtColor(A.clip(0,255).astype('u1'),cv2.COLOR_BGR2GRAY).astype('f4'),(0,0),H*.004);L0=cv2.GaussianBlur(L,(0,0),H*.06);sd=np.clip(1+(.9 if n!='hood' else .5)*(L-L0)/(L0+12),.80,1.14)[...,None]
        dr=cv2.warpAffine(cv2.GaussianBlur(q[...,3],(0,0),8),R+np.array([[0,0,H*.002],[0,0,H*.004]]),(W,H))[...,None]/255.;A=A*(1-.38*dr);A=A*(1-al)+z[...,:3]*sd*.97
        cv2.imwrite(C+f'rose-{n}_c.png',A.clip(0,255).astype('u1'));cv2.imwrite(C+f'rose-{n}_i.png',cv2.resize(m,(W,H),interpolation=cv2.INTER_CUBIC));t=A.clip(0,255);kk=900/H;t=cv2.resize(t,(int(W*kk),900),interpolation=cv2.INTER_AREA);o.append(t[:,max(0,(t.shape[1]-760)//2):][:,:760])
    print(ra,[x.shape for x in o]);cv2.imwrite('../out/roses.jpg',np.vstack([np.hstack(o[:2]),np.hstack(o[2:])]))
