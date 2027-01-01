package com.enricomika.prodraw.engine

/** Sorgenti GLSL. Convenzione: colore premoltiplicato, riga 0 in alto, gl_FragCoord = pixel della tela. */
object Shaders {
    private const val HEAD = "#version 300 es\nprecision highp float;\nprecision highp int;\nprecision highp sampler2D;\nprecision highp usampler2D;\n"

    const val RECT_VS = "#version 300 es\n" + """
uniform vec4 uRect; uniform vec2 uSize; out vec2 vPx;
void main(){ vec2 c=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); vPx=mix(uRect.xy,uRect.zw,c); gl_Position=vec4(vPx/uSize*2.-1.,0.,1.); }"""

    const val COPY_FS = HEAD + """
uniform sampler2D uTex; out vec4 o; void main(){ o=texelFetch(uTex,ivec2(gl_FragCoord.xy),0); }"""

    /** Copia ridimensionata con filtro, per miniature e ridimensionamento. */
    const val SCALE_FS = HEAD + """
uniform sampler2D uTex; uniform vec2 uOutSize; uniform vec4 uBg; out vec4 o;
void main(){ vec2 t=vec2(textureSize(uTex,0)); vec2 st=t/uOutSize; vec2 p=gl_FragCoord.xy*st; vec4 s=vec4(0.); float n=clamp(ceil(max(st.x,st.y)/2.),1.,8.);
 for(float y=0.;y<n;y++)for(float x=0.;x<n;x++){ vec2 d=((vec2(x,y)+.5)/n-.5)*st; s+=textureLod(uTex,(p+d)/t,0.);} s/=n*n; o=s+uBg*(1.-s.a); }"""

    // ---- Timbri ----
    const val DAB_VS = "#version 300 es\n" + """
layout(location=0) in vec4 a; layout(location=1) in vec4 b; layout(location=2) in vec4 c; layout(location=3) in vec4 d; layout(location=4) in vec4 e;
flat out vec2 vTilt; uniform vec2 uSize; out vec2 vUv; out vec2 vPx; flat out vec4 vCol; flat out vec3 vG; flat out vec2 vTurn; flat out float vDeep,vRound;
void main(){ vec2 k=vec2(float(gl_VertexID&1),float(gl_VertexID>>1))*2.-1.; float r=max(a.z,.5); float pad=1.+1.5/r; vec2 l=k*pad;
 float ry=max(r*b.x,.5); vec2 q=l*vec2(r,ry); float cs=cos(a.w),sn=sin(a.w); vec2 p=a.xy+vec2(q.x*cs-q.y*sn,q.x*sn+q.y*cs);
 vUv=vec2(l.x*(c.w<0.?-1.:1.),l.y); vPx=p; vCol=vec4(c.rgb,b.y*min(1.,a.z*a.z*4.)); vG=vec3(b.zw,r); vTurn=vec2(cos(d.x),sin(d.x)); vDeep=d.y; vRound=b.x; vTilt=e.xy; gl_Position=vec4(p/uSize*2.-1.,0.,1.); }"""

    private const val BLEND = """
float lum(vec3 c){return dot(c,vec3(.3,.59,.11));}
vec3 clipC(vec3 c){float l=lum(c),n=min(c.r,min(c.g,c.b)),x=max(c.r,max(c.g,c.b)); if(n<0.)c=l+(c-l)*l/(l-n); if(x>1.)c=l+(c-l)*(1.-l)/(x-l); return c;}
vec3 setLum(vec3 c,float l){return clipC(c+(l-lum(c)));}
float sat(vec3 c){return max(c.r,max(c.g,c.b))-min(c.r,min(c.g,c.b));}
vec3 setSat(vec3 c,float s){float n=min(c.r,min(c.g,c.b)),x=max(c.r,max(c.g,c.b)); return x>n?(c-n)*s/(x-n):vec3(0.);}
float dodge(float b,float s){return b<=0.?0.:s>=1.?1.:min(1.,b/(1.-s));}
float burn(float b,float s){return b>=1.?1.:s<=0.?0.:1.-min(1.,(1.-b)/s);}
float soft(float b,float s){ if(s<=.5)return b-(1.-2.*s)*b*(1.-b); float d=b<=.25?((16.*b-12.)*b+4.)*b:sqrt(b); return b+(2.*s-1.)*(d-b);}
float vivid(float b,float s){return s<=.5?burn(b,2.*s):dodge(b,2.*s-1.);}
vec3 blend(int m,vec3 b,vec3 s){
 switch(m){
 case 1:return b*s; case 2:return min(b,s); case 3:return vec3(burn(b.r,s.r),burn(b.g,s.g),burn(b.b,s.b)); case 4:return max(b+s-1.,0.);
 case 5:return lum(b)<lum(s)?b:s; case 6:return max(b,s); case 7:return b+s-b*s; case 8:return vec3(dodge(b.r,s.r),dodge(b.g,s.g),dodge(b.b,s.b));
 case 9:return min(b+s,1.); case 10:return lum(b)>lum(s)?b:s; case 11:return mix(2.*b*s,1.-2.*(1.-b)*(1.-s),step(.5,b));
 case 12:return vec3(soft(b.r,s.r),soft(b.g,s.g),soft(b.b,s.b)); case 13:return mix(2.*b*s,1.-2.*(1.-b)*(1.-s),step(.5,s));
 case 14:return vec3(vivid(b.r,s.r),vivid(b.g,s.g),vivid(b.b,s.b)); case 15:return clamp(b+2.*s-1.,0.,1.);
 case 16:return mix(min(b,2.*s),max(b,2.*s-1.),step(.5,s)); case 17:return step(1.,b+s); case 18:return abs(b-s); case 19:return b+s-2.*b*s;
 case 20:return max(b-s,0.); case 21:return min(b/max(s,vec3(.0001)),1.); case 22:return setLum(setSat(s,sat(b)),lum(b));
 case 23:return setLum(setSat(b,sat(s)),lum(b)); case 24:return setLum(s,lum(b)); case 25:return setLum(b,lum(s)); case 26:{ float l=lum(b); return l>0.?b*min(1.,lum(s)/l):b; } }
 return s; }
"""

    private const val TIP = BLEND + """
uniform sampler2D uShape,uGrain; uniform bool uHasShape,uHasGrain,uMoving,uSlide; uniform float uHard; uniform vec4 uGr; uniform int uGrMode; uniform int uShapeF,uGrainF; uniform bool uLaid; uniform usampler2D uSpots; uniform vec2 uSheet; flat in vec2 vTurn,vTilt; flat in float vDeep,vRound;
// Stesa sul modello la grana salta da un'isola all'altra della texture: lì la media dei vicini farebbe una riga grigia.
bool leap(vec2 p){ return max(length(dFdx(p)),length(dFdy(p)))>.25; }
// 0: media i dettagli più fini di un pixel. 1: ne tiene di più. 2: il punto più vicino, senza sfumare.
float pick(sampler2D t,vec2 p,int f){ if(f==2){ ivec2 n=textureSize(t,0); return texelFetch(t,min(ivec2(fract(p)*vec2(n)),n-1),0).r; } if(uLaid&&leap(p)) return textureLod(t,p,1.).r; return texture(t,p,f==1?-1.5:0.).r; }
float tip(vec2 uv,vec2 px,vec3 g){ float m;
 if(uHasShape){ vec2 t=uv*.5+.5; m=(any(lessThan(t,vec2(0.)))||any(greaterThan(t,vec2(1.))))?0.:pick(uShape,t,uShapeF); }
 else { float d=length(uv); float cov=clamp((1.-d)/max(fwidth(d),1e-4)+.5,0.,1.); float t=clamp((d-uHard)/max(1.-uHard,1e-3),0.,1.); float f=1.-t*t*(3.-2.*t); m=mix(f*f*cov,cov,step(.985,uHard)); }
 // Di piatto: pieno al centro, sfumato verso il bordo.
 if(vTilt.x>0.){ float e=1.-min(dot(uv,uv),1.); m*=mix(1.,e*e,vTilt.x); }
 if(uHasGrain){ if(uLaid) px=uintBitsToFloat(texelFetch(uSpots,ivec2(gl_FragCoord.xy),0).xy)*uSheet; vec2 s=uMoving?uv*g.z:px; if(uSlide)s.y*=vRound; s=vec2(s.x*vTurn.x+s.y*vTurn.y,s.y*vTurn.x-s.x*vTurn.y); if(uMoving)s+=g.xy*512.; float v=pick(uGrain,s/(512.*uGr.y*vTilt.y),uGrainF); v=clamp((v-.5)*uGr.z+.5+uGr.w,0.,1.);
  // Le fusioni che schiariscono non devono riempire il vuoto attorno alla punta.
  float D=uGr.x*vDeep; if(uGrMode<2)m*=mix(1.,v,D); else m=mix(m,clamp(blend(uGrMode,vec3(m),vec3(v)).r,0.,1.)*min(1.,m*4.),D); }
 return m; }
"""
    /** Pennelli doppi: come la copertura b della seconda punta cambia quella a della prima. 5 = si sommano, da 10 in su una fusione dei livelli. */
    private const val DUAL = """
uniform sampler2D uDual; uniform int uDualMode;
float dual(float a,float b){ if(uDualMode==1)return a*b; if(uDualMode==2)return a*(1.-b); if(uDualMode==3)return b<=0.?0.:clamp(1.-(1.-a)/b,0.,1.); if(uDualMode==4)return clamp(a+b-1.,0.,1.); if(uDualMode>=10)return clamp(blend(uDualMode-10,vec3(a),vec3(b)).r,0.,1.); return a; }
"""
    const val DAB_FS = HEAD + TIP + """
in vec2 vUv; in vec2 vPx; flat in vec4 vCol; flat in vec3 vG; out vec4 o;
void main(){ float m=tip(vUv,vPx,vG)*vCol.a; o=vec4(vCol.rgb*m,m); }"""

    /** Deposito bagnato/sfumino: uUnder è il livello prima del timbro, uCarry il colore trascinato. */
    const val WET_FS = HEAD + TIP + DUAL + """
in vec2 vUv; in vec2 vPx; flat in vec4 vCol; flat in vec3 vG; out vec4 o;
uniform sampler2D uUnder,uCarry,uSel; uniform bool uHasSel,uAlphaLock; uniform float uCharge,uGrade,uBlur,uMelt;
void main(){ ivec2 q=ivec2(gl_FragCoord.xy); vec4 L=texelFetch(uUnder,q,0); float m=tip(vUv,vPx,vG);
 // Il grado indurisce la trama: dove la punta è chiara il colore non attacca, dove è scura copre.
 if(uGrade>0.){ float w=.5-.44*uGrade; m=mix(m,smoothstep(.5-w,.5+w,m),uGrade); } float cover=m; m*=vCol.a; if(uDualMode!=0)m=dual(m,min(texelFetch(uDual,q,0).a,1.))*(uDualMode>=10?min(1.,m*8.):1.); if(uHasSel){ float k=texelFetch(uSel,q,0).r; m*=k; cover*=k; }
 // Sfocatura: sotto il timbro il colore già sul livello si scioglie nei vicini (raggio uBlur in pixel).
 if(uBlur>.3){ vec4 B=L; vec2 z=vec2(textureSize(uUnder,0)); for(int i=0;i<14;i++){ float a=float(i)*2.39996+1.,r=uBlur*sqrt((float(i)+.5)/14.); B+=textureLod(uUnder,clamp(gl_FragCoord.xy+vec2(cos(a),sin(a))*r,vec2(.5),z-.5)/z,0.); } B/=15.; if(uAlphaLock)B=B.a>.001?B/B.a*L.a:L; L=mix(L,B,cover*uMelt); }
 vec4 C=texture(uCarry,clamp(vUv*.5+.5,0.,1.)); C=mix(C,vec4(vCol.rgb,1.),uCharge);
 if(uAlphaLock){ C=C.a>.001?C/C.a*L.a:L; } o=mix(L,C,m); }"""

    /** Aggiorna il colore trascinato campionando il livello sotto il timbro. */
    const val CARRY_FS = HEAD + """
in vec2 vPx; uniform sampler2D uUnder,uCarry; uniform vec4 uDab; uniform float uRound,uPull,uFlip; uniform vec2 uRes; out vec4 o;
void main(){ vec2 t=gl_FragCoord.xy/uRes; vec2 l=(t*2.-1.)*vec2(uFlip,1.)*vec2(uDab.z,uDab.z*uRound); float c=cos(uDab.w),s=sin(uDab.w);
 vec2 p=uDab.xy+vec2(l.x*c-l.y*s,l.x*s+l.y*c); vec4 L=textureLod(uUnder,p/vec2(textureSize(uUnder,0)),0.); o=mix(L,texture(uCarry,t),uPull); }"""

    // ---- Composizione ----
    private const val GAMMA = """vec3 lin(vec3 c){ return mix(c/12.92,pow((c+.055)/1.055,vec3(2.4)),step(.04045,c)); }
vec3 enc(vec3 c){ c=clamp(c,0.,1.); return mix(c*12.92,1.055*pow(c,vec3(1./2.4))-.055,step(.0031308,c)); }
"""
    /**
     * Un livello, con il tratto in corso già applicato. uOut: 0 fusione con lo sfondo, 1 pixel del livello
     * (per confermare il tratto), 2 valore della maschera, 3 sorgente premoltiplicata per la fusione normale,
     * 4 maschera dell'effetto dipinto (uFx: livello con l'effetto, visibile dove uFxMask è piena).
     * Anteprima e risultato finale passano da qui, quindi coincidono sempre.
     */
    const val LAYER_FS = HEAD + BLEND + DUAL + GAMMA + """
uniform sampler2D uLayer,uMask,uStroke,uSel,uBack,uFx,uFxMask; uniform bool uFxOn,uHasMask,uOnMask,uHasSel,uAlphaLock,uAtop; uniform int uStrokeMode,uStrokeBlend,uMode,uOut; uniform float uStrokeOpacity,uOpacity,uWetEdge,uEdgeR; uniform vec2 uClone; uniform bool uFlatOn; uniform vec3 uFlatC,uSheen; uniform sampler2D uSheenTex,uBurrTex; uniform float uBurr; uniform float uBurn,uBurnR,uCut; uniform bool uLumi; uniform int uBurnMode; out vec4 o;
float wet(ivec2 q,float R,int N){ ivec2 z=textureSize(uStroke,0)-1; float s=0.; for(int i=0;i<N;i++){ float a=float(i)*2.39996,r=R*sqrt((float(i)+.5)/float(N)); s+=min(texelFetch(uStroke,clamp(q+ivec2(round(vec2(cos(a),sin(a))*r)),ivec2(0),z),0).a,1.);} return smoothstep(.05,.62,1.-s/float(N)); }
void main(){ ivec2 q=ivec2(gl_FragCoord.xy); vec4 L=texelFetch(uLayer,q,0); float m=uHasMask?texelFetch(uMask,q,0).r:1.;
 vec4 S=vec4(0.);
 if(uStrokeMode!=0){ S=clamp(texelFetch(uStroke,q,0),0.,1.); if(uDualMode!=0){ vec4 T=clamp(texelFetch(uDual,q,0),0.,1.); if(uDualMode==5)S+=T*(1.-S.a); else if(uDualMode>=10){ vec4 U=S+T*(1.-S.a); S=U.a>0.?U/U.a*dual(S.a,T.a):vec4(0.); } else S*=S.a>0.?dual(S.a,T.a)/S.a:0.; } if(uCut>0.)S=S.a>=uCut?S/S.a:vec4(0.); if(uWetEdge>0.||uBurn>0.){ if(uWetEdge>0.)S*=mix(1.,.42+.58*wet(q,uEdgeR,16),uWetEdge); if(uBurn>0.&&S.a>0.){ float e=wet(q,uBurnR,40)*uBurn; vec3 k=min(S.rgb/S.a,1.),c=k; for(int i=0;i<2;i++)c=mix(c,clamp(blend(uBurnMode,c,k),0.,1.),e); float a=mix(S.a,1.-(1.-S.a)*(1.-S.a),e); S=vec4(c*a,a); } } S*=uStrokeOpacity;
  if(uFlatOn){ vec2 k=uFlatC.rg; if(uSheen.x>0.)k.r*=mix(1.,texture(uSheenTex,gl_FragCoord.xy/(512.*uSheen.z)).r,uSheen.x); if(uSheen.y>0.)k.g*=mix(1.,texture(uBurrTex,gl_FragCoord.xy/(512.*uBurr)).r,uSheen.y); S.rgb=vec3(k,uFlatC.b)*S.a; } if(uHasSel)S*=texelFetch(uSel,q,0).r;
  if(uFxOn){}
  else if(uOnMask){ m=uStrokeMode==2?m*(1.-S.a):m*(1.-S.a)+lum(S.rgb); }
  else if(uStrokeMode==2){ if(!uAlphaLock)L*=1.-S.a; }
  else if(uStrokeMode==4){ ivec2 z=q+ivec2(uClone); vec4 C=(any(lessThan(z,ivec2(0)))||any(greaterThanEqual(z,textureSize(uLayer,0))))?vec4(0.):texelFetch(uLayer,z,0); if(uAlphaLock)C=C.a>.001?C/C.a*L.a:L; L=mix(L,C,S.a); }
  else if(uLumi){ if(S.a>0.){ vec3 c=lin(min(S.rgb/S.a,1.)),b=L.a>0.?lin(min(L.rgb/L.a,1.)):vec3(0.),B=uStrokeBlend>0?blend(uStrokeBlend,b,c):c;
   if(uAlphaLock)L=vec4(enc(mix(b,B,S.a))*L.a,L.a); else { float A=S.a+L.a*(1.-S.a); L=vec4(enc((S.a*(1.-L.a)*c+S.a*L.a*B+(1.-S.a)*L.a*b)/A)*A,A); } } }
  else if(uStrokeBlend>0){ vec3 c=S.a>0.?min(S.rgb/S.a,1.):vec3(0.),b=L.a>0.?min(L.rgb/L.a,1.):vec3(0.),B=blend(uStrokeBlend,b,c); L=uAlphaLock?vec4(L.a*mix(b,B,S.a),L.a):vec4(S.a*(1.-L.a)*c+S.a*L.a*B+(1.-S.a)*L.rgb,S.a+L.a*(1.-S.a)); }
  else if(uAlphaLock) L=vec4(S.rgb*L.a+L.rgb*(1.-S.a),L.a);
  else L=S+L*(1.-S.a); }
 if(uFxOn){ float k=texelFetch(uFxMask,q,0).r; k=uStrokeMode==2?k*(1.-S.a):k+S.a*(1.-k); if(uOut==4){o=vec4(k,k,k,1.);return;} L=mix(L,texelFetch(uFx,q,0),k); }
 if(uOut==1){o=L;return;} if(uOut==2){o=vec4(m,0.,0.,1.);return;}
 vec4 s=L*m*uOpacity; if(uOut==3){o=s;return;}
 vec4 b=texelFetch(uBack,q,0); vec3 cs=s.a>0.?min(s.rgb/s.a,1.):vec3(0.),cb=b.a>0.?min(b.rgb/b.a,1.):vec3(0.); vec3 B=blend(uMode,cb,cs);
 if(uAtop) o=vec4(b.a*mix(cb,B,s.a),b.a); else o=vec4(s.a*(1.-b.a)*cs+s.a*b.a*B+(1.-s.a)*b.rgb,s.a+b.a*(1.-s.a)); }"""

    // ---- Modelli 3D ----
    private const val EYE = """
uniform mat3 uRot; uniform vec2 uC,uScreen; uniform float uS;
vec4 eye(vec3 p){ vec3 q=uRot*p; float w=1.-q.z/4.; return vec4(uC*w+uS*vec2(q.x,-q.y),3.3333*w-3.0333,w); }"""
    const val MODEL_VS = "#version 300 es\n" + """
layout(location=0) in vec3 p; layout(location=1) in vec3 n; layout(location=2) in vec2 t; out vec2 vUv; out vec3 vN,vP;
"""+EYE+"""
void main(){ vec4 e=eye(p); vUv=t; vN=uRot*n; vP=uRot*p; gl_Position=vec4(e.xy/uScreen*2.-e.w,e.z,e.w); }"""
    const val NONE_FS = HEAD + "void main(){}"
    /** Luce su una superficie: colore, metallo e ruvidità. L'ambiente ha un sopra, un sotto, un orizzonte e un bagliore, più sfocati dove è ruvido. */
    private const val LIT = """
uniform vec3 uLow,uHigh,uFloor,uSky,uBand,uGlow,uGlowAt; uniform float uWide,uExposure; uniform int uLights; uniform vec3 uL[6],uLC[6]; uniform mat3 uAround;
vec3 sky(vec3 r,float g){ float w=.05+g*.95; vec3 e=mix(uFloor,uSky,smoothstep(-w,w,r.y+.08)); e+=uBand*(1.-g)*smoothstep(.25,0.,abs(r.y+.06)); float k=uWide+g*g*.8; return max(e+uGlow*exp(-(1.-dot(r,uGlowAt))/(k*k))*min(1.,uWide*1.5/k+.12),0.); }
vec3 squash(vec3 c){ return mix(c,1.-.15*exp(-(c-.85)/.15),step(.85,c)); }
vec3 lit(vec3 k,vec3 n,vec3 v,float m,float g,float ao){ float nv=max(dot(n,v),.02),a=max(g*g,.03),a2=a*a; vec3 F0=mix(vec3(.04),k,m),F=F0+(max(vec3(1.-g),F0)-F0)*pow(1.-nv,5.),kd=k*(1.-m); vec3 wn=uAround*n;
 vec3 c=(kd*mix(uLow,uHigh,wn.y*.5+.5)+F*sky(uAround*reflect(-v,n),g))*ao;
 for(int i=0;i<uLights;i++){ vec3 L=uL[i]; float d=max(dot(n,L),0.),nh=max(dot(n,normalize(L+v)),0.),q=nh*nh*(a2-1.)+1.,D=min(a2/(3.14159*q*q)*.25*d,6.); c+=uLC[i]*(kd*d*.5+F*D*1.6); }
 // Le luci forti si comprimono invece di bruciare.
 return squash(c*uExposure); }
"""
    /** Il rilievo del file: la direzione delle coordinate si ricava dai pixel vicini. */
    private const val BUMP = """
uniform sampler2D uRelief; uniform bool uHasRelief;
vec3 bump(vec3 n,vec3 p,vec2 u,out float ao){ ao=1.; if(!uHasRelief) return n; vec3 t=texture(uRelief,u).xyz; ao=t.z; vec2 q=t.xy*2.-1.; if(dot(q,q)<.0004) return n; vec3 dx=dFdx(p),dy=dFdy(p); vec2 a=dFdx(u),b=dFdy(u); float det=a.x*b.y-a.y*b.x; if(det==0.) return n; det=sign(det);
 vec3 T=(dx*b.y-dy*a.y)*det,B=(dy*a.x-dx*b.x)*det; T-=n*dot(n,T); B-=n*dot(n,B); float l=dot(T,T),m=dot(B,B); if(l==0.||m==0.) return n; return normalize(T*inversesqrt(l)*q.x-B*inversesqrt(m)*q.y+n*sqrt(max(1.-dot(q,q),.01))); }
"""
    const val MODEL_FS = HEAD + """
in vec2 vUv; in vec3 vN,vP; uniform sampler2D uTex,uMat,uSel; uniform bool uHasMat,uHasSel,uLit,uFade; uniform float uVeil; uniform vec2 uFinish; out vec4 o;
"""+LIT+BUMP+"""
void main(){ vec4 c=texture(uTex,vUv); if(uFade){ o=c; return; } vec3 k=c.rgb+vec3(.74)*(1.-c.a); vec2 mg=uHasMat?texture(uMat,vUv).rg:uFinish;
 if(uLit){ vec3 n=normalize(vN); if(n.z<0.) n=-n; float ao; n=bump(n,vP,vUv,ao); k=lit(k,n,vec3(0.,0.,1.),mg.x,mg.y,ao); }
 if(uHasSel){ float s=texture(uSel,vUv).r; vec2 f=gl_FragCoord.xy; float st=smoothstep(.42,.5,abs(fract((f.x-f.y)/14.)-.5)); k=mix(mix(k*(1.-.56*uVeil),mix(k,vec3(.55,.6,.7),min(1.1*uVeil,.96)),st),k,s); vec2 ex=dFdx(vUv),ey=dFdy(vUv); float g=length(vec2(texture(uSel,vUv+ex).r-texture(uSel,vUv-ex).r,texture(uSel,vUv+ey).r-texture(uSel,vUv-ey).r)); k=mix(k,vec3(1.,.72,.42),clamp(g*1.2,0.,.9)); }
 o=vec4(k,1.); }"""
    /** L'ambiente come sfondo, sfocato perché resti dietro. */
    const val BACKDROP_FS = HEAD + "uniform vec2 uScreen; out vec4 o;\n" + LIT + """
void main(){ vec2 p=(gl_FragCoord.xy*2.-uScreen)/min(uScreen.x,uScreen.y); o=vec4(squash(sky(uAround*normalize(vec3(p.x*.55,-p.y*.55,-1.)),.42)*uExposure),1.); }"""
    // ---- Realtà aumentata ----
    const val AR_VS = "#version 300 es\n" + """
layout(location=0) in vec3 p; layout(location=1) in vec3 n; layout(location=2) in vec2 t; uniform mat4 uModel,uVP; out vec2 vUv; out vec3 vN,vP;
void main(){ vec4 w=uModel*vec4(p,1.); vP=w.xyz; vN=mat3(uModel)*n; vUv=t; gl_Position=uVP*w; }"""
    const val AR_FS = HEAD + """
in vec2 vUv; in vec3 vN,vP; uniform sampler2D uTex,uMat; uniform bool uHasMat; uniform vec2 uFinish; uniform vec3 uEye; uniform float uBright; out vec4 o;
"""+LIT+BUMP+"""
void main(){ vec4 c=texture(uTex,vUv); vec3 k=c.rgb+vec3(.74)*(1.-c.a); vec2 mg=uHasMat?texture(uMat,vUv).rg:uFinish; vec3 v=normalize(uEye-vP),n=normalize(vN); if(dot(n,v)<0.) n=-n; float ao; n=bump(n,vP,vUv,ao); o=vec4(lit(k,n,v,mg.x,mg.y,ao)*uBright,1.); }"""
    /** Macchie sul pavimento: l'ombra sotto il modello, o la superficie trovata. */
    const val AR_FLOOR_FS = HEAD + """
in vec2 vUv; in vec3 vN,vP; uniform vec4 uTint; uniform bool uShadow; out vec4 o;
void main(){ if(uShadow){ float a=smoothstep(1.,.15,length(vUv*2.-1.))*uTint.a; o=vec4(0.,0.,0.,a); return; } vec2 g=abs(fract(vP.xz*10.)-.5); float l=smoothstep(.44,.49,max(g.x,g.y)); o=uTint*(.25+.75*l); }"""
    const val AR_BACK_VS = "#version 300 es\nlayout(location=0) in vec2 p; layout(location=1) in vec2 t; out vec2 vUv; void main(){ vUv=t; gl_Position=vec4(p,0.,1.); }"
    const val AR_BACK_FS = "#version 300 es\n#extension GL_OES_EGL_image_external_essl3 : require\nprecision mediump float; uniform samplerExternalOES uTex; in vec2 vUv; out vec4 o; void main(){ o=vec4(texture(uTex,vUv).rgb,1.); }"

    /** Pittura portata sul modello così com'è, senza sfumare di lato. */
    private const val CAST = HEAD + """
in vec4 vE; in vec3 vN; uniform highp sampler2D uDepth; uniform sampler2D uShot,uLayer,uSel,uDisp; uniform bool uHasSel; uniform vec2 uScreen; uniform float P[6]; out vec4 o;
bool on(vec2 u){ return all(greaterThan(u,vec2(0.)))&&all(lessThan(u,vec2(1.)))&&texture(uDepth,u).r<1.; }
vec2 here(){ vec2 s=vE.xy/vE.w/uScreen; if(any(lessThan(s,vec2(0.)))||any(greaterThan(s,vec2(1.)))||abs(normalize(vN).z)<.06) discard; if(vE.z/vE.w*.5+.5>texture(uDepth,s).r+.0012) discard; return s; }
"""
    const val CAST_FS = CAST + "void main(){ o=texture(uShot,here()); }"
    /** Quello che resta di un livello tolta la parte visibile e selezionata. */
    const val CAST_CUT_FS = CAST + "void main(){ here(); ivec2 q=ivec2(gl_FragCoord.xy); o=texelFetch(uLayer,q,0)*(uHasSel?1.-texelFetch(uSel,q,0).r:0.); }"
    /** Sfocatura prospettica e Fluidifica sul modello: dove non cambia nulla restano i pixel della texture, senza perdere nitidezza. */
    const val CAST_BLUR_FS = CAST + """void main(){ vec2 s=here(); ivec2 q=ivec2(gl_FragCoord.xy); vec4 L=texelFetch(uLayer,q,0); vec2 c=vec2(P[2],P[3]),d=s*uScreen-c; float a=P[0]*P[0]*.6;
 if(P[4]>.5) a*=smoothstep(0.,1.,dot(d,vec2(cos(P[1]),sin(P[1])))/(length(uScreen)*.35)); float len=length(d)*a; if(len<.5){ o=L; return; }
 float z=max(log2(len/40.*float(textureSize(uShot,0).x)/uScreen.x),0.),w=0.; vec4 S=vec4(0.); for(float i=0.;i<48.;i++){ vec2 u=(c+d*(1.-a*((i+.5)/48.-.5)))/uScreen; if(on(u)){ S+=textureLod(uShot,u,z); w+=1.; } }
 vec4 r=mix(L,w>0.?S/w:L,smoothstep(.5,2.5,len)); o=uHasSel?mix(L,r,texelFetch(uSel,q,0).r):r; }"""
    const val CAST_WARP_FS = CAST + """uniform float uAmount; void main(){ vec2 s=here(); ivec2 q=ivec2(gl_FragCoord.xy); vec4 L=texelFetch(uLayer,q,0); vec2 d=texture(uDisp,s).xy*uAmount,u=s+d/uScreen; vec4 r=on(u)?mix(L,textureLod(uShot,u,0.),smoothstep(.1,1.2,length(d))):L; o=uHasSel?mix(L,r,texelFetch(uSel,q,0).r):r; }"""

    /** Il modello steso sulla texture: ogni pixel sa dove cade sullo schermo. */
    const val UNFOLD_VS = "#version 300 es\n" + """
layout(location=0) in vec3 p; layout(location=1) in vec3 n; layout(location=2) in vec2 t; out vec4 vE; out vec3 vN; uniform bool uFlat;
"""+EYE+"""
void main(){ vE=uFlat?vec4(0.,0.,0.,1.):eye(p); vN=uFlat?n:uRot*n; gl_Position=vec4(t*2.-1.,0.,1.); }"""
    /** In ogni punto dello schermo, dove cade sulla texture: i numeri passano come interi, per non perdere precisione. */
    const val SPOTS_FS = HEAD + "in vec2 vUv; uniform highp sampler2D uDepth; out uvec2 o; void main(){ if(gl_FragCoord.z>texelFetch(uDepth,ivec2(gl_FragCoord.xy),0).r+.0012) discard; o=floatBitsToUint(vUv); }"
    const val COVER_FS = HEAD + "in vec4 vE; out vec4 o; void main(){ o=vec4(vE.w); }"
    const val PROJECT_FS = HEAD + """
in vec4 vE; in vec3 vN; uniform sampler2D uInk,uView,uBase,uSel; uniform highp sampler2D uDepth; uniform vec2 uScreen,uShift; uniform bool uWet,uHasSel,uCopy; out vec4 o;
void main(){ vec2 s=vE.xy/vE.w/uScreen; if(any(lessThan(s,vec2(0.)))||any(greaterThan(s,vec2(1.)))) discard; float z=vE.z/vE.w*.5+.5; if(z>texture(uDepth,s).r+.0012) discard;
 float f=smoothstep(.04,.2,abs(normalize(vN).z)); vec4 c=textureLod(uInk,s,0.)*f; if(uCopy){ vec2 u=s+uShift/uScreen; o=any(lessThan(u,vec2(0.)))||any(greaterThan(u,vec2(1.)))?vec4(0.):textureLod(uView,u,0.)*min(c.a,1.); return; } if(!uWet){ o=c; return; }
 ivec2 q=ivec2(gl_FragCoord.xy); float m=clamp(c.a*8.,0.,1.); if(uHasSel) m*=texelFetch(uSel,q,0).r; o=mix(texelFetch(uBase,q,0),textureLod(uView,s,0.),m); }"""
    const val PAD_FS = HEAD + """
uniform sampler2D uTex,uFill; out vec4 o; void main(){ ivec2 q=ivec2(gl_FragCoord.xy); o=texelFetch(uTex,q+ivec2(floor(texelFetch(uFill,q,0).xy*255.+.5))-128,0); }"""
    /** Dalla tela con profondità alla finestra, che ha la riga 0 in basso. */
    const val SHOW_FS = HEAD + "uniform sampler2D uTex; uniform float uH; out vec4 o; void main(){ o=vec4(texelFetch(uTex,ivec2(gl_FragCoord.x,uH-gl_FragCoord.y),0).rgb,1.); }"
    const val LINE_VS = "#version 300 es\n" + """
layout(location=2) in vec2 t; uniform vec2 uCanvas,uScreen,uT; uniform vec4 uM; void main(){ vec2 d=t*uCanvas-uT; vec2 s=vec2(uM.x*d.x+uM.z*d.y,uM.y*d.x+uM.w*d.y); gl_Position=vec4(s.x/uScreen.x*2.-1.,1.-s.y/uScreen.y*2.,0.,1.); }"""
    const val LINE_FS = HEAD + "out vec4 o; void main(){ o=vec4(.5,.36,.2,.5)*.9; }"

    /** Fotogramma vicino, tinto e trasparente. */
    const val ONION_FS = HEAD + """
uniform sampler2D uTex; uniform vec3 uTint; uniform float uAlpha; uniform bool uOn; out vec4 o;
void main(){ vec4 c=texelFetch(uTex,ivec2(gl_FragCoord.xy),0); if(uOn&&c.a>0.){ float l=dot(c.rgb/c.a,vec3(.3,.59,.11)); c.rgb=mix(uTint,vec3(1.),l*.65)*c.a; } o=c*uAlpha; }"""

    /** La tela intera su un altro schermo: [uFit] è l'angolo in basso a sinistra e la misura del riquadro. */
    const val MONITOR_FS = HEAD + """
uniform sampler2D uTex; uniform vec4 uFit; uniform bool uP3; out vec4 o;
"""+GAMMA+"""void main(){ vec2 t=vec2(textureSize(uTex,0)); vec2 st=t/uFit.zw; vec2 q=(gl_FragCoord.xy-uFit.xy)*st; vec2 p=vec2(q.x,t.y-q.y); vec4 s=vec4(0.); float n=clamp(ceil(max(st.x,st.y)*.6),1.,6.);
 for(float y=0.;y<n;y++)for(float x=0.;x<n;x++){ vec2 d=((vec2(x,y)+.5)/n-.5)*st; s+=textureLod(uTex,(p+d)/t,0.);} s/=n*n;
 vec3 c=clamp(s.rgb+(1.-s.a),0.,1.); if(uP3){ vec3 k=lin(c); c=enc(vec3(1.2249402*k.r-.2249402*k.g,-.0420569*k.r+1.0420569*k.g,-.0196376*k.r-.0786361*k.g+1.0982735*k.b)); } o=vec4(c,1.); }"""

    /** Scatto del time-lapse: ridotto, su bianco, sempre in sRGB. */
    const val LAPSE_FS = HEAD + """
uniform sampler2D uTex; uniform vec2 uOutSize,uOff; uniform bool uP3; out vec4 o;
"""+GAMMA+"""void main(){ vec2 t=vec2(textureSize(uTex,0)); vec2 st=t/uOutSize; vec2 p=(gl_FragCoord.xy+uOff)*st; vec4 s=vec4(0.); float n=clamp(ceil(max(st.x,st.y)/2.),1.,8.);
 for(float y=0.;y<n;y++)for(float x=0.;x<n;x++){ vec2 d=((vec2(x,y)+.5)/n-.5)*st; s+=textureLod(uTex,(p+d)/t,0.);} s/=n*n;
 vec3 c=clamp(s.rgb+(1.-s.a),0.,1.); if(uP3){ vec3 k=lin(c); c=enc(vec3(1.2249402*k.r-.2249402*k.g,-.0420569*k.r+1.0420569*k.g,-.0196376*k.r-.0786361*k.g+1.0982735*k.b)); } o=vec4(c,1.); }"""

    // ---- Schermo ----
    const val PRESENT_FS = HEAD + """
uniform sampler2D uTex,uSel; uniform mat3 uInv; uniform vec2 uScreen,uCanvas; uniform float uScale; uniform vec3 uBg; uniform bool uHasSel,uNearest; uniform float uVeil;
uniform int uGuide,uSym,uVpN; uniform float uGStep,uGAng,uGAlpha,uGThick; uniform vec2 uGC; uniform vec3 uGCol; uniform vec2 uVp[3]; uniform highp sampler3D uLut; uniform bool uProof,uP3,uDeep; out vec4 o;
"""+GAMMA+"""float ln(float d,float s){ d=abs(fract(d/s+.5)-.5)*s; return clamp(uGThick*.5-d*uScale+.5,0.,1.); }
float one(float d){ return clamp(uGThick*.5-abs(d)*uScale+.5,0.,1.); }
vec2 rot(vec2 p,float a){ float c=cos(a),s=sin(a); return vec2(p.x*c+p.y*s,-p.x*s+p.y*c); }
void main(){ vec2 f=vec2(gl_FragCoord.x,uScreen.y-gl_FragCoord.y); vec2 p=(uInv*vec3(f,1.)).xy; vec2 e=max(-p,p-uCanvas); float d=max(e.x,e.y)*uScale;
 vec3 bg=uBg; float sh=length(max(e,0.))*uScale; bg*=1.-.35*exp(-sh/14.); if(d>1.){o=vec4(bg,1.);return;}
 vec4 c=vec4(0.); if(uNearest) c=texelFetch(uTex,ivec2(clamp(p,vec2(0.),uCanvas-1.)),0);
 else { float n=clamp(ceil(.75/uScale),1.,4.); vec2 dx=uInv[0].xy,dy=uInv[1].xy; for(float y=0.;y<n;y++)for(float x=0.;x<n;x++){ vec2 k=(vec2(x,y)+.5)/n-.5; c+=textureLod(uTex,(p+dx*k.x+dy*k.y)/uCanvas,0.);} c/=n*n; }
 vec2 ck=floor(f/10.); vec3 chk=mix(vec3(.78),vec3(.92),mod(ck.x+ck.y,2.)); if(c.a>0.&&(uProof||uP3)){ vec3 k=min(c.rgb/c.a,1.); if(uProof)k=texture(uLut,k*(32./33.)+.5/33.).rgb; else k=enc(vec3(1.2249402*lin(k).r-.2249402*lin(k).g,-.0420569*lin(k).r+1.0420569*lin(k).g,-.0196376*lin(k).r-.0786361*lin(k).g+1.0982735*lin(k).b)); c.rgb=k*c.a; }
 vec3 r=c.rgb+chk*(1.-c.a);
 if(uHasSel){ float s=texture(uSel,p/uCanvas).r; float st=smoothstep(.42,.5,abs(fract((f.x+f.y)/14.)-.5)*1.); vec3 dim=mix(r*(1.-.56*uVeil),mix(r,vec3(.55,.6,.7),min(1.1*uVeil,.96)),st); r=mix(dim,r,s); vec2 ex=uInv[0].xy/uCanvas,ey=uInv[1].xy/uCanvas,u=p/uCanvas; float g=length(vec2(texture(uSel,u+ex).r-texture(uSel,u-ex).r,texture(uSel,u+ey).r-texture(uSel,u-ey).r)); r=mix(r,vec3(1.,.72,.42),clamp(g*1.2,0.,.9)); }
 float g=0.; vec2 q=p-uGC;
 if(uGuide==1){ vec2 v=rot(q,uGAng); g=max(ln(v.x,uGStep),ln(v.y,uGStep)); }
 else if(uGuide==2){ for(int i=0;i<3;i++) g=max(g,ln(rot(q,uGAng+radians(30.+60.*float(i))).y,uGStep)); }
 else if(uGuide==3){ for(int i=0;i<uVpN;i++){ vec2 v=p-uVp[i]; float a=atan(v.y,v.x),l=length(v),st=radians(7.5); float dd=abs(fract(a/st+.5)-.5)*st*l; g=max(g,clamp(uGThick*.5-dd*uScale+.5,0.,1.)*smoothstep(20.,120.,l*uScale)); g=max(g,clamp(6.-l*uScale,0.,1.)); } if(uVpN>0) g=max(g,one(p.y-uVp[0].y)); }
 else if(uGuide==4){ vec2 v=rot(q,uGAng); if(uSym==0)g=one(v.x); else if(uSym==1)g=one(v.y); else g=max(one(v.x),one(v.y)); if(uSym==3){ vec2 w=rot(v,radians(45.)); g=max(g,max(one(w.x),one(w.y))); } }
 if(uDeep) r+=(fract(52.9829189*fract(dot(f,vec2(.06711056,.00583715))))-.5)/255.;
 r=mix(r,uGCol,g*uGAlpha); o=vec4(mix(r,bg,clamp(d,0.,1.)),1.); }"""

    // ---- Trasformazione ----
    const val MESH_VS = "#version 300 es\n" + """
layout(location=0) in vec3 p; layout(location=1) in vec2 t; uniform vec2 uSize; out vec2 vUv; void main(){ vUv=t; gl_Position=vec4(p.xy/uSize*2.-p.z,0.,p.z); }"""
    const val MESH_FS = HEAD + """
in vec2 vUv; uniform sampler2D uTex; uniform int uInterp; out vec4 o;
vec4 cub(float v){ vec4 n=vec4(1.,2.,3.,4.)-v; vec4 s=n*n*n; float x=s.x,y=s.y-4.*s.x,z=s.z-4.*s.y+6.*s.x,w=6.-x-y-z; return vec4(x,y,z,w)/6.; }
void main(){ if(any(lessThan(vUv,vec2(0.)))||any(greaterThan(vUv,vec2(1.)))){ o=vec4(0.); return; } vec2 z=vec2(textureSize(uTex,0)); if(uInterp==0){ o=texelFetch(uTex,ivec2(clamp(vUv*z,vec2(0.),z-1.)),0); return; }
 if(uInterp==2){ vec2 c=vUv*z-.5,f=fract(c); c-=f; vec4 x=cub(f.x),y=cub(f.y); vec4 k=c.xxyy+vec2(-.5,1.5).xyxy; vec4 s=vec4(x.xz+x.yw,y.xz+y.yw); vec4 u=(k+vec4(x.yw,y.yw)/s)/z.xxyy;
  vec4 a=texture(uTex,u.xz),b=texture(uTex,u.yz),e=texture(uTex,u.xw),g=texture(uTex,u.yw); float sx=s.x/(s.x+s.y),sy=s.z/(s.z+s.w); o=mix(mix(g,e,sx),mix(b,a,sx),sy); return; }
 o=texture(uTex,vUv); }"""

    /** Quanto un tratto copre ogni quadretto di uCell pixel, a partire da uOff: il punto più coperto e la media. */
    const val PASSED_FS = HEAD + """
uniform sampler2D uTex,uSel; uniform bool uHasSel; uniform ivec2 uOff; uniform int uCell; out vec4 o;
void main(){ ivec2 q=(ivec2(gl_FragCoord.xy)+uOff)*uCell,z=textureSize(uTex,0); float m=0.,s=0.,n=0.; for(int y=0;y<uCell;y++)for(int x=0;x<uCell;x++){ ivec2 p=q+ivec2(x,y); if(p.x>=z.x||p.y>=z.y) continue; float a=texelFetch(uTex,p,0).a; if(uHasSel) a*=texelFetch(uSel,p,0).r; m=max(m,a); s+=a; n+=1.; } o=vec4(m,s/max(n,1.),0.,1.); }"""

    /** Separa il contenuto selezionato (uKeep=1) dal resto (uKeep=0). */
    const val CUT_FS = HEAD + """
uniform sampler2D uTex,uSel; uniform bool uHasSel; uniform float uKeep; out vec4 o;
void main(){ ivec2 q=ivec2(gl_FragCoord.xy); float s=uHasSel?texelFetch(uSel,q,0).r:1.; o=texelFetch(uTex,q,0)*mix(1.-s,s,uKeep); }"""

    /** I colori di un livello così come sono, a campione uno ogni uStep: per contarli. L'opacità dice se il punto conta. */
    const val COUNT_FS = HEAD + """
uniform sampler2D uTex,uSel; uniform bool uHasSel; uniform vec2 uStep; out vec4 o;
void main(){ ivec2 q=ivec2(gl_FragCoord.xy*uStep); vec4 c=texelFetch(uTex,q,0); o=vec4(c.a>0.?min(c.rgb/c.a,1.):vec3(0.),c.a*(uHasSel?texelFetch(uSel,q,0).r:1.)); }"""

    // ---- Fluidifica ----
    const val LIQ_FS = HEAD + """
uniform sampler2D uDisp; uniform vec2 uC,uV,uDispSize; uniform float uR,uS,uCanvasScale,uWild; uniform int uKind; out vec2 o;
vec2 h22(vec2 p){ vec3 a=fract(vec3(p.xyx)*vec3(.1031,.1030,.0973)); a+=dot(a,a.yzx+33.33); return fract((a.xx+a.yz)*a.zy); }
vec2 vn2(vec2 p){ vec2 i=floor(p),f=fract(p); f=f*f*(3.-2.*f); return mix(mix(h22(i),h22(i+vec2(1,0)),f.x),mix(h22(i+vec2(0,1)),h22(i+vec2(1,1)),f.x),f.y); }
void main(){ vec2 p=gl_FragCoord.xy*uCanvasScale; vec2 r=p-uC; float t=clamp(1.-length(r)/uR,0.,1.); float m=t*t*(3.-2.*t)*uS; vec2 q=p;
 if(uKind==0) q=p-uV*m; else if(uKind==1||uKind==2){ float a=(uKind==1?1.:-1.)*m*.12; float c=cos(a),s=sin(a); q=uC+vec2(r.x*c-r.y*s,r.x*s+r.y*c); }
 else if(uKind==3) q=uC+r*(1.+m*.06); else if(uKind==4) q=uC+r*(1.-m*.06);
 // Cristalli: ogni cella di un mosaico irregolare scappa per conto suo, allontanandosi dal centro.
 else if(uKind==5){ float k=max(uR*.16,4.); vec2 c=floor(p/k); float best=9.; vec2 id=c; for(int j=-1;j<=1;j++) for(int i=-1;i<=1;i++){ vec2 g=c+vec2(i,j); float e=length(g+h22(g)-p/k); if(e<best){ best=e; id=g; } } vec2 z=h22(id+17.); float l=length(r); q=p-(l>0.?r/l:vec2(0.))*z.x*z.x*uR*.07*m-(z-.5)*uR*.02*m; }
 // Bordo: tutto si stringe verso la linea che passa dal centro nella direzione uV.
 else if(uKind==6){ vec2 n=vec2(-uV.y,uV.x); q=p+n*dot(r,n)*m*.1; }
 // Distorsione: la spinta cambia direzione e lunghezza da un punto all'altro, come in un liquido mosso.
 if(uWild>0.&&uKind!=7){ vec2 n=(vn2(p/max(uR*.22,3.))+vn2(p/max(uR*.09,2.)+31.)*.5)/1.5-.5; float a=n.x*uWild*7.,c=cos(a),s=sin(a); vec2 e=q-p; q=p+vec2(e.x*c-e.y*s,e.x*s+e.y*c)*max(1.+n.y*uWild*2.5,0.); }
 // 8: solo la quantità di tutto ciò che si è già spostato.
 if(uKind==8){ o=texture(uDisp,p/uCanvasScale/uDispSize).xy*uS; return; }
 vec2 d=texture(uDisp,q/uCanvasScale/uDispSize).xy; o=uKind==7?d*(1.-m*.2):q-p+d; }"""

    private const val FILTER = HEAD + BLEND + """
uniform sampler2D uSrc,uAux,uSel,uOrig; uniform float P[12]; uniform vec2 uDir; uniform bool uHasSel,uLast; out vec4 o; vec2 sz; ivec2 q; vec2 uv;
vec4 at(vec2 p){ return textureLod(uSrc,p/sz,0.); }
vec3 un(vec4 c){ return c.a>0.?min(c.rgb/c.a,1.):vec3(0.); }
float h21(vec2 p){ vec3 a=fract(vec3(p.xyx)*.1031); a+=dot(a,a.yzx+33.33); return fract((a.x+a.y)*a.z); }
float vn(vec2 p){ vec2 i=floor(p),f=fract(p); f=f*f*(3.-2.*f); return mix(mix(h21(i),h21(i+vec2(1,0)),f.x),mix(h21(i+vec2(0,1)),h21(i+vec2(1,1)),f.x),f.y); }
"""
    private const val FMAIN = """
void main(){ sz=vec2(textureSize(uSrc,0)); q=ivec2(gl_FragCoord.xy); uv=gl_FragCoord.xy; vec4 r=fx(); if(uLast&&uHasSel) r=mix(texelFetch(uOrig,q,0),r,texelFetch(uSel,q,0).r); o=r; }"""

    private fun fx(body: String) = FILTER + "vec4 fx(){\n$body\n}" + FMAIN

    val GAMUT = (FILTER + GAMMA + "vec4 fx(){ vec4 c=texelFetch(uSrc,q,0); vec3 k=lin(un(c)); return vec4(enc(vec3(P[0]*k.r+P[1]*k.g+P[2]*k.b,P[3]*k.r+P[4]*k.g+P[5]*k.b,P[6]*k.r+P[7]*k.g+P[8]*k.b))*c.a,c.a); }" + FMAIN)
    val HSB = fx("""vec4 c=texelFetch(uSrc,q,0); vec3 k=un(c); float M=max(k.r,max(k.g,k.b)),m=min(k.r,min(k.g,k.b)),d=M-m,h=0.; float l=(M+m)*.5; float s=d<1e-5?0.:d/(1.-abs(2.*l-1.)+1e-5);
if(d>1e-5){ if(M==k.r)h=mod((k.g-k.b)/d,6.); else if(M==k.g)h=(k.b-k.r)/d+2.; else h=(k.r-k.g)/d+4.; h/=6.; }
h=fract(h+P[0]); s=clamp(s*P[1],0.,1.); l=P[2]>=0.?l+(1.-l)*P[2]:l*(1.+P[2]); float a=s*min(l,1.-l); vec3 t=mod(vec3(0.,8.,4.)+h*12.,12.); k=l-a*max(min(min(t-3.,9.-t),1.),-1.); return vec4(clamp(k,0.,1.)*c.a,c.a);""")
    val BALANCE = fx("""vec4 c=texelFetch(uSrc,q,0); vec3 k=un(c); float l=lum(k); float s=1.-smoothstep(0.,.55,l),h=smoothstep(.45,1.,l),m=1.-abs(l-.5)*1.6;
k+=.35*(vec3(P[0],P[1],P[2])*s+vec3(P[3],P[4],P[5])*m+vec3(P[6],P[7],P[8])*h); return vec4(clamp(k,0.,1.)*c.a,c.a);""")
    val CURVES = fx("""vec4 c=texelFetch(uSrc,q,0); vec3 k=un(c)*(255./256.)+.5/256.; return vec4(vec3(texture(uAux,vec2(k.r,.5)).r,texture(uAux,vec2(k.g,.5)).g,texture(uAux,vec2(k.b,.5)).b)*c.a,c.a);""")
    val GRADMAP = fx("""vec4 c=texelFetch(uSrc,q,0); vec3 k=un(c); vec3 g=texture(uAux,vec2(lum(k)*(255./256.)+.5/256.,.5)).rgb; return vec4(mix(k,g,P[0])*c.a,c.a);""")
    val GAUSS = fx("""float R=P[0]; if(R<.5)return texelFetch(uSrc,q,0); float st=max(1.,R/20.); vec4 s=vec4(0.); float w=0.; for(float i=-20.;i<=20.;i++){ float x=i*st; if(abs(x)>R)continue; float g=exp(-4.5*x*x/(R*R)); s+=at(uv+uDir*x)*g; w+=g; } return s/w;""")
    val MOTION = fx("""vec2 d=vec2(cos(P[1]),sin(P[1]))*P[0]; vec4 s=vec4(0.); float j=h21(uv)-.5; for(float i=0.;i<48.;i++) s+=at(uv+d*((i+.5+j)/48.-.5)); return s/48.;""")
    /** Sfocatura che si allarga da un punto. Due passaggi: P[4] è la lunghezza del passaggio, il secondo riempie gli spazi del primo. */
    val PERSPECTIVE = fx("""vec2 c=vec2(P[1],P[2]),d=uv-c; float a=P[0]*P[0]*.6*P[4]; if(P[5]>.5) a*=smoothstep(0.,1.,dot(d,vec2(cos(P[3]),sin(P[3])))/(length(sz)*.35)); if(a<=0.)return texelFetch(uSrc,q,0);
vec4 s=vec4(0.); for(float i=0.;i<32.;i++) s+=at(c+d*(1.-a*((i+.5)/32.-.5))); return s/32.;""")
    val NOISE = fx("""vec4 c=texelFetch(uSrc,q,0); vec3 k=un(c); vec2 p=uv/max(P[1],1.); vec3 n=vec3(0.); if(P[2]<.5){ n=vec3(h21(floor(p)),h21(floor(p)+71.3),h21(floor(p)+133.7)); }
else { vec2 w=p*.12; if(P[5]>0.) w+=(vec2(vn(w*1.3+5.2)+.5*vn(w*2.9+31.7),vn(w*1.3+91.4)+.5*vn(w*2.9+57.1))-.75)*P[5]*5.;
for(int j=0;j<(P[3]<.5?1:3);j++){ float a=0.,g=.5,t=0.; vec2 z=w+float(j)*vec2(37.1,81.7); for(int i=0;i<int(P[4]+.5);i++){ float v=vn(z); a+=g*(P[2]<1.5?v:P[2]<2.5?abs(v*2.-1.):1.-abs(v*2.-1.)); t+=g; z=z*2.03+17.; g*=.5; } n[j]=a/t*.96875; } } if(P[3]<.5)n=vec3(n.r); k+=(P[6]>.5?n:n-.5)*P[0]; return vec4(clamp(k,0.,1.)*c.a,c.a);""")
    val SHARPEN = fx("""vec4 c=texelFetch(uSrc,q,0); float r=P[1]; vec4 b=(at(uv+vec2(r,0))+at(uv-vec2(r,0))+at(uv+vec2(0,r))+at(uv-vec2(0,r)))*.15+(at(uv+vec2(r,r)*.7)+at(uv-vec2(r,r)*.7)+at(uv+vec2(r,-r)*.7)+at(uv+vec2(-r,r)*.7))*.1; vec3 k=un(c)+(un(c)-un(b))*P[0]*3.; return vec4(clamp(k,0.,1.)*c.a,c.a);""")
    val BRIGHT = fx("""vec4 c=texelFetch(uSrc,q,0); return c*smoothstep(P[1]-.15,P[1]+.15,lum(un(c)));""")
    val BLOOM = fx("""vec4 c=texelFetch(uOrig,q,0),b=texelFetch(uSrc,q,0)*P[2]*2.; b.rgb=min(b.rgb,1.); vec3 g=1.-(1.-c.rgb)*(1.-b.rgb); if(P[3]>0.) g=mix(g,min(c.rgb/max(1.-b.rgb*P[3],.02),1.),P[3]); return vec4(g,max(c.a,min(1.,c.a+b.a*(1.-c.a))));""")
    val HALFTONE = fx("""vec4 c=texelFetch(uSrc,q,0); float s=max(P[0],2.); if(P[2]>.5&&P[2]<1.5){ float a=P[1]; mat2 m=mat2(cos(a),-sin(a),sin(a),cos(a)); vec2 g=m*uv/s; vec2 ce=(floor(g)+.5)*s*m; vec4 k=at(ce); float r=sqrt(1.-lum(un(k)))*.72; float v=smoothstep(-.06,.06,length(fract(g)-.5)-r); return vec4(vec3(v)*c.a,c.a); }
vec3 res=vec3(0.); for(int i=0;i<3;i++){ float a=P[1]+radians(float(i)*30.+15.); mat2 m=mat2(cos(a),-sin(a),sin(a),cos(a)); vec2 g=m*uv/s; vec2 ce=(floor(g)+.5)*s*m; float r=sqrt(1.-un(at(ce))[i])*.72; res[i]=smoothstep(-.06,.06,length(fract(g)-.5)-r);} if(P[2]>1.5||P[2]<-.5){ vec3 k=un(c); return vec4(min(k*mix(vec3(.45),vec3(1.12),res),1.)*c.a,c.a); } return vec4(res*c.a,c.a);""")
    val CHROMA = fx("""vec2 d=P[1]<.5?(uv/sz-.5)*2.*P[0]:vec2(cos(P[2]),sin(P[2]))*P[0]; vec4 a=at(uv+d),b=at(uv),c=at(uv-d); return vec4(a.r,b.g,c.b,max(b.a,max(a.a,c.a)));""")
    val GLITCH = fx("""float bs=max(P[1],2.); float row=floor(uv.y/bs); float n=h21(vec2(row,floor(P[2]*50.))); float n2=h21(vec2(row,7.+floor(P[2]*50.))); float s=n2>.55?(n-.5)*2.*P[0]:0.; float k=P[0]*.12; vec4 a=at(uv+vec2(s+k,0.)),b=at(uv+vec2(s,0.)),c=at(uv+vec2(s-k,0.)); vec4 r=vec4(a.r,b.g,c.b,max(b.a,max(a.a,c.a))); return r*(1.-P[3]*.4*step(.5,fract(uv.y/4.)));""")
    /** P: 0 modo, 1 intensità, 2 variante, 3 quantità o ampiezza, 4 blocchi o frequenza, 5-7 spostamento dei tre colori, 8 ingrandimento. */
    val BREAK = fx("""float I=P[1],sd=floor(P[2]*50.),Z=max(P[8],.05),t; vec2 z=uv/Z; vec4 c=texelFetch(uSrc,q,0); if(I<=0.) return c;
if(P[0]<1.5){ // Artefatti: blocchi fuori posto e lineette; al massimo nevica.
 vec2 b=floor(z/vec2(P[4]*2.,P[4])),d=vec2(0.); if(h21(b+sd*1.7)<P[3]*I*.7) d=(vec2(h21(b+11.+sd),h21(b+47.+sd))-.5)*vec2(5.,1.)*P[4]*Z; c=at(uv+d); vec3 k=un(c);
 vec2 l=floor(z/vec2(22.,2.)); if(h21(l+sd+3.)>1.-.035*I) k=mix(k,vec3(h21(l+9.)),.75);
 t=P[3]*P[3]*I; vec2 w=floor(z/vec2(P[4]*.5)); if(h21(w+sd+71.)<t*.3){ vec2 m=floor(z/vec2(3.,2.)); k=mix(k,vec3(h21(m+sd)),.85); } return vec4(k*c.a,c.a); }
if(P[0]<2.5){ // Onda: la riga scivola di lato, come con un'antenna fuori sintonia.
 if(P[3]<=0.||P[4]<=0.) return c; float y=z.y*P[4],r=floor(uv.y/(Z*2.)); float s=sin(y*.16+sd)+.55*sin(y*.047+sd*2.3)+(h21(vec2(r,sd))-.5)*P[4]*.5; c=at(uv+vec2(s*P[3]*I,0.)); t=I*min(P[3]/300.,1.); return vec4(c.rgb*(1.-t*.55*step(.5,fract(z.y/6.))),c.a); }
if(P[0]<3.5){ // Segnale: righe disturbate e blocchi grigi o colorati.
 t=P[3]*I; if(t<=0.) return c; float r=floor(z.y/3.),n=h21(vec2(r,sd)); float s=n<t*.5?(h21(vec2(r,sd+5.))-.5)*P[4]*2.*Z:0.; c=at(uv+vec2(s,0.)); vec3 k=un(c);
 if(n<t*.18) k=mix(k,vec3(h21(vec2(floor(z.x/7.),r+sd))),.6); vec2 b=floor(z/vec2(P[4]*3.,P[4])); float h=h21(b+sd+23.);
 if(h<t*.16) k=h<t*.08?vec3(lum(k)*.6+h21(b+3.)*.4):clamp(k.gbr*vec3(1.3,.7,1.2),0.,1.); k*=1.-t*.35*step(.5,fract(z.y/4.)); return vec4(clamp(k,0.,1.)*c.a,c.a); }
// Divergenza: rosso, verde e blu se ne vanno per conto loro; il verde sposta anche righe e blocchi.
float g=abs(P[6])*I,b=floor(z.y/22.),n=h21(vec2(b,sd)); vec2 e=vec2(n<.3?(h21(vec2(b,sd+8.))-.5)*g*2.5:0.,0.); vec4 R=at(uv+e-vec2(1.,1.)*P[5]*I),G=at(uv+e-vec2(1.,-1.)*P[6]*I),B=at(uv+e-vec2(0.,1.)*P[7]*I);
t=min(g/100.,1.); return vec4(vec3(R.r,G.g,B.b)*(1.-t*.3*step(.5,fract(z.y/3.))),max(G.a,max(R.a,B.a)));""")
    val WARP = fx("""vec2 d=texture(uAux,uv/sz).xy*P[0]; return at(uv+d);""")
}
