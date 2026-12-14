#version 300 es
precision highp float;
in vec2 uv;
out vec4 outColor;
uniform sampler2D image;
uniform int hasImage;
uniform vec2 fit, offset, rotation, texel;
uniform vec4 tone, grade;
uniform float aspect;

float hash(vec2 p) { return fract(sin(dot(p, vec2(123.4, 456.7))) * 43758.54); }
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f*f*(3.0-2.0*f);
    return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),mix(hash(i+vec2(0,1)),hash(i+1.0),f.x),f.y);
}
float ridge(float x, float seed) {
    return noise(vec2(x*4.5,seed))*.21 + noise(vec2(x*12.0,seed))*.055 + noise(vec2(x*28.0,seed))*.016;
}
vec3 landscape(vec2 p) {
    vec3 c = mix(vec3(.13,.21,.29), vec3(.024,.047,.086), smoothstep(.2,.96,p.y));
    c += vec3(.11,.13,.14)*exp(-length((p-vec2(.72,.66))*vec2(3.1,2.2))*5.0);
    vec2 moon = (p-vec2(.74,.73))*vec2(aspect,1.0);
    c += vec3(.70,.78,.85)*(1.0-smoothstep(.028,.029,length(moon)))*.55;
    vec2 grid = p*vec2(110.0*aspect,110.0);
    float star = step(.991,hash(floor(grid)))*(1.0-smoothstep(.05,.30,length(fract(grid)-.5)))*smoothstep(.53,.85,p.y);
    c += star*.40;
    for(int i=0;i<4;i++) {
        float j=float(i);
        float top=.35-j*.083+ridge(p.x+j*.112,7.0+j*13.0);
        float shape=1.0-smoothstep(top-.002,top+.002,p.y);
        vec3 mountain=mix(vec3(.20,.29,.37),vec3(.027,.066,.097),j/3.0);
        float textureNoise=noise(vec2(p.x*115.0+p.y*43.0,p.y*49.0+j));
        mountain+=vec3(.20,.25,.29)*smoothstep(.59,.88,textureNoise)*smoothstep(top-.087,top,p.y)*(1.0-j*.21);
        c=mix(c,mountain,shape);
    }
    return c;
}
void main() {
    vec3 c;
    if(hasImage==1) {
        vec2 p=uv-.5-offset;
        p.x*=aspect;
        p=mat2(rotation.x,-rotation.y,rotation.y,rotation.x)*p;
        p.x/=aspect;
        p=p*fit+.5;
        if(all(greaterThanEqual(p,vec2(0))) && all(lessThanEqual(p,vec2(1)))) {
            vec2 d=texel*grade.x*20.0;
            c=texture(image,vec2(p.x,1.0-p.y)).rgb;
            if(grade.x>.001) {
                vec2 q=vec2(p.x,1.0-p.y);
                float taps=grade.w>.5?8.0:4.0;
                c=c*.22;
                for(int i=0;i<8;i++) {
                    if(float(i)>=taps) break;
                    float a=float(i)*6.283185/taps;
                    c+=texture(image,q+vec2(cos(a),sin(a))*d).rgb*(.78/taps);
                }
            }
        } else { c=vec3(.015,.022,.032); }
    } else { c=landscape(uv-offset*.28); }
    c=(c-.5)*tone.y+.5+tone.x;
    c=mix(vec3(dot(c,vec3(.2126,.7152,.0722))),c,tone.z);
    c*=vec3(1.0+.23*grade.y,1.0,1.0-.23*grade.y);
    c*=1.0-tone.w*.88;
    c*=1.0-grade.z*smoothstep(.19,.73,length(uv-.5));
    outColor=vec4(clamp(c,0.0,1.0),1.0);
}
