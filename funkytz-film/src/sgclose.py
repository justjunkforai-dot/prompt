"""saragarhi-1897_0 for the close view: the printed area of the real photo gets the fused artwork's fine lines (registered on the cloth, folds and tones stay the photo's own); skin and hair are the photo, only enlarged.
Writes the ready texture straight into the ppl cache as 'saragarhi-1897_0h' (3600 px high)."""
import cv2,numpy as np,sys
from PIL import Image
S='/tmp/claude-0/s/605899061506/scratchpad/';T=S+'tex/';C=S+'assets/ppl/cut/';G=lambda a,s:cv2.GaussianBlur(a,(0,0),s)
p=cv2.imread(S+'assets/ppl/orig/saragarhi-1897_0.png');h,w=p.shape[:2];b=(.215,.27,.76,.88);x0,y0,x1,y1=int(b[0]*w),int(b[1]*h),int(b[2]*w),int(b[3]*h)
A=cv2.imread(S+'assets/ppl/art_0.png');a=A.max(2);n=np.load(S+'w_h2/fused.npy');g=(np.clip(n,0,1)**.9*255).astype('u1')
sf=cv2.SIFT_create(12000,contrastThreshold=.012);z=.5;ka,da=sf.detectAndCompute(cv2.resize(a,None,fx=.75,fy=.75,interpolation=cv2.INTER_AREA),None);kp,dp=sf.detectAndCompute(cv2.resize(g,None,fx=z,fy=z,interpolation=cv2.INTER_AREA),None)
m=[x for x,y in cv2.BFMatcher().knnMatch(dp,da,k=2) if x.distance<.78*y.distance];P=np.float32([kp[x.queryIdx].pt for x in m])/z;Q=np.float32([ka[x.trainIdx].pt for x in m])/.75;H,k=cv2.findHomography(P,Q,cv2.RANSAC,8.);ha,wa=a.shape;wg=cv2.warpPerspective(g,H,(wa,ha),flags=cv2.INTER_AREA)
cl=cv2.createCLAHE(3.,(10,10));e=lambda x:cl.apply(G(x,2.));d=cv2.DISOpticalFlow_create(cv2.DISOPTICAL_FLOW_PRESET_MEDIUM);d.setFinestScale(0);d.setVariationalRefinementAlpha(30.);f=d.calc(e(a),e(wg),None);f=np.dstack([G(cv2.medianBlur(f[...,i],5),8) for i in(0,1)]);print(len(m),int(k.sum()),'flow',np.abs(f).mean().round(1),np.abs(f).max().round(1))
# the flags of the print: their torn ends lose the bright edge so that nothing on them can read as flame
fm=np.zeros(n.shape,'u1')
for q in([(716,236),(800,262),(860,262),(990,240),(1010,440),(900,450),(830,415),(716,372)],[(948,690),(990,716),(1064,760),(1064,950),(1000,890),(948,850)]):cv2.fillPoly(fm,[np.array(q,'i4')*2],255)
fm=G(fm.astype('f4')/255.,14.);n=np.where(n>.16,.16+(n-.16)*(1-.80*fm),n)
HH=3600;s=HH/h;WW=int(round(w*s));L=cv2.resize(p,(WW,HH),interpolation=cv2.INTER_LANCZOS4).astype('f4');L+=.35*(L-G(L,s*.8))
X,Y=int(x0*s),int(y0*s);cw,ch=int((x1-x0)*s),int((y1-y0)*s);q=4/s;q0=q;yy,xx=np.mgrid[0:ch,0:cw].astype('f4');xa=(xx+.5)*q-.5;ya=(yy+.5)*q-.5
fx=cv2.remap(f[...,0],xa,ya,cv2.INTER_LINEAR,borderMode=cv2.BORDER_REPLICATE)+xa;fy=cv2.remap(f[...,1],xa,ya,cv2.INTER_LINEAR,borderMode=cv2.BORDER_REPLICATE)+ya;Hi=np.linalg.inv(H);z=Hi[2,0]*fx+Hi[2,1]*fy+Hi[2,2];mx=((Hi[0,0]*fx+Hi[0,1]*fy+Hi[0,2])/z).astype('f4');my=((Hi[1,0]*fx+Hi[1,1]*fy+Hi[1,2])/z).astype('f4')
F=cv2.remap(n,mx,my,cv2.INTER_CUBIC,borderValue=0).clip(0,1.15);sr=cv2.remap(A.astype('f4'),xa,ya,cv2.INTER_CUBIC,borderMode=cv2.BORDER_REPLICATE);Lc=L[Y:Y+ch,X:X+cw];sr=sr+(G(Lc,20)-G(sr,20))
Yp=sr.max(2)/255.;F=F*np.percentile(Yp[ch//5:ch*4//5],98)/np.percentile(F[ch//5:ch*4//5],98);sg=s*2.2;E_=.035;R=(F+E_)/(G(F,sg)+E_);out=(G(sr,sg*.8)+9)*np.clip(R,.08,2.6)[...,None]-9*np.clip(R,0,1)[...,None]
out=out*.86+sr*.14                                                               # a little of the photo's cloth grain
inn=cv2.remap(np.pad(np.ones((n.shape[0]-60,n.shape[1]-24),'f4'),((14,46),(12,12))),mx,my,cv2.INTER_LINEAR,borderValue=0);inn=G(cv2.erode(inn,np.ones((9,9))),6.);fw=cv2.remap(fm,mx,my,cv2.INTER_LINEAR,borderValue=0);pr=np.clip(G(np.maximum(F,Yp),s*2)/.10,0,1);o=sr*(1-(inn*pr)[...,None])+out*(inn*pr)[...,None]
y_=o.max(2);t_=.17*255;o*=(np.where(y_>t_,(t_+(y_-t_)*(1-.72*fw))/np.maximum(y_,1),1))[...,None];g_=(.25*fw)[...,None];o=o*(1-g_)+o.mean(2,keepdims=True)*g_
fe=lambda v,t:np.clip(v/t,0,1);u=(xx+X)/WW;v=(yy+Y)/HH;M=fe(u-.222,.012)*fe(.752-u,.010)*fe(v-.275,.012)*fe(.875-v,.012);M=(M*M*(3-2*M))[...,None];L[Y:Y+ch,X:X+cw]=Lc*(1-M)+o*M
a=L.clip(0,255).astype('u1')
# the same clear print laid flat again: basis of the battle pictures (sgart.py)
YY,XX=np.mgrid[0:n.shape[0],0:n.shape[1]].astype('f4');z=H[2,0]*XX+H[2,1]*YY+H[2,2];ax=((H[0,0]*XX+H[0,1]*YY+H[0,2])/z).astype('f4');ay=((H[1,0]*XX+H[1,1]*YY+H[1,2])/z).astype('f4');tx,ty=ax,ay
for _ in range(6):tx=ax-cv2.remap(f[...,0],tx,ty,cv2.INTER_LINEAR,borderMode=cv2.BORDER_REPLICATE);ty=ay-cv2.remap(f[...,1],tx,ty,cv2.INTER_LINEAR,borderMode=cv2.BORDER_REPLICATE)
fl=cv2.remap(np.maximum(sr*(1-(inn*pr)[...,None])+out*(inn*pr)[...,None],0).astype('f4'),((tx+.5)/q0-.5).astype('f4'),((ty+.5)/q0-.5).astype('f4'),cv2.INTER_CUBIC,borderValue=0).clip(0,255);np.save(S+'w_h2/fused3.npy',(fl.max(2)/255.).astype('f4'));cv2.imwrite(S+'w_h2/fused3.png',fl.astype('u1'))
# matte and edge colours, as ppl.cutimg does it
m=cv2.imread(C+'saragarhi-1897_0_f.png',0).astype('f4')/255.;m=cv2.resize(m,(WW,HH),interpolation=cv2.INTER_CUBIC).clip(0,1);m=np.clip((m-.12)/.80,0,1);solid=(m>.93).astype('f4');A_=a.astype('f4');N=np.zeros_like(A_);D=np.zeros((HH,WW),'f4');r=HH/900.
for q in(2*r,5*r,12*r,30*r):
    t=G(solid,q);c=G(A_*solid[...,None],q)/np.maximum(t,1e-4)[...,None];z=(D<.02)&(t>.02);N[z]=c[z];D[z]=t[z]
ed=np.clip((1-m)*1.6,0,1)[...,None]*(D>0)[...,None];A_=A_*(1-ed*.85)+N*ed*.85;o=np.empty((HH,WW,4),'u1');o[...,:3]=A_.clip(0,255)[:,:,::-1];o[...,3]=m*255;o[-int(3*r):,:,3]=0
np.savez(T+'ppl_saragarhi-1897_0h.npz',a=o);x=cv2.cvtColor(o[Y:Y+ch,X:X+cw,:3],cv2.COLOR_RGB2BGR);cv2.imwrite(S+'out/h2_c.jpg',x);print(o.shape,x.shape)
