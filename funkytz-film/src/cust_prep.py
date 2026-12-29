"""customiser: the plain cream tee of balance_1 (small text off) + a map of the cloth: R = where the tee is, G = its light and folds, B = coarse light"""
import cv2,numpy as np
from eng import S
C=S+'/assets/ppl/cut/';K=3;rng=np.random.default_rng(3)
if __name__=='__main__':
    a=cv2.imread(C+'balance_1_c.png');m=cv2.imread(C+'balance_1_i.png',0);h,w=a.shape[:2]
    # text off: same way as the rose tee
    x0,y0,x1,y1=340,258,416,294;bg=np.median(a[y0-6:y0,x0:x1].reshape(-1,3),0);d=np.abs(a[y0:y1,x0:x1].astype('f4')-bg).max(2);M=np.zeros((h,w),'u1');M[y0:y1,x0:x1]=cv2.dilate((d>22).astype('u1'),np.ones((11,11)))
    u=a.astype('f4')*(1-M[...,None]);v=(1-M).astype('f4');b=np.zeros_like(u);dd=np.zeros((h,w),'f4')
    for sg in(3,7,15,30):g=cv2.GaussianBlur(v,(0,0),sg);c=cv2.GaussianBlur(u,(0,0),sg)/np.maximum(g,1e-4)[...,None];q=np.clip((g-.18)/.2,0,1)*(1-dd);b+=c*q[...,None];dd+=q
    b/=np.maximum(dd,1e-3)[...,None];b=cv2.GaussianBlur(b,(0,0),2.5);t=a.astype('f4')-cv2.GaussianBlur(a.astype('f4'),(0,0),3);tx=np.roll(t,y1-y0,0);k=cv2.GaussianBlur(M.astype('f4'),(0,0),1.4)[...,None];a=(a*(1-k)+(b+np.clip(tx,-9,9))*k).clip(0,255).astype('u1')
    A=cv2.resize(a,None,fx=K,fy=K,interpolation=cv2.INTER_LANCZOS4).astype('f4');A=(A+.5*(A-cv2.GaussianBlur(A,(0,0),2.2))).clip(0,255);H,W=A.shape[:2];mm=cv2.resize(m,(W,H),interpolation=cv2.INTER_CUBIC)
    # the tee: bright, nearly colourless, one piece
    s=cv2.GaussianBlur(a,(0,0),.8);hsv=cv2.cvtColor(s,cv2.COLOR_BGR2HSV).astype('f4');lab=cv2.cvtColor(s,cv2.COLOR_BGR2LAB).astype('f4');sat=hsv[...,1]/255.;val=hsv[...,2]/255.;red=lab[...,1]-128
    sure=((val>.62)&(sat<.17)&(red<5)&(m>200)).astype('u1');sure[:int(h*.27)]=0;n,l,st,_=cv2.connectedComponentsWithStats(cv2.morphologyEx(sure,cv2.MORPH_OPEN,np.ones((3,3))));i=1+np.argmax(st[1:,4]);sure=(l==i).astype('u1')
    no=((red>9)|(sat>.34)|(val<.26)|(m<30)).astype('u1');no[:int(h*.265)]=1;no=cv2.morphologyEx(no,cv2.MORPH_OPEN,np.ones((3,3)))
    gc=np.where(sure>0,cv2.GC_PR_FGD,cv2.GC_PR_BGD).astype('u1');gc[cv2.erode(sure,np.ones((5,5)))>0]=cv2.GC_FGD;gc[(no>0)]=cv2.GC_BGD;far=cv2.dilate(sure,np.ones((15,15)))==0;gc[far]=cv2.GC_BGD
    cv2.grabCut(a,gc,None,np.zeros((1,65)),np.zeros((1,65)),4,cv2.GC_INIT_WITH_MASK);t_=((gc==1)|(gc==3)).astype('u1');t_=cv2.morphologyEx(t_,cv2.MORPH_CLOSE,np.ones((5,5)));n,l,st,_=cv2.connectedComponentsWithStats(t_);t_=(l==1+np.argmax(st[1:,4])).astype('u1')
    T_=np.clip((cv2.GaussianBlur(cv2.resize(t_.astype('f4'),(W,H),interpolation=cv2.INTER_CUBIC),(0,0),2.2)-.30)/.40,0,1)
    L=(cv2.cvtColor(A.astype('u1'),cv2.COLOR_BGR2GRAY)/255.)**2.2;ref=np.percentile(L[T_>.95],93);z=L/ref;z=.40*z+.60*cv2.GaussianBlur(z,(0,0),2.6);w8=T_>.9;Bz=cv2.GaussianBlur(z*w8,(0,0),46)/np.maximum(cv2.GaussianBlur(w8.astype('f4'),(0,0),46),1e-3)
    # hems and small islands: bright, colourless pixels touching the tee belong to it (skin never does)
    hb=cv2.cvtColor(cv2.GaussianBlur(A,(0,0),1.0).astype('u1'),cv2.COLOR_BGR2HSV).astype('f4');lb=cv2.cvtColor(cv2.GaussianBlur(A,(0,0),1.0).astype('u1'),cv2.COLOR_BGR2LAB).astype('f4');yy=np.arange(H)[:,None]/H
    cl_=np.clip((.42-hb[...,1]/255.)/.14,0,1)*np.clip((hb[...,2]/255.-.34)/.16,0,1)*np.clip((14-(lb[...,1]-128))/5.,0,1)*(yy>.27)
    near=cv2.GaussianBlur(cv2.dilate((T_>.5).astype('f4'),cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(17,17))),(0,0),1.5);T_=np.maximum(T_,near*cl_)
    br=((hb[...,2]>225)&(hb[...,1]<34)&(yy>.6)&(yy<.9)&(cv2.dilate((T_>.5).astype('u1'),np.ones((71,71)))>0)&(mm>120)).astype('f4');T_=np.maximum(T_,cv2.GaussianBlur(cv2.dilate(br,np.ones((7,7))),(0,0),2.))
    # wall that shows between the arms and the tee goes out of the cut-out
    hb=cv2.cvtColor(cv2.GaussianBlur(A,(0,0),1.5).astype('u1'),cv2.COLOR_BGR2HSV).astype('f4');near=cv2.dilate((T_>.5).astype('u1'),np.ones((61,61)))>0
    gap=((hb[...,1]<62)&(hb[...,2]>70)&(T_<.5)&near&(yy>.60)&(yy<.90)&(cv2.morphologyEx((mm>40).astype('u1'),cv2.MORPH_CLOSE,np.ones((41,41)))>0)).astype('u1');gap[:, :int(W*.26)]=0;gap[:,int(W*.74):]=0;gap[int(H*.875):,:]=0
    el=lambda n:cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(n,n));gap=cv2.morphologyEx(cv2.morphologyEx(gap,cv2.MORPH_OPEN,el(7)),cv2.MORPH_CLOSE,el(31));gap=(cv2.GaussianBlur(cv2.dilate(gap,el(9)).astype('f4'),(0,0),7)>.5).astype('u1');print('gap px',int(gap.sum()));mm=(mm*(1-cv2.GaussianBlur(gap.astype('f4'),(0,0),2.))).astype('u1');mm[-28:]=0
    sl=((hb[...,1]<64)&(hb[...,2]>58)&(gap<1)&(yy>.55)&(yy<.82)&(cv2.dilate((T_>.6).astype('u1'),el(61))>0)).astype('f4');sl[:,:int(W*.27)]=0;sl[:,int(W*.72):]=0;T_=np.maximum(T_,cv2.GaussianBlur(cv2.dilate(sl,el(5)),(0,0),1.5))  # what is left of the wall reads as cloth in shade
    # past the soft outline the map carries on with what is just inside, so no cream shows round a dark tee
    sol=((mm>243)&(cv2.erode((mm>243).astype('u1'),np.ones((9,9)))>0)).astype('f4');fT=np.zeros((H,W),'f4');fz=np.zeros((H,W),'f4');dn=np.zeros((H,W),'f4')
    for sg in(5,12,30):g=cv2.GaussianBlur(sol,(0,0),sg);e=(dn==0)&(g>.03);fT[e]=(cv2.GaussianBlur(T_.astype('f4')*sol,(0,0),sg)/np.maximum(g,1e-4))[e];fz[e]=(cv2.GaussianBlur(z.astype('f4')*sol*T_.astype('f4'),(0,0),sg)/np.maximum(cv2.GaussianBlur(sol*T_.astype('f4'),(0,0),sg),1e-3))[e];dn[e]=1
    o_=1-cv2.GaussianBlur(sol,(0,0),1.5);T_=T_*(1-o_)+np.clip((fT-.35)/.3,0,1)*o_;z=z*(1-o_)+np.clip(fz,.3,1.2)*o_
    cv2.imwrite(C+'cust-tee_c.png',A.astype('u1'));cv2.imwrite(C+'cust-tee_i.png',mm)
    import ppl;q=ppl.cutimg('cust-tee');q=cv2.resize(q,(W,H)) if q.shape[:2]!=(H,W) else q;hq=cv2.cvtColor(q[...,:3],cv2.COLOR_RGB2HSV);g=((hq[...,1]<58)&(hq[...,2]>120)&(q[...,3]>2)&(yy>.5)&(yy<.865)&(cv2.dilate((T_>.6).astype('u1'),el(81))>0)).astype('f4');T_=np.maximum(T_,cv2.GaussianBlur(cv2.dilate(g,el(7)),(0,0),1.2))
    cv2.imwrite(C+'cust-tee_m.png',np.dstack([np.clip(Bz/1.5,0,1),np.clip(z/1.5,0,1),T_])*255)
    o=A.copy();o=o*(1-T_[...,None]*.6)+np.array([200,40,220])*T_[...,None]*.6;o=o*(mm[...,None]/255.)+90*(1-mm[...,None]/255.);z_=np.hstack([A[1000:1700,1150:1450],o[1000:1700,1150:1450],A[1000:1700,520:820],o[1000:1700,520:820]]);cv2.imwrite('../out/cust_z.jpg',z_);cv2.imwrite('../out/cust_mask.jpg',cv2.resize(np.hstack([A,o]),None,fx=.55,fy=.55,interpolation=cv2.INTER_AREA));print(H,W,ref)
