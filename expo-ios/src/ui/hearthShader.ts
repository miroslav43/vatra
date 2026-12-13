// Shaderul focului, copiat din android/.../ui/theme/Hearth.kt (AGSL = SkSL), plus „scrim”: întunecă partea
// de jos, ca titlul alb de peste foc să se citească. Același foc ca pe Android și pe web (backend/app/web/hearth.js).
export const HEARTH_SKSL = `
uniform shader tLit; uniform shader tMask;
uniform float2 R; uniform float T; uniform float heat; uniform float flame; uniform float red; uniform float dome; uniform float scrim;
float h21(float2 p){float3 a=fract(float3(p.xyx)*.1031);a+=dot(a,a.yzx+33.33);return fract((a.x+a.y)*a.z);}
float n2(float2 p){float2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);
 return mix(mix(h21(i),h21(i+float2(1,0)),f.x),mix(h21(i+float2(0,1)),h21(i+float2(1,1)),f.x),f.y);}
float fbm(float2 p){float v=0.,a=.5;for(int i=0;i<4;i++){v+=a*n2(p);p=p*2.02+float2(3.1,1.7);a*=.5;}return v;}
float3 bb(float t){t=clamp(t,0.,1.);float3 c=float3(1.,.42,.12)*t+float3(0.,.38,.28)*t*t*t+float3(0.,0.,.45)*pow(t,6.);c.gb*=1.-.55*red;return c*t;}
float4 tongue(float2 uv,float2 base,float S,float ph){
 if(S<.01)return float4(0.);
 float2 q=float2((uv.x-base.x)/(.95*S),(uv.y-base.y)/(.85*S)-.25);
 float hy=(q.y+.25)*.5; if(hy<-.05||hy>1.||abs(q.x)>.75)return float4(0.);
 float n=fbm(2.2*q-float2(ph,T*(2.6+ph*.3)));
 float c=1.-16.*pow(max(0.,length(q*float2(1.8+q.y*1.5,.75))-n*max(0.,q.y+.25)),1.2);
 float c1=clamp(n*c*(1.5-pow(2.5*hy,4.)),0.,1.); c=clamp(c,0.,1.);
 float3 col=float3(1.5*c1,1.5*c1*c1*c1,c1*c1*c1*c1*c1*c1); col.gb*=1.-.55*red;
 return float4(col,c*(1.-pow(max(hy,0.),3.)));}
half4 main(float2 fragCoord){
 float2 fc=float2(fragCoord.x,R.y-fragCoord.y);
 float2 uv=(fc*2.-R)/R.y;
 uv/=max(1.,(R.x/R.y)/1.5);
 float2 st=clamp(float2(uv.x/1.5,uv.y)*.5+.5,0.001,0.999);
 float3 ro=float3(0.,.95,1.55); float3 ww=normalize(float3(0.,.16,0.)-ro),uu=normalize(cross(ww,float3(0,1,0))),vv=cross(uu,ww);
 float3 fq=float3(0.,.2,0.)-ro; float2 base=float2(dot(fq,uu),dot(fq,vv))/dot(fq,ww)*1.9;
 float fl=.8+.09*sin(T*7.3)+.07*sin(T*12.9+1.)+.1*(n2(float2(T*2.7,.5))-.5);
 float light=(.3+.85*flame)*fl+heat*.3;
 float2 px=float2(st.x*840.0,(1.-st.y)*560.0);
 float3 lit=tLit.eval(px).rgb; lit*=lit;
 float3 m=tMask.eval(px).rgb;
 float sway=.85+.3*(n2(float2(uv.x*1.6+T*.9,T*1.3))-.5);
 float3 col=lit*(light*1.7*sway+.06);
 float pulse=0.; if(m.r>.01) pulse=.5+.5*n2(st*float2(46.,30.)+float2(T*.35,-T*.25));
 float3 ember=mix(float3(.35,.03,0.),float3(1.,.32,.04),pulse); ember.gb*=1.-.4*red;
 col+=ember*m.r*heat*(.25+1.4*pulse*pulse)*(1.+.8*(1.-flame));
 float bp=0.; if(m.g>.01) bp=n2(st*float2(70.,45.)+float2(T*.3,-T*.2));
 col+=mix(float3(.4,.04,0.),float3(1.,.38,.06),bp)*m.g*heat*(.3+1.2*bp*bp)*(1.+(1.-flame));
 float4 f=tongue(uv,base,flame,0.);
 float4 f2=tongue(uv,base+float2(-.13,-.02),flame*.7,2.3);
 float4 f3=tongue(uv,base+float2(.12,-.015),flame*.62,4.1);
 float4 f4=tongue(uv,base+float2(-.25,-.045),flame*.38,6.7);
 float4 f5=tongue(uv,base+float2(.24,-.04),flame*.34,8.9);
 float3 fcol=f.rgb*f.a+f2.rgb*f2.a+f3.rgb*f3.a+f4.rgb*f4.a+f5.rgb*f5.a;
 col+=fcol*(1.-m.b*.95)*1.6;
 col+=bb(.8)*exp(-length((uv-base-float2(0.,.12*flame))*float2(1.,1.5))*3.2)*.16*(flame+.2*heat)*fl;
 if(flame>.3){
  for(int i=0;i<10;i++){
   float fi=float(i); float sp=.25+.12*h21(float2(fi,1.)); float life=fract(T*sp+h21(float2(fi,7.)));
   float2 p=base+float2((h21(float2(fi,2.))-.5)*.16+.05*sin(life*8.+fi*3.),.04+life*.75*flame);
   float d=length(uv-p);
   col+=bb(.95)*.00005/(d*d+.000015)*(1.-life)*smoothstep(0.,.08,life);
  }
 }
 if(dome>.01){
  float3 rd=normalize(uv.x*uu+uv.y*vv+1.9*ww);
  float3 c0=float3(0.,.02,0.); float3 oc=ro-c0; float b=dot(oc,rd); float hh=b*b-dot(oc,oc)+1.1236;
  if(hh>0.){ float3 p=ro+rd*(-b-sqrt(hh)); if(p.y>.0){ float3 n=normalize(p-c0);
   float ct=abs(dot(n,-rd)); float fr=.03+.97*pow(1.-ct,5.);
   float3 rf=reflect(rd,n);
   float3 env=mix(float3(.03,.03,.035),float3(.5,.52,.58),smoothstep(-.1,.9,rf.y));
   float spc=pow(clamp(dot(rf,normalize(float3(-.5,.8,.6))),0.,1.),600.);
   col=mix(col,env,fr*dome)+float3(spc*.8*dome)+bb(.8)*light*.05*dome*pow(1.-ct,2.);
  }}
 }
 col=1.-exp(-col*1.3);
 col=pow(col,float3(.4545));
 col*=1.-.22*dot(uv*.55,uv*.55);
 col*=mix(1.,.38,scrim*smoothstep(.42,1.,fragCoord.y/R.y));
 return half4(half3(col),1.);
}
`;
