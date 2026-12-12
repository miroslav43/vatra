// Vatra: focul din antetul paginii. Pietrele, lemnele și cenușa sunt calculate o dată, în două imagini
// (vatra-lit.webp, vatra-mask.webp; sursa e în design/vatra3d/). La fiecare cadru se desenează doar ce se
// mișcă: lumina care pâlpâie, jarul, flăcările, scânteile. Starea: „calm” mocnește ca un jar, „attention”
// arde, „urgent” arde mare și mai roșu, „shieldOff” e aproape stins. Fără biblioteci; fără WebGL rămâne
// gradientul din CSS (.hearth).

const LIT_URL = 'vatra-lit.webp';
const MASK_URL = 'vatra-mask.webp';
const FRAME_MS = 33;
const BLEND_MS = 1500;
const MAX_DPR = 1.5;
const STILL_TIME = 4.2;

const STATES = Object.freeze({
  calm: { heat: 1.0, flame: 0.16, red: 0 },
  attention: { heat: 1.0, flame: 0.7, red: 0 },
  urgent: { heat: 1.0, flame: 0.95, red: 0.55 },
  shieldOff: { heat: 0.1, flame: 0.0, red: 0 },
});

const VERTEX = 'attribute vec2 p;void main(){gl_Position=vec4(p,0.,1.);}';
const FRAGMENT = `
precision mediump float;
uniform sampler2D tLit; uniform sampler2D tMask;
uniform vec2 R; uniform float T; uniform float heat; uniform float flame; uniform float red; uniform float dome;
float h21(vec2 p){vec3 a=fract(vec3(p.xyx)*.1031);a+=dot(a,a.yzx+33.33);return fract((a.x+a.y)*a.z);}
float n2(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);
 return mix(mix(h21(i),h21(i+vec2(1,0)),f.x),mix(h21(i+vec2(0,1)),h21(i+vec2(1,1)),f.x),f.y);}
float fbm(vec2 p){float v=0.,a=.5;for(int i=0;i<4;i++){v+=a*n2(p);p=p*2.02+vec2(3.1,1.7);a*=.5;}return v;}
vec3 bb(float t){t=clamp(t,0.,1.);vec3 c=vec3(1.,.42,.12)*t+vec3(0.,.38,.28)*t*t*t+vec3(0.,0.,.45)*pow(t,6.);c.gb*=1.-.55*red;return c*t;}
vec4 tongue(vec2 uv,vec2 base,float S,float ph){
 if(S<.01)return vec4(0.);
 vec2 q=vec2((uv.x-base.x)/(.95*S),(uv.y-base.y)/(.85*S)-.25);
 float hy=(q.y+.25)*.5; if(hy<-.05||hy>1.||abs(q.x)>.75)return vec4(0.);
 float n=fbm(2.2*q-vec2(ph,T*(2.6+ph*.3)));
 float c=1.-16.*pow(max(0.,length(q*vec2(1.8+q.y*1.5,.75))-n*max(0.,q.y+.25)),1.2);
 float c1=clamp(n*c*(1.5-pow(2.5*hy,4.)),0.,1.); c=clamp(c,0.,1.);
 vec3 col=vec3(1.5*c1,1.5*c1*c1*c1,c1*c1*c1*c1*c1*c1); col.gb*=1.-.55*red;
 return vec4(col,c*(1.-pow(hy,3.)));}
void main(){
 vec2 uv=(gl_FragCoord.xy*2.-R)/R.y;
 uv/=max(1.,(R.x/R.y)/1.5);
 vec2 st=vec2(uv.x/1.5,uv.y)*.5+.5;
 vec3 ro=vec3(0.,.95,1.55); vec3 ww=normalize(vec3(0.,.16,0.)-ro),uu=normalize(cross(ww,vec3(0,1,0))),vv=cross(uu,ww);
 vec3 fq=vec3(0.,.2,0.)-ro; vec2 base=vec2(dot(fq,uu),dot(fq,vv))/dot(fq,ww)*1.9;
 float fl=.8+.09*sin(T*7.3)+.07*sin(T*12.9+1.)+.1*(n2(vec2(T*2.7,.5))-.5);
 float light=(.3+.85*flame)*fl+heat*.3;
 vec3 lit=texture2D(tLit,st).rgb; lit*=lit;
 vec3 m=texture2D(tMask,st).rgb;
 float sway=.85+.3*(n2(vec2(uv.x*1.6+T*.9,T*1.3))-.5);
 vec3 col=lit*(light*1.7*sway+.06);
 float pulse=0.; if(m.r>.01) pulse=.5+.5*n2(st*vec2(46.,30.)+vec2(T*.35,-T*.25));
 vec3 ember=mix(vec3(.35,.03,0.),vec3(1.,.32,.04),pulse); ember.gb*=1.-.4*red;
 col+=ember*m.r*heat*(.25+1.4*pulse*pulse)*(1.+.8*(1.-flame));
 float bp=0.; if(m.g>.01) bp=n2(st*vec2(70.,45.)+vec2(T*.3,-T*.2));
 col+=mix(vec3(.4,.04,0.),vec3(1.,.38,.06),bp)*m.g*heat*(.3+1.2*bp*bp)*(1.+(1.-flame));
 vec4 f=tongue(uv,base,flame,0.);
 vec4 f2=tongue(uv,base+vec2(-.13,-.02),flame*.7,2.3);
 vec4 f3=tongue(uv,base+vec2(.12,-.015),flame*.62,4.1);
 vec4 f4=tongue(uv,base+vec2(-.25,-.045),flame*.38,6.7);
 vec4 f5=tongue(uv,base+vec2(.24,-.04),flame*.34,8.9);
 vec3 fc=f.rgb*f.a+f2.rgb*f2.a+f3.rgb*f3.a+f4.rgb*f4.a+f5.rgb*f5.a;
 col+=fc*(1.-m.b*.95)*1.6;
 col+=bb(.8)*exp(-length((uv-base-vec2(0.,.12*flame))*vec2(1.,1.5))*3.2)*.16*(flame+.2*heat)*fl;
 if(flame>.3){
  for(int i=0;i<10;i++){
   float fi=float(i); float sp=.25+.12*h21(vec2(fi,1.)); float life=fract(T*sp+h21(vec2(fi,7.)));
   vec2 p=base+vec2((h21(vec2(fi,2.))-.5)*.16+.05*sin(life*8.+fi*3.),.04+life*.75*flame);
   float d=length(uv-p);
   col+=bb(.95)*.00005/(d*d+.000015)*(1.-life)*smoothstep(0.,.08,life);
  }
 }
 if(dome>.01){
  vec3 rd=normalize(uv.x*uu+uv.y*vv+1.9*ww);
  vec3 c0=vec3(0.,.02,0.); vec3 oc=ro-c0; float b=dot(oc,rd); float hh=b*b-dot(oc,oc)+1.1236;
  if(hh>0.){ vec3 p=ro+rd*(-b-sqrt(hh)); if(p.y>.0){ vec3 n=normalize(p-c0);
   float ct=abs(dot(n,-rd)); float fr=.03+.97*pow(1.-ct,5.);
   vec3 rf=reflect(rd,n);
   vec3 env=mix(vec3(.03,.03,.035),vec3(.5,.52,.58),smoothstep(-.1,.9,rf.y));
   float spc=pow(clamp(dot(rf,normalize(vec3(-.5,.8,.6))),0.,1.),600.);
   col=mix(col,env,fr*dome)+vec3(spc*.8*dome)+bb(.8)*light*.05*dome*pow(1.-ct,2.);
  }}
 }
 col=1.-exp(-col*1.3);
 col=pow(col,vec3(.4545));
 col*=1.-.22*dot(uv*.55,uv*.55);
 col+=(h21(gl_FragCoord.xy+fract(T)*100.)-.5)/255.;
 gl_FragColor=vec4(col,1.);
}`;

function loadImage(src) {
  return new Promise((resolve, reject) => {
    const image = new Image();
    image.onload = () => resolve(image);
    image.onerror = reject;
    image.src = src;
  });
}

function compile(gl) {
  const shader = (type, source) => {
    const s = gl.createShader(type);
    gl.shaderSource(s, source);
    gl.compileShader(s);
    return gl.getShaderParameter(s, gl.COMPILE_STATUS) ? s : null;
  };
  const vs = shader(gl.VERTEX_SHADER, VERTEX);
  const fs = shader(gl.FRAGMENT_SHADER, FRAGMENT);
  if (!vs || !fs) return null;
  const program = gl.createProgram();
  gl.attachShader(program, vs);
  gl.attachShader(program, fs);
  gl.linkProgram(program);
  return gl.getProgramParameter(program, gl.LINK_STATUS) ? program : null;
}

function texture(gl, image, unit) {
  gl.activeTexture(gl.TEXTURE0 + unit);
  gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
  gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, true);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGB, gl.RGB, gl.UNSIGNED_BYTE, image);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
}

function prefersStill() {
  return typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches;
}

/**
 * Pune focul într-un container (.hearth). Containerul își păstrează mărimea și gradientul de rezervă.
 * @param {HTMLElement} container
 * @param {{mood?: keyof STATES, still?: boolean, dome?: boolean}} options
 */
export function mountHearth(container, options = {}) {
  let mood = STATES[options.mood] ? options.mood : 'calm';
  let dome = options.dome ? 1 : 0;
  const still = Boolean(options.still) || prefersStill();
  const current = { ...STATES[mood], dome };
  container.dataset.mood = mood;

  const canvas = document.createElement('canvas');
  canvas.setAttribute('aria-hidden', 'true');
  let gl = null;
  let uniforms = null;
  let raf = 0;
  let lastFrame = 0;
  let visible = true;
  let destroyed = false;
  const start = performance.now();
  let observer = null;

  const draw = (time) => {
    if (!gl) return;
    gl.uniform2f(uniforms.R, canvas.width, canvas.height);
    gl.uniform1f(uniforms.T, time);
    gl.uniform1f(uniforms.heat, current.heat);
    gl.uniform1f(uniforms.flame, current.flame);
    gl.uniform1f(uniforms.red, current.red);
    gl.uniform1f(uniforms.dome, current.dome);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
  };

  const resize = () => {
    if (!gl) return;
    const scale = Math.min(window.devicePixelRatio || 1, MAX_DPR);
    const width = Math.max(1, Math.round(container.clientWidth * scale));
    const height = Math.max(1, Math.round(container.clientHeight * scale));
    if (canvas.width !== width || canvas.height !== height) {
      canvas.width = width;
      canvas.height = height;
      gl.viewport(0, 0, width, height);
    }
    if (!raf) draw(still ? STILL_TIME : (performance.now() - start) / 1000);
  };

  // Arde cât e pe ecran; trecerea la starea nouă ține 1,5 s; nemișcat la „still”.
  const run = () => {
    cancelAnimationFrame(raf);
    raf = 0;
    if (!gl || destroyed) return;
    const target = { ...STATES[mood], dome };
    if (still) {
      Object.assign(current, target);
      draw(STILL_TIME);
      return;
    }
    if (!visible || document.visibilityState === 'hidden') return;
    const from = { ...current };
    const blendStart = performance.now();
    const loop = (now) => {
      raf = requestAnimationFrame(loop);
      if (now - lastFrame < FRAME_MS) return;
      lastFrame = now;
      const k = Math.min(1, (now - blendStart) / BLEND_MS);
      const e = k * k * (3 - 2 * k);
      for (const key of ['heat', 'flame', 'red', 'dome']) current[key] = from[key] + (target[key] - from[key]) * e;
      draw((now - start) / 1000);
    };
    raf = requestAnimationFrame(loop);
  };

  const onVisibility = () => run();
  const onResize = () => resize();

  Promise.all([loadImage(LIT_URL), loadImage(MASK_URL)]).then(([lit, mask]) => {
    if (destroyed) return;
    gl = canvas.getContext('webgl', { antialias: false, alpha: false });
    const program = gl && compile(gl);
    if (!program) {
      gl = null;
      return;
    }
    gl.useProgram(program);
    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
    const location = gl.getAttribLocation(program, 'p');
    gl.enableVertexAttribArray(location);
    gl.vertexAttribPointer(location, 2, gl.FLOAT, false, 0, 0);
    texture(gl, lit, 0);
    texture(gl, mask, 1);
    uniforms = {};
    for (const name of ['tLit', 'tMask', 'R', 'T', 'heat', 'flame', 'red', 'dome']) {
      uniforms[name] = gl.getUniformLocation(program, name);
    }
    gl.uniform1i(uniforms.tLit, 0);
    gl.uniform1i(uniforms.tMask, 1);
    canvas.addEventListener('webglcontextlost', (event) => {
      event.preventDefault();
      cancelAnimationFrame(raf);
      raf = 0;
      gl = null;
      canvas.remove();
    });
    container.append(canvas);
    container.classList.add('hearth-live');
    resize();
    if ('IntersectionObserver' in window) {
      observer = new IntersectionObserver((entries) => {
        visible = entries[entries.length - 1].isIntersecting;
        run();
      });
      observer.observe(container);
    }
    document.addEventListener('visibilitychange', onVisibility);
    window.addEventListener('resize', onResize);
    run();
  }).catch(() => { /* rămâne gradientul din CSS */ });

  return {
    setState(next) {
      if (!STATES[next] || next === mood) return;
      mood = next;
      container.dataset.mood = mood;
      run();
    },
    setDome(on) {
      const value = on ? 1 : 0;
      if (value === dome) return;
      dome = value;
      run();
    },
    destroy() {
      destroyed = true;
      cancelAnimationFrame(raf);
      observer?.disconnect();
      document.removeEventListener('visibilitychange', onVisibility);
      window.removeEventListener('resize', onResize);
      canvas.remove();
    },
  };
}
