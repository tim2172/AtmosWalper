#version 300 es
precision highp float;
in vec2 uv;
flat in vec4 data;
flat in vec3 normal;
flat in vec2 trail;
out vec4 outColor;
uniform sampler2D atlas;
uniform highp int kind;
uniform vec4 tint;
uniform vec4 light;
uniform vec3 ambient;
uniform float time;

vec2 atlasPoint(vec2 cell, vec2 p) {
    return (cell+clamp(p*.476+.5,.015,.985))/vec2(4.0,2.0);
}

void main() {
    float r=length(uv), x=uv.x, y=uv.y, f=data.y;
    float alpha=0.0;
    vec3 color=tint.rgb;
    float sheen=pow(abs(dot(normal,normalize(vec3(.42,.67,.59)))),8.0);
    if(kind==0) {
        vec2 cell=vec2(mod(data.x,4.0),floor(data.x*.25));
        vec2 at=atlasPoint(cell,uv);
        float mask=texture(atlas,at).r;
        if(dot(trail,trail)>.0025) {
            mask=mask*.58+texture(atlas,atlasPoint(cell,uv+trail*.5)).r*.27+texture(atlas,atlasPoint(cell,uv+trail)).r*.15;
        }
        float bokeh=exp(-r*r*4.6)*(1.0-smoothstep(.72,1.0,r));
        alpha=mix(mask,bokeh,data.z)*mix(.68,1.0,f);
        color*=mix(.72,1.04,abs(dot(normal,vec3(.33,.55,.76))));
        if(light.w>.5 && data.x<4.0 && mask>.08 && data.w<4.1) {
            float side=texture(atlas,atlasPoint(cell,uv+vec2(.017,.023))).r;
            float facet=clamp((mask-side)*.56,-.3,.45);
            color*=1.0+facet*(1.0-data.z);
        }
        color+=vec3(light.y*.22*sheen*(.85+.15*sin(time*1.3+f*19.0)));
    } else if(kind==1) {
        alpha=exp(-x*x*8.0)*smoothstep(-1.0,-.73,y)*(1.0-smoothstep(.0,1.0,y))*.82;
    } else if(kind==2) {
        float petal=length(vec2(x/(.55+.25*y),y*.95));
        alpha=(1.0-smoothstep(.9,1.0,petal))*smoothstep(.02,.19,length(vec2(x*1.6,y-.84)));
        color=mix(color*.65,vec3(1,.87,.93),smoothstep(-.65,.8,y)*.64);
    } else if(kind==3) {
        float width=max(.045,1.0-y*y)*(.46+f*.30);
        float serration=mix(.04,.13,f)*abs(sin(y*(11.0+data.x*4.0)));
        alpha=(1.0-smoothstep(.8,1.0,abs(x)/(width*(1.0-serration))))*(1.0-smoothstep(.85,1.0,abs(y)));
        color=mix(color*.53,mix(color,vec3(.73,.25,.10),f),.60+.40*y);
        color+=.12*exp(-abs(x)*25.0)*alpha;
    } else if(kind==8) {
        alpha=(exp(-pow((r-.84)*19.0,2.0))*.52+exp(-length(uv-vec2(-.36,.48))*10.0)*2.1+.07)*(1.0-smoothstep(.9,1.0,r));
        color=mix(color,vec3(1,.62,.85),smoothstep(-.8,.9,x)*.53);
    } else {
        float pulse=.58+.42*sin(time*(.45+f*.7)+f*29.0);
        alpha=exp(-r*r*(kind==9?8.0:4.8))*(1.0-smoothstep(.63,1.0,r));
        if(kind==4) {
            color=mix(mix(vec3(.34,.30,.28),vec3(.72,.12,.016),step(.26,f)),color,pulse*step(.26,f));
            alpha*=mix(.32,pulse*.85,step(.26,f));
        }
        if(kind==5) { alpha*=.32+sheen*.59; }
        if(kind==6) { alpha*=pulse*pulse; }
        if(kind==10) { alpha*=.34+pulse*.25; }
    }
    color*=light.x*ambient*vec3(1.0+light.z*.17,1.0,1.0-light.z*.17);
    alpha*=tint.a*smoothstep(.70,.87,data.w);
    if(alpha<.006) discard;
    outColor=vec4(clamp(color,0.0,1.0),alpha);
}
