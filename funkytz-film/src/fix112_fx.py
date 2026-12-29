"""helpers for the dunes and the ending: clean out-of-focus dust, chrome that mirrors the desert, thread that really goes through the eye"""
from eng import *;import needle
from scipy.interpolate import CubicSpline
# steel with the desert mirrored in it (uP0.x = strength); no speckle inside the eye
MATS['steel112']='''void mat_(inout Mat m){vec3 R=reflect(normalize(P-uCam),m.n);float q=1.-smoothstep(7.2,8.2,U.x);float s=.5+(vn(vec2(U.x*3.,U.y*900.))*.5+vn(vec2(U.x*11.,U.y*2600.))*.5-.5)*mix(1.,q,uP0.x);m.rough=uRough*(.7+.7*s);m.n=normalize(m.n+(s-.5)*.05*normalize(cross(m.n,vec3(1,0,0))));
float az=pow(max(dot(normalize(R.xz+1e-4),normalize(vec2(1.,-.16))),0.),2.);vec3 g=vec3(.036,.024,.020)*(.7+.8*az);vec3 k=mix(vec3(.62,.23,.065)*(.45+1.5*az),vec3(.030,.018,.032),1.-exp(-max(R.y,0.)*3.6));m.emit+=uP0.x*m.base*mix(g,k,smoothstep(-.05,.06,R.y));}'''
MATS['bok112']='void mat_(inout Mat m){float d=length(U-.5)*2.;m.base=vec3(0);m.ao=0.;m.sheen=0.;m.a=d<1.?1.:0.;float e=clamp(uP0.x,.04,1.);m.emit=uEmit*(1.+.35*uP0.y*smoothstep(.55,.95,d))*smoothstep(1.,1.-e,d);}'
def dust(E,card,pts,sizes,col,e,f,B,fd,ap,gain=1.):
    """each mote is one soft disc of its true blur size, drawn on the focus plane so the lens samples never split it into dots"""
    for p,s in zip(pts,sizes):
        d=float(np.dot(p-e,f))
        if d<.35:continue
        r0=.5*s*fd/d;c=ap*abs(d-fd)/d;r=math.hypot(r0,c)+1e-5;a=(r0/r)**1.25*gain*ss(.35,1.1,d);q=e+(p-e)*(fd/d);b=min(1,c/r)
        E.draw(card,'bok112',tr(*q)@B@sc(2*r),blend=True,add=True,cast=False,uEmit=tuple(np.asarray(col)*a),uSpec=0.,uP0=(1.-.72*b**3,b**3,0,0))
def threaded(M,back,n=44,tail=.95,side=1.,at=9.40):
    """points of a thread end that passes through the needle's eye and joins `back` (first points of the trailing thread)"""
    o=lambda x,y,z:(M@np.array([x,y,z,1.]))[:3]
    x=nz(M[:3,0]);z=nz(M[:3,2])*side;y=nz(M[:3,1]);H=o(at,0,0);k=np.linalg.norm(M[:3,0])*10/5.4
    P=[H+k*(x*tail*1.15+z*.17-y*.30),H+k*(x*tail*.62+z*.24-y*.09),H+k*(x*.24+z*.17),H,H+k*(x*.22-z*.17),H+k*(x*.62-z*.20)]
    j=int(np.argmin(np.linalg.norm(back-(H+k*x*1.5),axis=1)));j=int(np.clip(j,3,len(back)-6));P+=[back[j],back[j+2]];P=np.array(P)
    d=np.concatenate([[0],np.cumsum(np.linalg.norm(np.diff(P,axis=0),axis=1)+1e-4)]);c=CubicSpline(d,P)(np.linspace(0,d[-2],n));return np.vstack([c,back[j+1:]]),n
