#version 300 es
precision highp float;
in vec2 uv;
out vec4 outColor;
uniform int mode;
uniform vec4 tint;
uniform vec4 settings;
uniform vec4 world;
uniform float snowbank[32];

float hash(vec2 p) {return fract(sin(dot(p,vec2(127.1,311.7)))*43758.5453);}
float n(vec2 p) {
    vec2 i=floor(p),f=fract(p); f=f*f*(3.0-2.0*f);
    return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),mix(hash(i+vec2(0,1)),hash(i+1.0),f.x),f.y);
}
float fbm(vec2 p) { return n(p)*.53+n(p*2.03+4.0)*.27+n(p*4.11+1.0)*.13+n(p*8.18)*.07; }
float line(vec2 p,vec2 a,vec2 b) {
    vec2 v=b-a; return length(p-a-v*clamp(dot(p-a,v)/dot(v,v),0.0,1.0));
}
void main() {
    float t=world.x;
    vec2 p=uv+world.zw*.10;
    vec3 color=tint.rgb;
    float a=0.0;
    if(mode==1 || mode==4 || mode==8) {
        vec2 drift=vec2(t*.039*settings.y,t*.006);
        vec2 scales=mode==4?vec2(4,7):vec2(3,11);
        float f=fbm(p*scales+drift);
        float g=fbm(p*scales*1.7-drift*.64+8.2);
        float envelope=mode==4?smoothstep(.3,.76,p.y):1.0-smoothstep(.07,.88,p.y);
        a=smoothstep(.25,.81,f*.73+g*.53)*envelope;
        color*=.69+.31*smoothstep(.2,.9,f+n(p*2.0)*.53);
        if(mode==1 && settings.w>.1) {
            float farther=fbm((p+world.zw*.04)*vec2(5.0,7.0)+drift*.43+13.0);
            float forward=fbm((p-world.zw*.06)*vec2(6.0,14.0)-drift*.77-21.0);
            float backLayer=smoothstep(.38,.82,farther)*(1.0-smoothstep(.18,.85,p.y))*.32;
            float frontLayer=smoothstep(.44,.84,forward)*(1.0-smoothstep(.01,.47,p.y))*.62;
            a=1.0-(1.0-a*.65)*(1.0-backLayer)*(1.0-frontLayer);
            color*=.90+.23*exp(-length((p-vec2(.70,.33))*vec2(world.y,1.0))*2.5);
        }
    } else if(mode==2) {
        float period=mix(18.0,5.5,settings.x);
        float pulse=mod(t+.65,period);
        if(pulse<.45) {
            float seed=floor((t+.65)/period);
            float base=.24+.54*hash(vec2(seed,3));
            float fade=exp(-pulse*12.0);
            float bolt=0.0;
            vec2 previous=vec2(base,1.02);
            for(int i=1;i<12;i++) {
                float j=float(i);
                vec2 next=vec2(base+sin(j*.43)*.12+(hash(vec2(j,seed))-.5)*.19,1.02-j*.073);
                bolt=max(bolt,exp(-line(p,previous,next)*350.0));
                if(i==4 || i==7) {
                    vec2 fork=next+vec2((i==4?.16:-.20),-.14);
                    bolt=max(bolt,exp(-line(p,next,fork)*510.0)*.63);
                }
                previous=next;
            }
            a=(bolt*.54+.065)*fade;
        }
    } else if(mode==3) {
        t*=settings.y;
        float w=.69+sin(p.x*5.4+t*.086)*.12+sin(p.x*12.6-t*.046)*.043;
        float curtain=exp(-abs(p.y-w)*13.0)*(1.0-smoothstep(.0,.25,p.y-w));
        a=curtain*(.20+fbm(vec2(p.x*37.0+t*.12,p.y*5.0))*.67)*smoothstep(.0,.25,p.y);
        color=mix(color,vec3(.47,.40,1),smoothstep(.0,.22,abs(p.y-w))*.65);
    } else if(mode==5) {
        t*=settings.y;
        vec2 v=(p-vec2(.73,1.11))*vec2(world.y,1.0);
        float ray=fbm(vec2(atan(v.y,v.x)*8.0+t*.022,1.0));
        a=pow(ray,3.0)*exp(-length(v)*2.4)*1.4;
    } else if(mode==6) {
        vec2 u=p*vec2(12,19), id=floor(u), f=fract(u)-.5;
        float k=hash(id);
        float drift=fract(t*(.04+k*.12)+k*9.1);
        float distance=length(vec2(f.x,(f.y+.4)*1.5-drift));
        float drop=exp(-distance*16.0);
        float streak=exp(-abs(f.x)*53.0)*smoothstep(.0,.2,f.y+.4-drift*.65)*(1.0-smoothstep(.17,.5,f.y+.4-drift*.65));
        a=(drop*.7+streak*settings.x*.5)*step(.76,k)*settings.x;
    } else if(mode==7) {
        float phase=mod(t,13.0), seed=floor(t/13.0);
        vec2 head=vec2(.8-phase*.91,.86-phase*.37)+vec2(hash(vec2(seed,9))*.13,0);
        a=exp(-line(p,head,head+vec2(.23,.094))*225.0)*(1.0-smoothstep(0.0,.23,length(p-head)))*smoothstep(.0,.22,phase)*(1.0-smoothstep(.62,1.15,phase));
        a*=settings.x;
    } else if(mode==9) {
        float column=clamp(uv.x*31.0,0.0,31.0);
        int b=int(column);
        float base=mix(snowbank[b],snowbank[min(b+1,31)],smoothstep(0.0,1.0,fract(column)));
        float top=base*(.026+n(vec2(uv.x*4.3,9.3))*.061+n(vec2(uv.x*13.0,3.0))*.021);
        a=(1.0-smoothstep(top-.006,top+.003,uv.y))*smoothstep(.0,.15,base);
        color*=.68+n(uv*vec2(110,339))*.30;
    }
    outColor=vec4(clamp(color*settings.z,0.0,1.0),clamp(a*tint.a,0.0,.92));
}
