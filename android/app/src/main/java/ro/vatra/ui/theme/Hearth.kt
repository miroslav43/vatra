package ro.vatra.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import ro.vatra.R

/*
 * Vatra: focul de pe ecranele principale (designul aprobat, runda 3). Pietrele, lemnele și cenușa sunt
 * calculate o dată, în două imagini (res/drawable-nodpi/vatra_lit.webp, vatra_mask.webp; sursa e în
 * design/vatra3d/). Pe Android 13+ un shader AGSL desenează peste ele ce se mișcă: lumina care pâlpâie, jarul,
 * flăcările, scânteile și clopotul de sticlă. Același shader ca pe web (backend/app/web/hearth.js).
 * Arde doar cât ecranul e deschis (RESUMED), cu ~30 de cadre pe secundă; nemișcat la [still] și la
 * „Elimină animațiile”. Pe Android 10–12 rămâne imaginea, cu o strălucire caldă, fără mișcare.
 */

/** Starea focului: liniște = jar care mocnește; cerere = flacără; urgent = mai mare, mai roșu; scut oprit = stins. */
enum class HearthState(val heat: Float, val flame: Float, val red: Float) {
    CALM(1f, 0.16f, 0f),
    ATTENTION(1f, 0.7f, 0f),
    URGENT(1f, 0.95f, 0.55f),
    SHIELD_OFF(0.1f, 0f, 0f),
}

private const val BLEND_MS = 1500
private const val FRAME_MS = 33L
private const val STILL_TIME = 4.2f
private const val IMAGE_W = 840f
private const val IMAGE_H = 560f

private val HEARTH_AGSL = """
uniform shader tLit; uniform shader tMask;
uniform float2 R; uniform float T; uniform float heat; uniform float flame; uniform float red; uniform float dome;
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
 float2 px=float2(st.x*${IMAGE_W},(1.-st.y)*${IMAGE_H});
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
 return half4(half3(col),1.);
}
"""

/** Cele două imagini, decodate o singură dată pentru toată aplicația (~1,9 MB în memorie). */
private object HearthImages {
    @Volatile private var images: Pair<Bitmap, Bitmap>? = null

    fun get(context: Context): Pair<Bitmap, Bitmap> = images ?: synchronized(this) {
        images ?: run {
            val res = context.applicationContext.resources
            val options = BitmapFactory.Options().apply { inScaled = false }
            Pair(
                BitmapFactory.decodeResource(res, R.drawable.vatra_lit, options),
                BitmapFactory.decodeResource(res, R.drawable.vatra_mask, options),
            ).also { images = it }
        }
    }
}

/**
 * Focul, cât [modifier] îi dă. Decorativ: starea o spune textul de lângă el (vezi [HearthCard]).
 * @param still nemișcat (bunica); la fel la „Elimină animațiile”.
 * @param dome clopotul de sticlă (scutul copilului pornit).
 */
@Composable
fun HearthScene(state: HearthState, modifier: Modifier = Modifier, dome: Boolean = false, still: Boolean = false) {
    val frozen = still || reduceMotion()
    val spec: AnimationSpec<Float> = if (frozen) snap() else tween(BLEND_MS)
    val heat by animateFloatAsState(state.heat, spec, label = "heat")
    val flame by animateFloatAsState(state.flame, spec, label = "flame")
    val red by animateFloatAsState(state.red, spec, label = "red")
    val glass by animateFloatAsState(if (dome) 1f else 0f, spec, label = "dome")
    val box = modifier.clearAndSetSemantics { }.background(VatraColors.HearthNight)
    val context = LocalContext.current
    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) createHearthShader(context) else null
    }
    if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        LiveHearth(box, shader, frozen, heat, flame, red, glass)
    } else {
        StillHearth(box, state)
    }
}

/** Shaderul focului, sau null dacă telefonul nu-l poate compila: atunci rămâne imaginea nemișcată. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createHearthShader(context: Context): RuntimeShader? = try {
    val (lit, mask) = HearthImages.get(context)
    RuntimeShader(HEARTH_AGSL).apply {
        setInputShader("tLit", BitmapShader(lit, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        setInputShader("tMask", BitmapShader(mask, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
    }
} catch (e: RuntimeException) {
    Log.w("Vatra", "Focul nu pornește; rămâne imaginea nemișcată", e)
    null
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun LiveHearth(modifier: Modifier, shader: RuntimeShader, frozen: Boolean, heat: Float, flame: Float, red: Float, dome: Float) {
    val brush = remember(shader) { ShaderBrush(shader) }
    val time = remember { mutableFloatStateOf(STILL_TIME) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(frozen, lifecycle) {
        if (frozen) {
            time.floatValue = STILL_TIME
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val start = System.nanoTime()
            while (true) {
                time.floatValue = (System.nanoTime() - start) / 1e9f
                delay(FRAME_MS)
            }
        }
    }
    Canvas(modifier) {
        shader.setFloatUniform("R", size.width, size.height)
        shader.setFloatUniform("T", time.floatValue)
        shader.setFloatUniform("heat", heat)
        shader.setFloatUniform("flame", flame)
        shader.setFloatUniform("red", red)
        shader.setFloatUniform("dome", dome)
        drawRect(brush)
    }
}

/** Android 10–12: imaginea calculată, cu o strălucire caldă după stare, fără mișcare. */
@Composable
private fun StillHearth(modifier: Modifier, state: HearthState) {
    val context = LocalContext.current
    val lit = remember { HearthImages.get(context).first.asImageBitmap() }
    val glow = when (state) {
        HearthState.CALM -> VatraColors.Hearth.copy(alpha = 0.22f)
        HearthState.ATTENTION -> VatraColors.Hearth.copy(alpha = 0.4f)
        HearthState.URGENT -> Color(0x66E5281C)
        HearthState.SHIELD_OFF -> Color.Transparent
    }
    Box(modifier) {
        Image(lit, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(glow, Color.Transparent))))
    }
}

/**
 * Cardul principal al ecranelor „Acasă”: focul, cu propoziția de stare peste el (ca o fotografie cu titlu,
 * în aplicațiile Apple). Propoziția e titlul ecranului pentru TalkBack și se anunță când se schimbă.
 */
@Composable
fun HearthCard(
    state: HearthState,
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    height: Dp = 186.dp,
    shape: Shape = MaterialTheme.shapes.large,
    dome: Boolean = false,
    still: Boolean = false,
    titleStyle: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.headlineSmall,
    extra: @Composable BoxScope.() -> Unit = {},
) {
    Box(modifier.fillMaxWidth().height(height).clip(shape)) {
        HearthScene(state, Modifier.fillMaxSize(), dome = dome, still = still)
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xA6000000))))
                .padding(start = 16.dp, end = 16.dp, top = 36.dp, bottom = 14.dp)
                .semantics(mergeDescendants = true) { heading(); liveRegion = LiveRegionMode.Polite },
        ) {
            Text(title, style = titleStyle, color = Color.White)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.86f))
            }
        }
        extra()
    }
}
