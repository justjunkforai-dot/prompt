"""layers of the battle, built from the fused artwork (goldart3): etched gold soldiers, a calm golden sky without holes, and two clean flags on whole cloth"""
import cv2,numpy as np,skia
S='/tmp/claude-0/s/605899061506/scratchpad/';T=S+'tex/';G=lambda a,s:cv2.GaussianBlur(a,(0,0),s)
n=np.load(S+'w_h2/fused4.npy');n=np.clip(n+.35*(n-G(n,1.2)),0,1.1);K=2;H2,W2=n.shape;h,w=H2//2,W2//2;p=cv2.imread(T+'p_gold.png',-1);al=p[...,3].astype('f4')/255.
def poly(p,b=2.,k=K,W=None,H=None,ox=0,oy=0):
    m=np.zeros((H or h*k,W or w*k),'u1');cv2.fillPoly(m,[np.round((np.array(p,'f8')-[ox,oy])*k*16).astype('i4')],255,cv2.LINE_AA,4);return G(m.astype('f4'),b)/255.
FORT=[(120,600),(215,588),(220,520),(272,503),(280,473),(330,470),(333,448),(368,440),(465,460),(547,480),(566,495),(610,490),(645,465),(690,455),(735,473),(852,495),(856,590),(900,615),(1000,620),(1012,700),(1000,860),(90,860)]
ROW=[(0,840),(60,842),(108,808),(150,793),(205,828),(240,870),(480,880),(515,838),(560,828),(600,788),(680,798),(700,835),(752,832),(795,803),(840,850),(858,872),(900,868),(930,828),(1000,828),(1012,900),(1064,900),(1064,1182),(0,1182)]
FRONT=[(243,712),(258,665),(290,630),(345,638),(372,690),(372,772),(400,780),(440,745),(478,690),(520,610),(588,500),(583,468),(612,468),(672,370),(684,376),(626,470),(626,492),(545,640),(520,700),(545,770),(540,850),(505,940),(500,1000),(505,1182),(185,1182),(200,1060),(228,960),(236,810),(290,775),(252,765)]
FL1=[(604,176),(626,176),(700,236),(800,262),(860,262),(990,240),(990,440),(900,440),(830,405),(740,372),(690,352),(645,345),(620,350),(604,345)];POLE=[(608,176),(620,176),(626,480),(608,480)];FL2=[(838,632),(862,640),(910,690),(990,720),(1064,790),(1064,940),(1000,880),(900,850),(860,850),(842,850)]
def ramp(n,c):k=np.array([q[0] for q in c]);v=np.array([q[1] for q in c],'f4');return np.dstack([np.interp(n,k,v[:,i]) for i in range(3)]).astype('f4')
INK=[(0,(7,6,8)),(.12,(30,22,20)),(.30,(80,51,32)),(.50,(138,88,45)),(.72,(198,139,74)),(.92,(243,199,130)),(1.15,(255,234,196))]
SKY=[(0,(32,24,27)),(.22,(78,53,46)),(.45,(156,99,62)),(.68,(224,158,94)),(.90,(250,211,150)),(1.2,(255,238,204))]
def fill(a,v,lv=8):
    """pull-push: smooth continuation of a over the places where v is 0"""
    P=[(a*v,v.astype('f4'))]
    for _ in range(lv):
        x,q=P[-1];sz=(max(1,x.shape[1]//2),max(1,x.shape[0]//2));x,q=[cv2.resize(G(z,1.2),sz,interpolation=cv2.INTER_AREA) for z in(x,q)];P.append((x,np.clip(q,0,1)))
    x,q=P[-1];o=x/np.maximum(q,1e-3)
    for x,q in P[-2::-1]:
        up=G(cv2.resize(o,(x.shape[1],x.shape[0]),interpolation=cv2.INTER_CUBIC),1.5);k=np.clip(q*1.6,0,1);o=x/np.maximum(q,1e-3)*k+up*(1-k)
    return a*v+o*(1-v)
def save(n_,rgb,a):cv2.imwrite(T+n_+'.png',np.dstack([rgb[...,::-1],np.clip(a,0,1)*255]).clip(0,255).astype('u1'));print(n_,rgb.shape,flush=True)
yy,xx=np.mgrid[0:H2,0:W2].astype('f4');xx/=K;yy/=K
rs=np.random.default_rng(5)
def noise(W,H,o):return sum(cv2.resize(rs.random((max(2,int(a*H/W))+1,a+1)).astype('f4'),(W,H),interpolation=cv2.INTER_CUBIC)*b for a,b in o)
def fbm(X,Y,o=6,s=0):
    """value noise on given coordinates, periodic table, smooth"""
    r=np.random.default_rng(40+s).random((256,256)).astype('f4');z=0.;a=.5
    for i in range(o):x=(X*2.03**i+17.3*i)%256;y=(Y*2.03**i+9.1*i)%256;z=z+a*cv2.remap(r,x.astype('f4'),y.astype('f4'),cv2.INTER_LINEAR,borderMode=cv2.BORDER_WRAP);a*=.5
    return z/(1-.5**o)
def sky():
    """open evening sky: long soft clouds lit from the low sun behind the fort, quiet where the flag flies"""
    X0,Y0,CW,CH=-560,-90,2184,860;k=1.25;W,H=int(CW*k),int(CH*k);Y,X=np.mgrid[0:H,0:W].astype('f4');X=X/k+X0;Y=Y/k+Y0
    v=np.clip((800-Y)/880,.02,1.1);px=(X-470)/(100+290*v);py=np.log(v+.10)*3.6;w1=fbm(px*1.1+3,py*1.3,4,1)-.5;d=lambda a,b:fbm(px+a+1.5*w1,py*1.25+b+1.1*w1,7,2);c0=d(0,0);sx=(470-X)/900.;lt=np.clip((c0-d(sx*.10,-.066))*6.5+.42,0,1.25);den=np.clip((c0-.40)/.20,0,1);den=den*den*(3-2*den)
    sun=np.exp(-(((X-470)/430.)**2+((Y-500)/190.)**2));open_=.47+.44*sun+.10*np.clip(1-v,0,1);cloud=.17+.62*lt*(.55+.75*sun);s=open_*(1-den*.86)+cloud*den*.86+.10*sun
    fz=np.exp(-(((X-800)/230.)**2+((Y-290)/120.)**2));s=s*(1-.45*fz)+.45*fz*(G(s,26.)*.98+.05)     # calmer behind the big flag
    s=s*(1-.42*np.clip((np.abs(X-532)-480)/640,0,1))*(1-.50*np.clip((200-Y)/330,0,1));s=np.clip(s,0,1.1);save('sg_sky',ramp(s,SKY),np.clip((765-Y)/150,0,1))
def hills():
    """two far ridges in the evening haze: they close the sky"""
    k=1.;W,H=2184,330;X=np.arange(W,dtype='f4');Y=np.arange(H,dtype='f4')[:,None];o=np.zeros((H,W,3),'f4');A_=np.zeros((H,W),'f4')
    for j,(y0,amp,c,sd) in enumerate(((70,60,(150,98,64),11),(128,52,(84,54,40),23))):
        r=np.random.default_rng(sd);y=np.zeros(W,'f4')
        for q,(n_,a) in enumerate(((5,.5),(12,.26),(31,.13),(80,.07),(210,.035))):y+=np.interp(X,np.linspace(0,W,n_),r.random(n_)-.5)*a
        y=y0-y*amp*2.2;m=np.clip((Y-y[None])/2.2,0,1);d=np.clip((Y-y[None])/170,0,1)[...,None];col=np.array(c,'f4')*(1-d)+np.array((30,18,14),'f4')*d;col=col*(.93+.14*noise(W,H,((60,.6),(170,.4))))[...,None];o=o*(1-m[...,None])+col*m[...,None];A_=np.maximum(A_,m)
    save('sg_hills',o,A_*np.clip((H-4-Y)/130,0,1)**1.3)
def main():
    front=poly(FRONT,3.);row=poly(ROW,5.);fort=poly(FORT,3.)
    # ---- people: open shadows, clean blacks, ivory rim on the edges that face the sky
    def lit(m,a,dx,dy):
        M=np.float32([[1,0,dx],[0,1,dy]]);b=np.clip(m-cv2.warpAffine(m,M,(W2,H2),borderMode=cv2.BORDER_REPLICATE),0,1);b=G(b,2.);return a*b*np.clip((n-.18)/.45,0,1)
    q=np.clip((n-.045)/.955,0,1.1)**.92*.95+.012;kn=.80+.12*front;q=np.where(q>.42,.42+(q-.42)*kn,q);q=q+.035*np.exp(-((q-.16)/.10)**2);ppl=np.clip(q+lit(front,.26,7,14)*(1-np.clip((xx-440)/20,0,1)*np.clip((655-yy)/20,0,1))+lit(row,.12,5,11),0,1.05);ink=ramp(ppl,INK)
    # smoke that fills what stands behind somebody
    sm=np.clip((noise(W2,H2,((5,.5),(11,.27),(24,.15),(60,.08)))-.32)/.36,0,1)
    hole=np.maximum(cv2.dilate(poly(FRONT,.8),np.ones((21,21))),0);v=1-np.clip(G(hole,5.)*1.2,0,1);nf=fill(ppl,(v>.98).astype('f4'));nf=nf*.16+.07*sm;rowc=ramp(ppl*v+nf*(1-v),INK)
    hole=np.maximum(hole,cv2.dilate(poly(FL2,.8),np.ones((13,13))));hole=np.maximum(hole,cv2.dilate(poly([(600,480),(684,366),(660,470),(600,560)],.8),np.ones((41,41))));v=1-np.clip(G(hole,2.5)*1.3,0,1);good=(v>.98).astype('f4')*(cv2.erode((fort>.9).astype('u1'),np.ones((25,25)))>0);lo_=fill(ppl,(v>.98).astype('f4'));hf=ppl-G(ppl,26.);add=np.zeros_like(ppl);w0=np.zeros_like(ppl)
    for dx,dy in((92,0),(-104,0),(130,24),(-150,20),(180,-30),(-210,-20)):
        M=np.float32([[1,0,dx],[0,1,dy]]);g=G(cv2.warpAffine(good,M,(W2,H2)),4.);z=np.where(w0<.5,g*(1-w0),0);add+=cv2.warpAffine(hf,M,(W2,H2))*z;w0+=z
    up=np.clip((700-yy)/90,0,1);nf=lo_*(.72+.28*up)+add*(.35+.65*up)+(.16*sm+.01)*(1-up);fn=ppl*v+nf*(1-v)
    # the walls stand back a little: softer and hazier than the men
    hz=np.clip((yy-560)/260,0,1);fn=(fn*.86+.05)*(1-.22*hz)+.10*hz;fc=ramp(fn,INK)
    sx=np.clip(np.minimum(xx,w-1-xx)/170.,0,1);sx=sx*sx*(3-2*sx)
    save('sg_front',ink,front*np.clip((1182-yy)/60,0,1));save('sg_row',rowc,row*np.clip(sx*1.3,0,1)*np.clip((1182-yy)/60,0,1));save('sg_fort',fc,fort*np.clip((np.minimum(xx-128,1002-xx)+34*(noise(W2,H2,((30,.6),(80,.4)))-.5)*2)/9+.5,0,1)*np.clip((792-yy)/64,0,1))
    sky();hills()
    # ---- flags: whole cloth, long pennant, the Khanda clean and upright. canvas 400 x 190 art px at 4x, pole on the left edge
    k=4;W,H=400*k,200*k;s=skia.Surface(W,H);c=s.getCanvas();c.clear(0);c.scale(k,k);P=lambda r,g,b:skia.Paint(AntiAlias=True,Color=skia.Color(r,g,b))
    q=skia.Path();q.moveTo(4,14);q.cubicTo(70,40,190,74,392,112);q.cubicTo(250,142,120,160,4,170);q.close();c.save();c.clipPath(q,doAntiAlias=True);c.drawPath(q,P(118,24,30));hem=skia.Paint(AntiAlias=True,Color=skia.Color(196,140,66),Style=skia.Paint.kStroke_Style,StrokeWidth=7.);c.drawPath(q,hem);c.restore()
    f=skia.Font(skia.Typeface.MakeFromFile('/usr/share/fonts/truetype/freefont/FreeSans.ttf'),420);g=f.getPath(f.unicharToGlyph(0x262C));b=g.computeTightBounds();m=skia.Matrix();z=86/b.height();m.setScale(z,z);m.postTranslate(74-b.centerX()*z,99-b.centerY()*z);g.transform(m);c.drawPath(g,P(248,206,120))
    a=s.toarray(colorType=skia.kRGBA_8888_ColorType).astype('f4');A_=a[...,3]/255.;rgb=a[...,:3]/np.maximum(A_,1e-3)[...,None];Y,X=np.mgrid[0:H,0:W].astype('f4')/k
    fo=.5+.5*np.sin(X*.045-Y*.020+.8*np.sin(Y*.05));wv=.94+.10*vn_(W,H);rgb=rgb*(.74+.34*fo*np.clip(X/60,0,1)+.06)[...,None]*wv[...,None];save('sg_flag',rgb,A_)
    # pole with its spear head
    k=6;W,H=30*k,480*k;s=skia.Surface(W,H);c=s.getCanvas();c.clear(0);c.scale(k,k);c.drawRect(skia.Rect.MakeLTRB(11.2,26,18.8,480),P(255,255,255));q=skia.Path();q.moveTo(15,0);q.cubicTo(22,10,22,17,17,24);q.lineTo(13,24);q.cubicTo(8,17,8,10,15,0);q.close();c.drawPath(q,P(255,255,255));c.drawRoundRect(skia.Rect.MakeLTRB(9.6,23,20.4,29),2,2,P(255,255,255));A_=s.toarray(colorType=skia.kRGBA_8888_ColorType)[...,3]/255.;Y,X=np.mgrid[0:H,0:W].astype('f4')/k
    l=np.exp(-((X-13.2)/1.5)**2);b=np.where((Y<29)[...,None],np.array([150,104,48.],'f4')+l[...,None]*np.array([105,110,90.],'f4'),np.array([44,26,20.],'f4')+l[...,None]*np.array([130,92,58.],'f4'));save('sg_pole',b,A_)
    # ---- print for the shirt: same artwork, own brush edge and lettering
    pr=np.clip(n,0,1.2)**.92;fl=np.clip(np.maximum(cv2.dilate(poly(FL1,3.),np.ones((3,3))),poly(FL2,3.)),0,1);c=ramp(pr,INK);A_=np.maximum(cv2.resize(p[...,3],(W2,H2),interpolation=cv2.INTER_CUBIC).astype('f4')/255.,np.clip((yy-620)/60,0,1)*np.clip(n*4,0,1));A_[:230,:140]=0;A_*=np.clip((n-.02)/.10,0,1)*.6+.4;tt=(yy<(20+((xx-532)/532.)**2*215+80));c=np.where(tt[...,None],np.array([250,196,104],'f4')*np.clip(pr,0,1)[...,None],c);save('p_gold3',c,np.clip(A_,0,1))
def vn_(W,H):return cv2.resize(rs.random((H//4,W//14)).astype('f4'),(W,H),interpolation=cv2.INTER_LINEAR)
if __name__=='__main__':
    import sys
    if 'sky' in sys.argv:sky();hills();sys.exit()
    main();R=[]
    for q in('sg_front','sg_row','sg_fort','sg_sky','sg_flag','p_gold3'):a=cv2.imread(T+q+'.png',-1).astype('f4');a=a[...,:3]*a[...,3:]/255+np.array([90,60,60])*(1-a[...,3:]/255);z=620/a.shape[0];a=cv2.resize(a,None,fx=z,fy=z,interpolation=cv2.INTER_AREA);R.append(a)
    a=np.hstack(R[:3]);b=np.hstack(R[3:]);W=max(a.shape[1],b.shape[1]);cv2.imwrite(S+'out/h2_l.jpg',np.vstack([cv2.copyMakeBorder(i.clip(0,255).astype('u1'),0,0,0,W-i.shape[1],0) for i in(a,b)]))
