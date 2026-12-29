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
MATS['tee']='''uniform vec4 uQ;uniform float uT,uAmp,uRib;uniform vec2 uSlv,uTabP;uniform vec3 uCord;'''+STRIPE+'''
float ln(float g,float c,float w){float f=max(fwidth(g),1e-5);return smoothstep(w+f,w*.35,abs(g-c))*clamp(w*2.2/f,0.,1.);}
float dash(float s,float n){float f=fwidth(s*n);return mix(smoothstep(.12,.30,abs(fract(s*n)-.5)),.62,smoothstep(.25,.7,f));}
void mat_(inout Mat m){
 if(K>7.5){float ph=U.x*4.+U.y*190.,q=U.x*4.-U.y*190.;float b=abs(fract(ph)-.5)+abs(fract(q)-.5);if(K>8.5){m.base=vec3(.78,.76,.72);m.metal=1.;m.rough=.24;m.sheen=0.;}else{m.base=uCord*mix(.62,1.12,smoothstep(.2,.75,b));m.rough=.85;m.sheen=.15;m.ao=mix(.6,1.,b);}return;}
 vec4 w=texture(uWeave,U*uWeaveS*2.9);float wl=smoothstep(2.2,.5,fwidth(U.x*uWeaveS*2.9)*40.);vec2 nx=(w.xy*2.-1.)*uWeaveN*.85;m.ao=X.r*mix(1.,w.z,.22);m.base*=mix(.85,1.08,w.z);
 float ds=length(uCam-P);vec2 V=vec2(abs(U.x),U.y);bool slv=abs(U.x)>.33&&K<1.5;float s=slv?dot(V,uSlv):U.x;vec2 sd=slv?vec2(sign(U.x)*uSlv.x,uSlv.y):vec2(1.,0.);bool lip=K>2.5&&K<3.5;
 float wh=uClean*smoothstep(.12,.40,dot(uBase,vec3(.33)));m.base*=mix(.93+.14*vn(U*vec2(70.,260.))+.05*(vn(U*900.)-.5),.985+.03*vn(U*vec2(70.,260.)),wh);vec2 cr=vec2(vn(U*34.+3.)-.5,vn(U*34.+40.)-.5)+.6*vec2(vn(U*75.+7.)-.5,vn(U*75.+90.)-.5);nx+=cr*mix(.16,.055,wh);
 float st=0.,dt=0.,rb=0.;vec2 rd=sd;
 if(!lip&&K<1.5){
  if(uRib>.5){float z=smoothstep(.80,.77,X.g);rb=z;st+=ln(X.g,.835,.012)*dash(s,300.);dt+=ln(X.g,.785,.022);
   float pk=X.a;dt+=ln(pk,.38,.035);st+=ln(pk,.60,.022)*dash(U.x+U.y,300.);m.base*=1.+.05*smoothstep(.40,.46,pk);}
  else if(uRib>-.5){st+=(ln(X.g,.235,.012)+ln(X.g,.315,.012))*dash(s,330.);dt+=ln(X.g,.275,.05)*.35;
   float z=smoothstep(.17,.15,X.b);if(z>0.){float th=K<.5?atan(U.x,-U.y+.004)*34.:U.x*390.;vec2 d=K<.5?normalize(vec2(-U.y+.004,-U.x)+1e-5):vec2(1,0);float f=fwidth(th);float c=cos(th*6.2832);nx+=d*c*.55*z*clamp(1.2-f*2.,0.,1.);m.base*=1.-z*.16*(.5-.5*sin(th*6.2832))*clamp(1.2-f*2.,0.,1.);}
   dt+=ln(X.b,.175,.022)*.8;st+=ln(X.b,.235,.014)*dash(K<.5?atan(U.x,-U.y+.004)*.09:U.x,330.);}
  else{st+=(ln(X.g,.235,.012)+ln(X.g,.315,.012))*dash(s,330.)+ln(X.b,.44,.02)*dash(U.x,300.);dt+=ln(X.b,.38,.03);rb=smoothstep(.37,.34,X.b);}
 }else if(K>1.5&&K<2.5){st+=(ln(X.g,.62,.035)+ln(X.g,.80,.035))*dash(U.x,300.);dt+=ln(X.g,.71,.10)*.35;}
 if(rb>0.){float p=s*300.,f=fwidth(p),k=clamp(1.25-f*2.,0.,1.);nx+=rd*cos(p*6.2832)*.75*rb*k;m.base*=1.-rb*(.10+.22*(.5-.5*sin(p*6.2832))*k);m.ao*=1.-.12*rb;}
 m.base*=1.-.42*clamp(dt,0.,1.);m.ao*=1.-.35*clamp(dt,0.,1.);
 vec3 nn=normalize(vec3(nx,1.));
 bool leg=uRib<-.5&&K>1.5&&K<2.5&&O.x>0.;bool front=K<.5||leg;bool side=front==(uSide>.5)&&(K<1.5||leg);vec2 q=(U-uPrint.xy)/uPrint.zw;if(uSide<.5)q.x=-q.x;q+=.5;q.y=1.-q.y;
 if(uP1.x>0.&&K<1.5){vec2 r=(U-uQ.xy)/uQ.z;vec3 z=stripes(r,uT,uAmp,.004);m.base=mix(m.base,z*mix(.85,1.05,w.z),uP1.x);m.sheen*=.5;}
 float pa=0.;if(gl_FrontFacing&&side&&uP0.x>0.&&all(greaterThan(q,vec2(0)))&&all(lessThan(q,vec2(1)))){vec4 t=texture(uTex,q);float a=t.a*uP0.x;pa=a;m.base=mix(m.base,t.rgb*mix(.86,1.05,w.z),a);m.rough=mix(m.rough,.5,a*uP0.y);m.sheen*=1.-a*.85;m.emit+=t.rgb*a*uP0.z;nn=mix(nn,vec3(0,0,1),a*.5);if(uP1.z>0.){m.emit=mix(m.emit,t.rgb*mix(1.,mix(.8,1.06,w.z),uP1.w),a*uP1.z);m.base*=1.-a*uP1.z;m.sheen*=1.-a*uP1.z;}}
 st=clamp(st,0.,1.)*(1.-pa);
 bool in_=!gl_FrontFacing;float lb=0.;if(uTabP.x<5.){vec2 l=vec2(9.);if(in_&&K>.5&&K<1.5&&uRib<.5)l=(U-vec2(0.,-.058))/vec2(.062,.031)+.5;if(!in_&&K<.5)l=(U-uTabP)/vec2(.044,.022)+.5;
  if(all(greaterThan(l,vec2(0.)))&&all(lessThan(l,vec2(1.)))){lb=1.;m.base=texture(uTexB,vec2(l.x,1.-l.y)).rgb*.80;m.ao=1.;st=0.;nx=vec2(0.);nn=vec3(0,0,1);m.sheen=.02;m.rough=.6;}
  else{vec2 o=max(abs(l-.5)-.5,0.)*vec2(2.,1.);m.base*=1.-.35*exp(-dot(o,o)*60.);}}m.base=mix(m.base,m.base*1.10+vec3(.030),st);nn=normalize(mix(nn,vec3(0,0,1),st*.6));
 nn=mix(nn,vec3(0,0,1),smoothstep(.7,3.0,ds)*.7);m.n=bump(m.n,P,U,normalize(nn));if(lip)m.ao*=.9;if(!gl_FrontFacing&&lb<.5&&!lip){m.base*=.5;m.ao*=.55;}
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
