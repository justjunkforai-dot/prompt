"""Original sticker sheet and embroidery art for the 'make it yours' sequence"""
from eng import *;import sk,skia
Pt=skia.Path
def star(n,r1,r2,rot=0.):
    p=Pt()
    for i in range(2*n):a=rot+i*math.pi/n;r=r1 if i%2==0 else r2;(p.lineTo if i else p.moveTo)(256+r*math.sin(a),256-r*math.cos(a))
    p.close();return p
def heart(s=1.,cx=256,cy=256):
    p=Pt();p.moveTo(cx,cy+150*s);p.cubicTo(cx-230*s,cy-10*s,cx-150*s,cy-190*s,cx,cy-75*s);p.cubicTo(cx+150*s,cy-190*s,cx+230*s,cy-10*s,cx,cy+150*s);p.close();return p
def poly(q):
    p=Pt();[p.lineTo(*z) if i else p.moveTo(*z) for i,z in enumerate(q)];p.close();return p
def flame(s=1.):
    p=Pt();p.moveTo(256,470);p.cubicTo(90,470,70,300,150,215);p.cubicTo(160,265,190,270,196,240);p.cubicTo(185,150,240,90,300,40);p.cubicTo(290,130,350,160,372,215);p.cubicTo(385,200,390,185,386,165);p.cubicTo(470,280,440,470,256,470);p.close();return p
def art(k,c):
    B=sk.P(BLACK);W=sk.P(CREAM);O=sk.P(ORANGE);S_=lambda w,col=BLACK:sk.P(col,1,stroke=w)
    R=skia.Rect.MakeXYWH
    if k=='smile':
        c.drawCircle(256,256,205,sk.P((1.,.55,.02)));c.drawCircle(256,256,205,S_(16));m=Pt();m.moveTo(140,300);m.cubicTo(180,410,330,410,372,300);m.close();c.drawPath(m,B);c.drawPath(poly([(222,372),(290,372),(275,352),(238,352)]),sk.P(PINK))
        for x in(120,268):c.drawRoundRect(R(x,176,126,80),26,26,B);c.drawPath(poly([(x+22,192),(x+52,192),(x+34,236),(x+14,236)]),W)
        c.drawLine(110,192,402,192,S_(18))
    elif k=='bolt':p=poly([(300,30),(110,290),(235,290),(190,485),(410,205),(280,205),(345,30)]);c.drawPath(p,sk.P(TEAL));c.drawPath(p,S_(16))
    elif k=='heart':
        p=heart(1.45,256,262);c.drawPath(p,sk.P((.75,.012,.03)));c.drawPath(p,S_(16));q=Pt();q.moveTo(120,205);q.cubicTo(120,160,150,135,185,135);c.drawPath(q,S_(22,CREAM));c.drawPath(sk.text_path('dela','FUNK',92,256,285),W)
    elif k=='flame':
        p=flame();c.drawPath(p,O);c.drawPath(p,S_(16));m=skia.Matrix();m.setScale(.55,.55,256,470);q=Pt();p.transform(m,q);c.drawPath(q,sk.P((1.,.62,.05)))
    elif k=='logo':
        p=star(16,232,196);c.drawPath(p,sk.P(MAROON));c.drawPath(p,S_(14));c.drawPath(sk.text_path('dela','YOUR',98,256,250),sk.P(CREAM));c.drawPath(sk.text_path('dela','LOGO',98,256,346),sk.P(GOLD))
    elif k=='eye':
        p=Pt();p.moveTo(30,256);p.cubicTo(150,90,362,90,482,256);p.cubicTo(362,422,150,422,30,256);p.close();c.drawPath(p,W);c.drawPath(p,S_(18));c.drawCircle(256,250,100,sk.P(TEAL));c.drawCircle(256,250,100,S_(14));c.drawCircle(256,250,48,B);c.drawCircle(286,218,20,W)
    elif k=='punjab':
        c.drawRoundRect(R(24,130,464,250),60,60,sk.P(GOLD));c.drawRoundRect(R(24,130,464,250),60,60,S_(16));from stitch import shape_path;p=shape_path('baloo','ਪੰਜਾਬ',200);b=p.computeTightBounds();m=skia.Matrix();m.setRectToRect(b,R(76,160,360,190),skia.Matrix.kCenter_ScaleToFit);p.transform(m);c.drawPath(p,sk.P(MAROON))
    elif k=='check':
        c.save();cp=Pt();cp.addCircle(256,256,200);c.clipPath(cp,True);c.drawRect(R(0,0,512,512),W)
        for i in range(8):
            for j in range(8):
                if (i+j)%2:c.drawRect(R(56+i*50,56+j*50,50,50),B)
        c.restore();c.drawCircle(256,256,200,S_(16));c.drawPath(star(5,150,64),sk.P(PINK));c.drawPath(star(5,150,64),S_(12))
STK=['smile','bolt','heart','logo','flame','eye','punjab','check']
def sticker(k):
    """512 px die-cut sticker: white border, straight alpha"""
    s=sk.Surf(512,512);s.c.clear(0);s.c.save();s.c.translate(256,256);s.c.scale(.86,.86);s.c.translate(-256,-256);art(k,s.c);s.c.restore();a=s.np().copy();al=a[...,3];K=cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(41,41));b=cv2.GaussianBlur(cv2.dilate(al,K),(0,0),1.2);b=np.where(b>200,255,b).astype('f4')/255.
    x=a[...,:3].astype('f4')+(1-al[...,None]/255.)*np.array([250,248,240])*b[...,None];x=np.where(b[...,None]>.01,x/np.maximum(b[...,None],.01),0);return np.dstack([np.clip(x,0,255),b*255]).astype('u1')
# ---- embroidered rose: closed outlines with colour, stitched in order
def rose():
    L=[];rg=np.random.default_rng(6)
    def leaf(x,y,a,l,w):
        p=Pt();p.moveTo(0,0);p.cubicTo(l*.3,-w,l*.7,-w,l,0);p.cubicTo(l*.7,w,l*.3,w,0,0);p.close();m=skia.Matrix();m.setRotate(a);m.postTranslate(x,y);p.transform(m);return p
    def stem(q,w):
        p=Pt();p.moveTo(*q[0]);p.cubicTo(*q[1],*q[2],*q[3]);pa=skia.Paint(Style=skia.Paint.kStroke_Style,StrokeWidth=w,StrokeCap=skia.Paint.kRound_Cap);o=Pt();pa.getFillPath(p,o);return o
    G1,G2=(.004,.20,.09),(.012,.33,.13)
    L.append((stem([(0,120),(30,260),(-40,380),(10,520)],24),G1))
    for x,y,a,l,w,c in((8,330,-28,230,62,G2),(-6,400,205,220,60,G1),(18,250,150,170,48,G2)):L.append((leaf(x,y,a,l,w),c))
    cols=[(.30,.002,.02),(.52,.006,.03),(.72,.012,.035),(.90,.05,.05),(1.,.16,.07),(1.,.35,.14)]
    rr=[(205,5),(158,5),(112,4),(70,3),(34,2)]
    for k,(r,n) in enumerate(rr):
        for i in range(n):
            a0=i*360/n+k*37+rg.uniform(-6,6);sp=360/n*1.22;p=Pt();w=62 if k<2 else 50 if k<3 else 36;ts=np.radians(np.linspace(a0,a0+sp,24));u=np.linspace(-1,1,24);o=r+ (1-u*u)*18;i_=r-w*(1-np.abs(u)**2.2)
            q=np.concatenate([np.stack([o*np.cos(ts),o*np.sin(ts)*.94-20],1),np.stack([i_*np.cos(ts),i_*np.sin(ts)*.94-20],1)[::-1]]);L.append((poly([tuple(z) for z in q]),cols[min(5,k+(i%2))]))
    p=Pt();p.addCircle(0,-20,20);L.append((p,cols[5]));return L
