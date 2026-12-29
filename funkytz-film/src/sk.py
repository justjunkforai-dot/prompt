"""Skia helpers: fonts, fitted glyph cells, surfaces"""
import skia,numpy as np
F='/tmp/claude-0/s/605899061506/scratchpad/assets/fonts/'
_t={}
def face(n,wdth=None,wght=None):
    k=(n,wdth,wght)
    if k not in _t:
        t=skia.Typeface.MakeFromFile(F+n+'.ttf')
        if wdth is not None:
            C=skia.FontArguments.VariationPosition.Coordinate;tag=lambda s:int.from_bytes(s.encode(),'big')
            c=skia.FontArguments.VariationPosition.Coordinates([C(tag('wdth'),wdth),C(tag('wght'),wght)]);a=skia.FontArguments();a.setVariationDesignPosition(skia.FontArguments.VariationPosition(c));t=t.makeClone(a)
        _t[k]=t
    return _t[k]
def font(n,size,**k):f=skia.Font(face(n,**k),size);f.setEdging(skia.Font.Edging.kAntiAlias);f.setSubpixel(True);f.setLinearMetrics(True);return f
_p={}
def glyph(n,ch,**k):
    key=(n,ch,tuple(sorted(k.items())))
    if key not in _p:
        f=font(n,1000,**k);g=f.textToGlyphs(ch);p=skia.Path();x=0
        for i,w in zip(g,f.getWidths(g)):
            q=f.getPath(i)
            if q:p.addPath(q,x,0)
            x+=w
        _p[key]=(p,p.computeTightBounds(),x)
    return _p[key]
def text_path(n,s,size,cx=0,cy=0,track=0,align='c',**k):
    """path of a line of text; cx is centre/left/right, cy is baseline"""
    f=font(n,size,**k);g=f.textToGlyphs(s);w=f.getWidths(g);W=sum(w)+track*(len(g)-1);x=cx-(W/2 if align=='c' else 0 if align=='l' else W);p=skia.Path()
    for i,a in zip(g,w):
        q=f.getPath(i)
        if q:p.addPath(q,x,cy)
        x+=a+track
    return p
def cell(c,n,ch,x,y,w,h,paint,**k):
    """draw a glyph stretched to exactly fill a cell"""
    if w<1 or h<1:return
    p,b,_=glyph(n,ch,**k);m=skia.Matrix();m.setRectToRect(b,skia.Rect.MakeXYWH(x,y,w,h),skia.Matrix.kFill_ScaleToFit);q=skia.Path();p.transform(m,q);c.drawPath(q,paint)
def col(l,a=1.):
    """linear rgb tuple -> skia sRGB colour"""
    l=np.clip(np.asarray(l,'f8'),0,1);s=np.where(l<=.0031308,l*12.92,1.055*l**(1/2.4)-.055);return skia.Color4f(float(s[0]),float(s[1]),float(s[2]),a)
def P(l,a=1.,stroke=None,**k):
    p=skia.Paint(AntiAlias=True);p.setColor4f(col(l,a),None)
    if stroke:p.setStyle(skia.Paint.kStroke_Style);p.setStrokeWidth(stroke);p.setStrokeJoin(skia.Paint.kRound_Join);p.setStrokeCap(skia.Paint.kRound_Cap)
    return p
class Surf:
    def __init__(s,W,H):s.W,s.H=W,H;s.a=np.zeros((H,W,4),'u1');s.s=skia.Surface(s.a,colorType=skia.kRGBA_8888_ColorType);s.c=s.s.getCanvas()
    def np(s):s.s.flushAndSubmit() if hasattr(s.s,'flushAndSubmit') else None;return s.a
def straight(a):
    """premultiplied u8 -> straight u8"""
    al=a[...,3:4].astype('f4');o=a.copy();o[...,:3]=np.where(al>0,np.minimum(255,a[...,:3]*255./np.maximum(al,1)),a[...,:3]);return o
def img(path):return skia.Image.open(path)
