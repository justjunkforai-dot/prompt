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
if __name__=='__main__':
    E=Eng(64,64);T0=__import__('time').time();r=[]
    L,w=sticker_word(E,'STICKERS',CREAM);print(w,L[0]);n,a=chenille(E,'HOODIES',CREAM,MAROON);print(n,a,'%.1fs'%(__import__('time').time()-T0));g=lambda n:np.frombuffer(E.texs[n].read(),'f2').reshape(E.texs[n].size[1],E.texs[n].size[0],4).astype('f4')
    i=g(n);i=srgb(i[...,:3])*i[...,3:]+np.array([.1,.6,.65])*(1-i[...,3:]);j=g(L[0][0]);j=srgb(j[...,:3])*j[...,3:]+np.array([.1,.6,.65])*(1-j[...,3:]);j=cv2.resize(j,(int(j.shape[1]*i.shape[0]/j.shape[0]),i.shape[0]));cv2.imwrite('../out/let.jpg',(np.hstack([i,j])[...,::-1]*255).clip(0,255))
