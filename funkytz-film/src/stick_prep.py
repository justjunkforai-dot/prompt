"""the man in the black hoodie without any print (stick-hood_c/_i), and maps of the cloth for the stickers:
stick-hood_m.png  R light, G/B fold shift, A where stickers may show (cloth, never skin, hair, watch or cords)
stick-hood_p.png  number of the piece of cloth: 1 body 2 sleeve (left in the photo) 3 sleeve (right) 4 hood 5 pocket"""
import cv2,numpy as np,os
from eng import S,T
C=S+'/assets/ppl/cut/';F='goku-dragon-warrior-hoodie_2';K=3;PT=10   # PT: rows added on top so the hair is not cut flat
rng=np.random.default_rng(3);G=lambda a,s:cv2.GaussianBlur(a,(0,0),s);EL=lambda n:cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(n,n))
def fill(a,ok,sig):
    """colour of the nearest good pixels"""
    b=np.zeros(a.shape,'f4');d=np.zeros(a.shape[:2],'f4');u=a.astype('f4')*ok[...,None]
    for s in sig:g=G(ok,s);c=G(u,s)/np.maximum(g,1e-4)[...,None];q=np.clip((g-.16)/.2,0,1)*(1-d);b+=c*q[...,None];d+=q
    return b/np.maximum(d,1e-3)[...,None],d
# outlines in photo pixels (574 x 525)
OPEN=[(203,125),(196,128),(190,132),(184,138),(181,145),(183.5,153),(190,161),(200,168.5),(210,175.5),(219,182),(223,186.5),(230,191),(245,197),(256,202),(263.5,207),(275,200),(285,194),(296,186.5),(301,181),(310,175.5),(320,169),(330,159.5),(339,149.5),(345,138),(347.5,129),(344,123),(338,119),(330,116.5),(319,115.5)]
HB=[(160,199),(170,201),(180,204),(190,207),(200,209),(210,212),(220,215.5),(230,217),(240,216),(250,213),(257,210),(264,209),(275,210),(290,208),(300,205),(310,202),(320,199),(330,196),(340,191),(350,186),(360,181),(378,173)]
HOOD=[(150,199)]+[(150,110)]+OPEN+[(325,105),(395,105),(395,173)]+HB[::-1]
SL=[(60,240),(100,250),(106,256),(118,268),(132,283),(146,299),(152,310),(158,325),(164,345),(169,365),(172,378),(172,384),(166,417),(165,424),(168,436),(178,443),(184,450),(198,460),(190,480),(181,504),(165,499),(40,505),(40,240)]
SR=[(520,205),(441,216),(430,231),(420,246),(410,262),(402,280),(397,300),(395.5,320),(395,345),(398,362),(403,408),(397,418),(390,425),(384,433),(378,440),(369,447),(372,455),(384,488),(396,487),(408,481),(425,484),(520,490)]
PO=[(210,431),(225,428),(240,424),(260,420),(290,417),(320,416),(340,416.5),(357,418),(363,432),(369,447),(372,455),(377,468),(380,480),(383,491),(384,502),(388,540),(178,540),(183,508),(181,500),(184,487),(190,475),(198,460),(205,445)]
WATCH=[(368,449),(381,448.5),(393,456),(401.5,466),(404,477),(401.5,486),(395,495),(390,503),(383,503),(381,490),(377.5,471),(371,456)]
CORD=[((224.5,196),(226,230),(226,280),(226,337),.0),((302.5,190),(299,230),(299,262),(299.5,314),.0)]
def poly(q,h,w,soft=1.6):
    m=np.zeros((h*K,w*K),'u1');cv2.fillPoly(m,[np.round(np.array(q)*K*16+K*8).astype('i4')],255,cv2.LINE_AA,4);return G(m.astype('f4')/255.,soft)
HERO=[('smile',188,283,.150,-14,1),('bolt',343,268,.165,14,1),('heart',264,322,.172,-7,1),('flame',113,338,.135,12,2),('eye',452,312,.150,-24,3),('punjab',286,458,.165,4,1),('check',352,372,.120,-8,1),('logo',214,396,.150,-10,1)]   # name, middle in photo px, width / picture height, turn, piece
def bombs(lab,ok):
    """stickers for the 12 waves: each one goes to the middle of the biggest bare patch, until no cloth is left. rows: kind,x,y (0..1),width,turn,piece,wave"""
    from custom_art import STK,sticker
    rg=np.random.default_rng(21);k=3;L=lab[::k,::k].copy();L[L==5]=1;bare=((ok[::k,::k]>.5)&(L>0));h,w=L.shape;tot=bare.sum();al={n:sticker(n)[...,3] for n in STK};out=[];last=[];ins=[]
    def lay(n,x,y,wd,r,p,dry=False):
        q=wd*h/512.;M=cv2.getRotationMatrix2D((256,256),-r,q);M[:,2]+=np.array([x,y])-256;a=cv2.warpAffine(al[n],M,(w,h))>128;return (a&(L==p)) if not dry else (a&(L==p)&(ok[::k,::k]>.5)).sum()/max(1,a.sum())
    big=('smile',.5*(262+.5)/287.,(330+PT)/(525.+PT),.335,-7,1)
    for i in range(150):
        d=cv2.distanceTransform((bare&(L>0)).astype('u1'),cv2.DIST_L2,5)*rg.uniform(.75,1.,(h,w));y,x=np.unravel_index(np.argmax(d),d.shape)
        if d[y,x]<2.6 or bare.sum()<.012*tot:break
        p=int(L[y,x]);s_=float(np.clip(d[y,x]*2.6/h,.085,.160))*rg.uniform(.95,1.12)
        if p==4:s_=min(s_,.115)
        if p in(2,3):s_=min(s_,.135)
        c=[n for n in STK if n not in last[-4:]];n=c[rg.integers(len(c))];r=float(rg.uniform(-30,30))+(10 if p==2 else -12 if p==3 else 0);a=lay(n,x,y,s_,r,p);bare&=~a;last.append(n);out.append([STK.index(n),(x+.5)/w,(y+.5)/h,s_,r,p]);ins.append(lay(n,x,y,s_,r,p,True))
    n=len(out);o=[q+[min(11,int(12*(i/n)**.72)),ins[i]] for i,q in enumerate(out)];o.append([STK.index('smile')]+list(big[1:])+[11,1.]);np.save(C+'stick-hood_b.npy',np.array(o,'f8'));print('whole',sum(np.array(ins)>.985),[sum((np.array(ins)>.985)&(np.array([q[6] for q in o[:-1]])==w_)) for w_ in range(12)],'bombs',len(o),'bare left %.3f'%(bare.sum()/tot))
if __name__=='__main__':
    a=cv2.imread(C+F+'_c.png');m=cv2.imread(C+F+'_i.png',0);h,w=a.shape[:2];Y,X=np.mgrid[:h,:w].astype('f4')
    # ---- print off
    f=a.astype('f4');sat=f.max(2)-f.min(2);z=np.zeros((h,w),'u1');bx=(slice(248,348),slice(196,366));z[bx]=((sat[bx]>13)|(f[bx].max(2)>74)).astype('u1');z=cv2.morphologyEx(z,cv2.MORPH_CLOSE,EL(9));z=cv2.dilate(z,EL(9))
    for x0,y0,x1,y1 in((216,276,236,346),(290,260,309,322)):z[y0:y1,x0:x1]=1      # old cord ends go too, they are laid again below
    b,_=fill(a,(1-z).astype('f4'),(3,6,12,24,48));b=G(b,3.);t=f-G(f,3.);tx=np.roll(t,-74,0);tx=np.where(np.abs(tx)>9,0,tx);k=G(z.astype('f4'),1.3)[...,None];p=f*(1-k)+(b+tx)*k
    # ---- cords: the part that was under the print is the same cord, laid on from above
    cm=np.zeros((h,w),'f4')
    for (c0,c1,c2,c3,_),src in zip(CORD,((234,276),(226,260))):
        ys=np.array([q[1] for q in(c0,c1,c2,c3)]);xs=np.array([q[0] for q in(c0,c1,c2,c3)]);cx=lambda y:np.interp(y,ys,xs);y0,y1=src;yy=np.arange(h);n=y1-y0-2
        for y in range(y1-3,int(c3[1])+4):
            u=y-(y1-3);u=u%(2*n);u=u if u<n else 2*n-u;ys_=y1-3-u;d=np.arange(-9,9.01,1.);xs_=cx(ys_)+d;row=cv2.remap(p.astype('f4') if y<y1 else P0,xs_[None].astype('f4'),np.full((1,len(d)),ys_,'f4'),cv2.INTER_CUBIC)[0] if y>=y1 else None
            if y==y1-3:P0=p.copy()
            row=cv2.remap(P0,xs_[None].astype('f4'),np.full((1,len(d)),float(ys_),'f4'),cv2.INTER_CUBIC)[0];cl=(row[:3].mean(0)+row[-3:].mean(0))/2;dv=row-cl;en=np.clip((c3[1]-y)/3.+.5,0,1);wd=np.clip((6.8-np.abs(d))/2.,0,1)*en*min(1,(y-(y1-4))/3.)
            X0=int(round(cx(y)));sh=cx(y)-X0;xx=np.arange(X0-8,X0+9);r2=np.stack([np.interp(xx-cx(y),d,(dv*wd[:,None])[:,c]) for c in range(3)],1);bz=p[y,xx];ww=np.interp(xx-cx(y),d,wd)[:,None];tip=np.exp(-((y-(c3[1]-3.5))/2.6)**2)*np.exp(-((xx-cx(y))/2.3)**2)*10;p[y,xx]=bz*(1-ww)+(G(p[y-1:y+2,xx],2.)[1]+0)*ww+r2+tip[:,None]*en
        for y in range(int(ys[0]),int(c3[1])+1):cm[y]=np.maximum(cm[y],np.clip((2.9-np.abs(np.arange(w)-cx(y)))/1.0+.5,0,1)*np.clip((c3[1]-y)/2.+.5,0,1))
        cv2.circle(cm,(int(round(c0[0])),int(c0[1]-1)),4,1.,-1,cv2.LINE_AA)
    # ---- rows on top: the hair goes on into its own mirror image, with a round tufted outline
    q=np.pad(p,((PT,0),(0,0),(0,0)),'reflect');mm=np.pad(m.astype('f4'),((PT,0),(0,0)),'edge')
    q=cv2.resize(q,None,fx=K,fy=K,interpolation=cv2.INTER_LANCZOS4);q=q+.5*(q-G(q,2.2));M=cv2.resize(mm,None,fx=K,fy=K,interpolation=cv2.INTER_CUBIC).clip(0,255);H,W=q.shape[:2]
    xx=(np.arange(W)+.5)/K;n=np.zeros(W);n+=G(rng.normal(size=(1,W)).astype('f4'),14.)[0]*9;n+=G(rng.normal(size=(1,W)).astype('f4'),4.)[0]*2.6;tp=PT-7.6*np.clip(1-((xx-263)/42)**2,-1,1)+n*.55;yy=((np.arange(H)+.5)/K)[:,None];cut=np.clip((yy-tp[None])/1.1+.5,0,1);M=np.where(yy<PT+6,np.minimum(M,255*cut),M)
    q=q*(1-.30*np.clip((PT+12-(np.arange(H)+.5)/K)/14,0,1))[:,None,None]
    # ---- outline: colours of the outermost pixels come from just inside, so no wall shows (cloth 3 px, hair less)
    pad=lambda z_:np.pad(z_,((PT*K,0),(0,0)),'edge')[:H];hood=pad(poly(HOOD,h,w));opn=np.clip(1-pad(poly([(0,0)]+[(0,200)]+HB+[(574,173),(574,0)],h,w))+hood,0,1)
    solid=(cv2.erode((M>235).astype('u1'),EL(11))>0).astype('f4');inn,d=fill(q,solid,(3,7,16,36));e=np.clip((1-G(solid,2.4))*1.5-.12,0,1)*(d>0);L=q.mean(2);Li=inn.mean(2);e=e*np.clip((L-Li*1.06)/6.+.2,0,1);e=np.where(opn>.5,e,e*.85);q=q*(1-e[...,None])+inn*e[...,None]
    q=q.clip(0,255)
    # ---- pieces of cloth
    sl,sr,po=(pad(poly(z_,h,w)) for z_ in(SL,SR,PO));wat=pad(poly(WATCH,h,w));s_=q/255.;R_,G_,B_=q[...,2],q[...,1],q[...,0];skin=((R_-B_>26)&(R_>62)).astype('u1');skin[:int((PT+440)*K)]=0;skin=cv2.dilate(cv2.morphologyEx(skin,cv2.MORPH_OPEN,EL(7)),EL(9));skin=G(skin.astype('f4'),1.4)
    lab=np.ones((H,W),'u1');lab[sl>.5]=2;lab[sr>.5]=3;lab[po>.5]=5;lab[(hood>.5)]=4;op=1-opn;ok=np.clip(1-op,0,1)*(1-wat)*(1-skin)*np.clip((M-60)/150,0,1);cord=cv2.resize(np.pad(cm,((PT,0),(0,0))),(W,H),interpolation=cv2.INTER_CUBIC).clip(0,1);lab[ok<.4]=0
    # ---- light on the cloth
    g=cv2.cvtColor(q.astype('u1'),cv2.COLOR_BGR2GRAY).astype('f4');v=((ok>.9)&(cord<.05)).astype('f4');nb=lambda s:G(g*v,s)/np.maximum(G(v,s),1e-3)
    li=(np.maximum(nb(6.),2)/255.)**2.2;ref=np.percentile(li[v>0],72);A=np.clip((li/ref),.02,4)**.58;fold=np.clip((nb(4.5)+5)/(nb(26.)+5),.4,1.9)**1.7;light=np.clip(.14+.86*A*(.25+.75*fold),.17,1.28)
    cs=np.roll(cord,(5,7),(0,1));light=light*(1-.42*np.clip(G(cs,4.),0,1))
    fg=G(np.log(nb(5.)+7),4.);gy,gx=np.gradient(fg);sh=7.5*np.tanh(np.dstack([gx,gy])*260/7.5)   # px at 3x
    o=np.dstack([sh[...,1]/16.+.5,sh[...,0]/16.+.5,light/1.6,ok*(1-cord)]);o=(o*255).clip(0,255).astype('u1')   # stored B=dy G=dx R=light
    cv2.imwrite(C+'stick-hood_c.png',q.astype('u1'));cv2.imwrite(C+'stick-hood_i.png',M.astype('u1'));cv2.imwrite(C+'stick-hood_m.png',o);cv2.imwrite(C+'stick-hood_p.png',lab)
    os.path.exists(T+'/ppl_stick-hood.npz') and os.remove(T+'/ppl_stick-hood.npz')
    col=np.array([[0,0,0],[60,200,255],[255,120,60],[90,255,90],[230,80,230],[60,60,255]],'f4');br=(q/255.)**.6*255;ov=br*.6+col[lab]*.4*(ok*(1-cord))[...,None];ov=ov*(M/255.)[...,None]+np.array([30,120,255.])*(1-M/255.)[...,None]
    im=q*(M/255.)[...,None]+np.array([181,168,20.])*(1-M/255.)[...,None];cv2.imwrite('../out/sp_prep.jpg',cv2.resize(np.hstack([im,ov,np.repeat(light[...,None]/1.25*255,3,2)*(ok[...,None])]),None,fx=.5,fy=.5,interpolation=cv2.INTER_AREA))
    zz=(im/255.)**.62*255;cv2.imwrite('../out/sp_z1.jpg',zz[540:1110,560:1160]);cv2.imwrite('../out/sp_z2.jpg',zz[0:560,480:1180]);print(H,W,ref);bombs(lab,ok)
