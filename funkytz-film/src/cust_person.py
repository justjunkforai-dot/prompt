"""the customiser on a real person: only the cloth takes the picked colour (its own folds stay), the colour sweeps over wall and tee in one wave, the print lies on the chest"""
from tee import *
import ppl
F='cust-tee';CX,CY,PW,PH=-.0405,-.0750,.300,.360   # middle and size of the print, in photo heights
FLO='''uniform vec4 uWv;float wave(vec3 p){float d=length((p.xy-uWv.xy)*vec2(1.,1.))+.05*vn(p.xy*6.);return smoothstep(uWv.z+.010,uWv.z-.010,d);}float crest(vec3 p){float d=length(p.xy-uWv.xy)+.05*vn(p.xy*6.);float x=(uWv.z-d);return uWv.w*smoothstep(-.012,.004,x)*smoothstep(.17,.0,x);}
'''
# uC0/uC1: cloth before / after the wave (.w: 0 the photo as it is, 1 dyed) ; uTexB: B coarse light, G folds, R tee
MATS['custp']=FLO+'''uniform vec4 uWrap,uSw,uC0,uC1;uniform float uFl,uTh;
vec3 dye(vec3 ph,vec4 c,vec4 k,float l){float hi=k.r*1.5,z=k.g*1.5;float f=clamp(z/max(hi,.05),.35,1.5);float dk=1.-smoothstep(.02,.12,max(c.r,max(c.g,c.b)));float s=pow(clamp(hi,0.,1.25),mix(1.5,1.9,dk))*pow(f,mix(2.7,4.2,dk));vec3 d=c.rgb*s*mix(1.62,1.02,dk);d+=vec3(.0062,.0065,.0072)*dk*pow(f,9.)*hi+vec3(.012)*(1.-dk)*pow(f,7.)*hi;return mix(ph,d,c.w);}
void mat_(inout Mat m){vec4 t=texture(uTex,U);if(t.a<uTh)discard;vec4 k=texture(uTexB,U);m.a=1.;vec3 n=normalize(N);float l=dot(n,normalize(vec3(uSw.x,.35,.8)));float w=wave(P);
 vec3 a=dye(t.rgb,uC0,k,l),b=dye(t.rgb,uC1,k,l);vec3 c=mix(t.rgb,mix(a,b,w),k.b);c=c*.95*(.80+.26*l+uFl);c+=(uC1.w>.5?uC1.rgb*1.3+.10:vec3(.3))*crest(P)*k.b;
 float e=smoothstep(.98,.25,X.r);c+=uWrap.rgb*e*uWrap.w*.34*(.30+.70*smoothstep(-.2,.7,n.y+.3*n.x));m.base=vec3(0);m.ao=0.;m.sheen=0.;m.rough=1.;m.emit=c;}'''
MATS['custi']=FLO+'''uniform vec4 uC0,uC1;void mat_(inout Mat m){vec4 t=texture(uTex,U);if(t.a<.02)discard;vec4 g=texture(uWeave,U*vec2(26.,31.));m.a=t.a*uAlpha;m.base=vec3(0);m.ao=0.;m.sheen=0.;m.rough=1.;float w=wave(P);vec3 c=mix(uC0.rgb,uC1.rgb,w);vec4 k=texture(uTexB,X.gb);float hi=k.r*1.5,f=clamp(k.g*1.5/max(hi,.05),.5,1.3);m.emit=c*pow(clamp(hi,.3,1.2),1.1)*pow(f,2.2)*mix(.88,1.05,g.z)*1.04+vec3(.012)*pow(f,6.)*hi+uP1.x*c+crest(P)*.25;}'''
MATS['floodw']=FLO+'void mat_(inout Mat m){m.base=mix(uP1.rgb,uBase,wave(P));m.sheen=0.;m.emit=uBase*crest(P)*.22;}'
_m={}
def cloth(E):
    if E not in _m:
        a=cv2.imread(ppl.CUT+F+'_m.png');k=2200/max(a.shape[:2]);a=cv2.resize(a,None,fx=k,fy=k,interpolation=cv2.INTER_AREA) if k<1 else a;b=np.empty(a.shape[:2]+(4,),'u1');b[...,:3]=a[...,::-1];b[...,3]=255;b[...,:3]=np.dstack([a[...,0],a[...,1],a[...,2]]);E.tex('cust_m',b,srgb8=False,wrap=False);_m[E]=chest(E)
    return _m[E]
def chest(E,nx=110,ny=132):
    m=ppl.person(E,F);Z,asp=m.zf;H,W=Z.shape;X_,Y_,I=grid(nx,ny,PW,PH);x=X_+CX;y=Y_+CY;px=((x/asp+.5)*(W-1)).astype('f4');py=((.5-y)*(H-1)).astype('f4');L=cv2.GaussianBlur(m.lum,(0,0),1.5);B=cv2.GaussianBlur(m.lum,(0,0),26)+.05;gy,gx=np.gradient(cv2.GaussianBlur(m.lum,(0,0),3.)/B);s=lambda a:cv2.remap(a.astype('f4'),px,py,cv2.INTER_LINEAR)
    q=np.clip(1+(s((L+.05)/B)-1)*2.4,.62,1.18);x=x+np.clip(s(gx)*.10,-.0045,.0045);y=y-np.clip(s(gy)*.10,-.0045,.0045)
    return Mesh(E,np.stack([x,y,s(Z)+.003],-1).reshape(-1,3),np.tile([0,0,1.],(x.size,1)),I,np.stack([X_/PW+.5,.5-Y_/PH],-1).reshape(-1,2),ext=np.stack([q,x/asp+.5,.5-y,q],-1).reshape(-1,4))
def draw(E,M,c0,c1,i0,i1,wv,wrap=ORANGE,sw=-.6,fl=0.,wr=.24,pop=0.,flash=0.,tex='namep'):
    """c0,c1 = (rgb, dyed?) before/after the wave, i0,i1 = ink"""
    p=cloth(E);m=ppl.person(E,F);E.draw(m,'custp',M,cut=.5,tex='pp_'+F,texb='cust_m',uTh=.03+.94*((E.si*.6180339887+.31)%1.),uWrap=tuple(np.array(wrap)[:3])+(wr,),uSw=(sw,0,0,0),uFl=fl,uC0=c0,uC1=c1,uWv=wv,uAlpha=1.,uSpec=0.)
    E.draw(p,'custi',M@tr(CX,CY,0)@sc(1+pop)@tr(-CX,-CY,0),tex=tex,texb='cust_m',blend=True,cast=False,uC0=tuple(i0)+(1,),uC1=tuple(i1)+(1,),uWv=wv,uP1=(flash,0,0,0),uSpec=0.)
