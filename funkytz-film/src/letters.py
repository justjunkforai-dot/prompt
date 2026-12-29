"""die-cut vinyl letters and chenille varsity patches"""
from eng import *;import sk,skia
def _path(txt,size,track=0):p=sk.text_path('dela',txt,size,0,0,track=track,align='l');b=p.computeTightBounds();p.offset(-b.left(),-b.top());return p,b.width(),b.height(),b
def sticker_word(E,word,col,size=420):
    """one texture per letter: white die-cut border, flat ink, printed highlight. returns [(tex, x centre, w, h)] in letter heights"""
    out=[];f=sk.font('dela',size);x=0.;H=size*.78
    for i,ch in enumerate(word):
        n=f'vl_{ch}_{abs(hash(col))%9999}';adv=f.getWidths(f.textToGlyphs(ch))[0]
        p=sk.text_path('dela',ch,size,0,0,align='l');b=p.computeTightBounds();pad=58;W=int(b.width()+2*pad);Hh=int(b.height()+2*pad)
        if n not in E.texs:
            s=sk.Surf(W,Hh);c=s.c;c.clear(0);p.offset(pad-b.left(),pad-b.top());o=sk.P((.95,.94,.92),1,stroke=66);o.setStrokeJoin(skia.Paint.kRound_Join);c.drawPath(p,o);c.drawPath(p,sk.P((.95,.94,.92)));c.drawPath(p,sk.P(col))
            c.save();c.clipPath(p,doAntiAlias=True);hi=sk.P(tuple(np.minimum(1,np.array(col)*1.0+.10)));q=skia.Path();q.moveTo(0,0);q.lineTo(W*.72,0);q.lineTo(W*.30,Hh);q.lineTo(0,Hh);q.close();c.drawPath(q,hi);c.restore();E.tex(n,sk.straight(s.np()),wrap=False)
        out.append((n,(x+b.left()+b.width()/2)/H,W/H,Hh/H,-(b.top()+b.height()/2)/H));x+=adv*.97+10
    w=x/H;return [(n,cx-w/2,a,h,cy-.5) for n,cx,a,h,cy in out],w
def chenille(E,word,col,felt,size=360,seed=1):
    """varsity patch: felt base, satin-stitched edge, looped chenille pile"""
    n='ch_'+word
    if n in E.texs:return n,E.asp[n]
    rng=np.random.default_rng(seed);p,w,h,_=_path(word,size,10);pad=70;W,H=int(w+2*pad),int(h+2*pad);p.offset(pad,pad);s=sk.Surf(W,H);c=s.c;c.clear(0);R=skia.Paint.kRound_Join
    def st(col_,wd):q=sk.P(col_,1,stroke=wd);q.setStrokeJoin(R);return q
    c.drawPath(p,st(felt,104));c.drawPath(p,sk.P(felt))
    # felt fibres
    a=s.np().copy();m=a[...,3]>200;ys,xs=np.where(m);i=rng.integers(0,len(ys),9000)
    for k in i:
        ang=rng.uniform(0,6.28);l=rng.uniform(5,14);c.drawLine(float(xs[k]),float(ys[k]),float(xs[k]+l*np.cos(ang)),float(ys[k]+l*np.sin(ang)),sk.P(tuple(np.clip(np.array(felt)*rng.uniform(.75,1.35),0,1)),.35,stroke=1.4))
    # satin edge: short threads across the outline
    ed=tuple(np.clip(np.array(col)*.80,0,1));c.drawPath(p,st(tuple(np.array(ed)*.45),36));it=skia.PathMeasure(p,False)
    while True:
        L=it.getLength();d=0.
        while d<L:
            pos,tan=it.getPosTan(d);t=np.array([tan.x(),tan.y()]);nr=np.array([-t[1],t[0]]);q=np.array([pos.x(),pos.y()]);g=rng.uniform(.82,1.18);c.drawLine(*(q-nr*16+t*3).tolist(),*(q+nr*16-t*3).tolist(),sk.P(tuple(np.clip(np.array(ed)*g,0,1)),1,stroke=3.4));d+=3.1
        if not it.nextContour():break
    # chenille loops
    c.save();q=sk.text_path('dela',word,size,0,0,track=10,align='l');k=sk.P((1,1,1),1,stroke=26);k.setStrokeJoin(R);c.clipPath(p,doAntiAlias=True)
    s2=sk.Surf(W,H);s2.c.clear(0);s2.c.drawPath(p,sk.P((1,1,1)));er=cv2.erode((s2.np()[...,3]>128).astype('u1'),cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(21,21)));ys,xs=np.where(er>0);o=rng.permutation(len(ys));c.restore();c.save()
    r=9;used=np.zeros((H//r+2,W//r+2),bool);pts=[]
    for k in o:
        y,x=ys[k],xs[k]
        if not used[y//r,x//r]:used[y//r,x//r]=True;pts.append((x,y))
    im=skia.Image.fromarray(np.ascontiguousarray(np.zeros((1,1,4),'u1')))
    c.drawPath(p,sk.P(tuple(np.array(col)*.42)) if False else sk.P(tuple(np.array(col)*.0),0))
    for x,y in pts:
        g=rng.uniform(.72,1.12);rr=rng.uniform(6.5,9.5);a0=rng.uniform(0,360);c.drawCircle(float(x)+1.5,float(y)+2.5,rr+1,sk.P(tuple(np.array(col)*.40),.55))
        for j,(f_,w_) in enumerate(((.62,5.2),(1.,3.4),(1.22,1.4))):c.drawArc(skia.Rect.MakeLTRB(x-rr,y-rr,x+rr,y+rr),a0+j*14,250-j*40,False,sk.P(tuple(np.clip(np.array(col)*g*f_,0,1)),1,stroke=w_))
    c.restore();E.tex(n,sk.straight(s.np()),wrap=False);E.asp=getattr(E,'asp',{});E.asp[n]=W/H;return n,W/H
def cap_y(H,w,W):
    """a Y nobody can take for a V: the arms meet at half height, long straight stem. H cap height, w stem width, W width"""
    j=H*.50;sl=(H-j)/(W/2-w/2);a=w*1.26;p=skia.Path();q=[(0,H),(a,H),(W/2,H-(W/2-a)*sl),(W-a,H),(W,H),(W/2+w/2,j),(W/2+w/2,0),(W/2-w/2,0),(W/2-w/2,j)]
    for i,(x,y) in enumerate(q):(p.lineTo if i else p.moveTo)(x,-y)
    p.close();return p
def heavy(txt,size,track=.03,face='archivoblack',letters=False):
    """word in the wide heavy cut with open gaps and the long-stemmed Y; baseline at 0. letters=True: one path per letter"""
    f=sk.font(face,size);g=lambda c:sk.text_path(face,c,size,0,0,align='l');H=-g('H').computeTightBounds().top();w=g('I').computeTightBounds().width();x=0.;o=[];kern={('Y','O'):-.05,('R','Y'):-.045,('N','Y'):-.02,('Y','T'):-.03,('A','N'):-.01,('R','T'):-.035,('T','S'):-.01}
    for i,c in enumerate(txt):
        if c==' ':x+=size*.34;continue
        p=cap_y(H,w*.98,H*1.10) if c=='Y' else g(c);b=p.computeTightBounds();q=skia.Path(p);q.offset(x-b.left(),0);o.append(q);x+=b.width()+size*(track+.045+(.02 if c in 'HINDM' else 0)*0+kern.get((c,txt[i+1] if i+1<len(txt) else ''),0))
    if letters:return o
    p=skia.Path();[p.addPath(q) for q in o];return p
def varsity(E,word,col,felt,size=400,seed=1,view=False):
    """varsity patch, second version: felt cut round the word with a running stitch, letters filled with orderly rows of chenille loops that follow the outline. All gaps stay open"""
    n='vs_'+word
    if not view and n in E.texs:return n,E.asp[n]
    rng=np.random.default_rng(seed);p=heavy(word,size,.055);b=p.computeTightBounds();rim=34;pad=rim+34;W,H=int(b.width()+2*pad),int(b.height()+2*pad);p.offset(pad-b.left(),pad-b.top());s=sk.Surf(W,H);c=s.c;c.clear(0);R=skia.Paint.kRound_Join
    def st(col_,wd):q=sk.P(col_,1,stroke=wd);q.setStrokeJoin(R);return q
    c.drawPath(p,st((1,1,1),rim*2));c.drawPath(p,sk.P((1,1,1)));F=s.np()[...,3].copy();F=cv2.GaussianBlur(cv2.morphologyEx(F,cv2.MORPH_CLOSE,cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(25,25))),(0,0),1.);hc,_=cv2.findContours((F>127).astype('u1'),cv2.RETR_EXTERNAL,cv2.CHAIN_APPROX_NONE);fi=np.zeros_like(F);cv2.drawContours(fi,hc,-1,255,-1);F=np.maximum(F,cv2.erode(fi,np.ones((3,3))));g=sk.Surf(W,H);g.c.clear(0);g.c.drawPath(p,sk.P((1,1,1)));M=g.np()[...,3].copy();d=cv2.distanceTransform((M>127).astype('u1'),cv2.DIST_L2,5);dF=cv2.distanceTransform((F>127).astype('u1'),cv2.DIST_L2,5)
    # felt: matted fibres, a little lighter on the cut edge, darker under the letters
    fb=cv2.GaussianBlur(rng.normal(0,1,(H,W)).astype('f4'),(0,0),1.1);fb+=cv2.GaussianBlur(rng.normal(0,1,(H,W)).astype('f4'),(0,0),4.)*2.4;fb/=fb.std();sh=cv2.GaussianBlur(np.roll(np.roll(M,5,0),3,1).astype('f4')/255.,(0,0),5.);fl=np.array(felt)[None,None]*(1+.085*fb+.35*np.exp(-dF/3.5))[...,None]*(1-.55*sh)[...,None];o=srgb(np.clip(fl,0,1))*255
    c.clear(0);im=np.dstack([(o*(F[...,None]/255.)),F]).clip(0,255).astype('u1');c.drawImage(skia.Image.fromarray(np.ascontiguousarray(im),skia.kRGBA_8888_ColorType),0,0)
    # running stitch along the edge of the felt
    cs,_=cv2.findContours((dF>11).astype('u1'),cv2.RETR_CCOMP,cv2.CHAIN_APPROX_NONE);tc=tuple(np.clip(np.array(felt)*2.2+.05,0,1))
    from scipy.ndimage import gaussian_filter1d as gf
    def even(q,step,sm=3.):
        q=q[:,0].astype(float);q=gf(q,sm,axis=0,mode='wrap');q=np.vstack([q,q[:1]]);l=np.concatenate([[0],np.cumsum(np.hypot(*np.diff(q,axis=0).T))]);m=max(3,int(round(l[-1]/step)));u=np.arange(m)/m*l[-1];P=np.stack([np.interp(u,l,q[:,i]) for i in(0,1)],1);u2=u+1.5;return P,nz_(np.stack([np.interp(u2%l[-1],l,q[:,i]) for i in(0,1)],1)-P)
    nz_=lambda v:v/(np.linalg.norm(v,axis=1,keepdims=True)+1e-9)
    for q in cs:
        if len(q)<120:continue
        P,T_=even(q,17.)
        for a,t in zip(P,T_):A_=a-t*5.2;B_=a+t*5.2;c.drawLine(A_[0]+1,A_[1]+1.8,B_[0]+1,B_[1]+1.8,sk.P((0,0,0),.40,stroke=4.2));c.drawLine(*A_.tolist(),*B_.tolist(),sk.P(tc,1,stroke=3.4))
    # chenille: rows of slanted loops, one row inside the other
    c.drawPath(p,sk.P(tuple(np.array(col)*.30)));lv=6.2;pit=10.6;row=0
    while True:
        m=(cv2.GaussianBlur(d,(0,0),1.2)>lv).astype('u1')
        if m.sum()<60:break
        cs,_=cv2.findContours(m,cv2.RETR_CCOMP,cv2.CHAIN_APPROX_NONE);k=1 if row%2 else -1
        for q in cs:
            if len(q)<16:continue
            P,T_=even(q,6.9,2.2 if row else 1.4);Nn=np.stack([-T_[:,1],T_[:,0]],1)
            for i,(a,t,nn) in enumerate(zip(P,T_,Nn)):
                v=t*.62+nn*.80*k;v/=np.linalg.norm(v);h=6.1 if row else 6.4;A_=a-v*h;B_=a+v*h;lt=.90+.12*float(-t[0]*.0-nn[1]*.0)+rng.uniform(-.05,.05);x=np.array(col)*lt
                c.drawLine(A_[0]+.8,A_[1]+1.4,B_[0]+.8,B_[1]+1.4,sk.P(tuple(np.array(col)*.28),.75,stroke=7.4));c.drawLine(*A_.tolist(),*B_.tolist(),sk.P(tuple(np.clip(x*.66,0,1)),1,stroke=6.4));e=-.9;c.drawLine(A_[0]*.86+B_[0]*.14+e*.6,A_[1]*.86+B_[1]*.14+e,B_[0]*.86+A_[0]*.14+e*.6,B_[1]*.86+A_[1]*.14+e,sk.P(tuple(np.clip(x*.98,0,1)),1,stroke=3.9));c.drawLine(A_[0]*.7+B_[0]*.3+e,A_[1]*.7+B_[1]*.3+e*1.5,B_[0]*.7+A_[0]*.3+e,B_[1]*.7+A_[1]*.3+e*1.5,sk.P(tuple(np.clip(x*1.25+.02,0,1)),.9,stroke=1.5))
        lv+=pit;row+=1
    a=sk.straight(s.np()).astype('f4');pf=np.clip(d/26.,0,1);pf=np.sqrt(1-(1-pf)**2);gy,gx=np.gradient(cv2.GaussianBlur(pf,(0,0),4.));lt=np.clip(1-(gx*.5+gy*.8)*4.2,.80,1.10);a[...,:3]*=np.where(d>0,lt*(1.02+.12*pf),1.)[...,None];a=a.clip(0,255).astype('u1')[26:-26,26:-26].copy();H,W=a.shape[:2]
    if view:return a
    E.tex(n,a,wrap=False);E.asp=getattr(E,'asp',{});E.asp[n]=W/H;return n,W/H
if __name__=='__main__':
    E=Eng(64,64);T0=__import__('time').time();r=[]
    L,w=sticker_word(E,'STICKERS',CREAM);print(w,L[0]);n,a=chenille(E,'HOODIES',CREAM,MAROON);print(n,a,'%.1fs'%(__import__('time').time()-T0));g=lambda n:np.frombuffer(E.texs[n].read(),'f2').reshape(E.texs[n].size[1],E.texs[n].size[0],4).astype('f4')
    i=g(n);i=srgb(i[...,:3])*i[...,3:]+np.array([.1,.6,.65])*(1-i[...,3:]);j=g(L[0][0]);j=srgb(j[...,:3])*j[...,3:]+np.array([.1,.6,.65])*(1-j[...,3:]);j=cv2.resize(j,(int(j.shape[1]*i.shape[0]/j.shape[0]),i.shape[0]));cv2.imwrite('../out/let.jpg',(np.hstack([i,j])[...,::-1]*255).clip(0,255))
