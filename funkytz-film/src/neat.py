"""neat stitched words for the ending: clean satin columns; small lines use Archivo Black because its Y has a long stem and its counters stay open"""
from satin2 import *
import io,contextlib
def ab(t,size,track):return sk.text_path('archivoblack',t,size,0,0,track=track)
def neat(p,W,pitch,over=-.003,R=3000,**k):
    with contextlib.redirect_stdout(io.StringIO()):o,h=satin2(p,W,pitch,R=R,over=over,**k)
    return o,h
# threads of the ending: same silk, plus a soft bar of light that wanders over them and single fibres that catch it
MATS['silk2']=MATS['silk'].rstrip()[:-1]+'''float bd=P.x+P.y*.45-uP1.x;float bar=uP1.y*exp(-bd*bd*uP1.z);float hh=fract(sin(IC.a*91.7+floor(P.x*31.)*3.1+floor(P.y*29.)*7.3)*4375.5);float tw=pow(max(0.,sin(uTime*1.7+hh*40.)),24.)*uP1.w;m.emit+=c*(bar*(.35+.65*pf)+tw*sp*2.2);}'''
def bar(rt):
    """x position and strength of the wandering light for the held lock-up"""
    x,a=-9.,0.
    for t0,t1,k in((8.95,10.15,.34),(10.40,11.45,.62),(11.55,12.45,.30)):
        if t0<rt<t1:u=(rt-t0)/(t1-t0);x=mix(-5.6,4.6,u*u*(3-2*u)*.5+u*.5);a=k*math.sin(math.pi*u)**.6
    return float(x),float(a)
