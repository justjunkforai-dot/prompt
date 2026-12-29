from eng import *;import sk,skia;from s04 import STRIPE,sdf
_pr={}
def printtex(E,k):
    n='p_'+k
    if n not in E.texs:
        a=cv2.imread(f'{T}/{n}.png',-1);a=cv2.cvtColor(a,cv2.COLOR_BGRA2RGBA);a[...,:3][a[...,3]<3]=0
        # bleed colour under transparent edge to avoid fringes
        E.tex(n,a,wrap=False);_pr[k]=a.shape[0]/a.shape[1]
    return n,_pr[k]
# all-in-one garment: uP1.x stripes amount, .y flat (unlit) amount, uP0 as in garment; uTexB unused; uQ stripes centre/height, uT time
MATS['tee']='''uniform vec4 uQ;uniform float uT,uAmp;'''+STRIPE+'''void mat_(inout Mat m){vec4 w=texture(uWeave,U*uWeaveS);vec3 nn=normalize(vec3((w.xy*2.-1.)*uWeaveN,1.));m.ao=X.r*mix(1.,w.z,.3);
 float hd=min(X.g,X.b);float rib=smoothstep(.17,.15,X.b);m.base*=mix(.85,1.08,w.z);
 bool front=K<.5;bool side=front==(uSide>.5);vec2 q=(U-uPrint.xy)/uPrint.zw;if(uSide<.5)q.x=-q.x;q+=.5;q.y=1.-q.y;
 if(uP1.x>0.){vec2 r=(U-uQ.xy)/uQ.z;vec3 s=stripes(r,uT,uAmp,.004);m.base=mix(m.base,s*mix(.85,1.05,w.z),uP1.x);m.sheen*=.5;}
 if(gl_FrontFacing&&side&&uP0.x>0.&&all(greaterThan(q,vec2(0)))&&all(lessThan(q,vec2(1)))){vec4 t=texture(uTex,q);float a=t.a*uP0.x;m.base=mix(m.base,t.rgb*mix(.86,1.05,w.z),a);m.rough=mix(m.rough,.5,a*uP0.y);m.sheen*=1.-a*.85;m.emit+=t.rgb*a*uP0.z;nn=mix(nn,vec3(0,0,1),a*.5);if(uP1.z>0.){m.emit=mix(m.emit,t.rgb*mix(1.,mix(.8,1.06,w.z),uP1.w),a*uP1.z);m.base*=1.-a*uP1.z;m.sheen*=1.-a*uP1.z;}}
 float ds=length(uCam-P);nn=mix(nn,vec3(0,0,1),smoothstep(.5,2.2,ds)*.8);m.n=bump(m.n,P,U,normalize(nn));if(!gl_FrontFacing){m.base*=.5;m.ao*=.55;}
 if(uP1.y>0.){m.emit=m.base*uP1.y;m.base*=1.-uP1.y;m.sheen*=1.-uP1.y;}}'''
TWIST='''void deform(inout vec3 q,inout vec3 m){float k=clamp(-q.y/.7,0.,1.);float a=uBend.x*k*k+uBend.x*.5*abs(q.x)*2.;q.xz*=1.+uBend.y*k*1.;q.y+=uBend.z*abs(q.x)*k;float c=cos(a),s=sin(a);mat2 R=mat2(c,s,-s,c);q.xz=R*q.xz;m.xz=R*m.xz;}'''
def word(E,name,txt,face='anton',size=600,track=6,pad=80):
    n='w_'+name
    if n not in E.texs:
        p=sk.text_path(face,txt,size,0,0,track=track,align='l');b=p.computeTightBounds();W=int(b.width()+pad);H=int(b.height()+pad*.55);s=sk.Surf(W,H);s.c.clear(0);p.offset(pad/2-b.left(),pad*.275-b.top());s.c.drawPath(p,sk.P((1,1,1)));a=sk.straight(s.np());a[...,:3]=255;E.tex(n,a);E.asp=getattr(E,'asp',{});E.asp[n]=W/H
    return n,E.asp[n]
MATS['wall']='''uniform vec3 uInk;uniform vec4 uRow;void mat_(inout Mat m){vec2 p=(U-.5)*uP0.xy;float r=p.y/uRow.x+uRow.w;float i=floor(r);float f=fract(r);float sg=mod(i,2.)<.5?1.:-1.;vec2 q=vec2((p.x+sg*uRow.z)/(uRow.x*uRow.y)+i*.37,(f-.5)/.94+.5);float a=(q.y>0.&&q.y<1.)?texture(uTex,q).a:0.;m.base=mix(uBase,uInk,a*uP0.z);m.ao=1.;m.sheen=0.;}'''
def spin(t,beats,lead=.24):
    """angle and speed: faces the lens on each beat, whips 180 before the next"""
    a=0.
    for b in beats:
        u=pr(b-lead,b+.05,t);a+=math.pi*eio(u,2.6)
    return a
