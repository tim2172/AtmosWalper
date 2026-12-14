#version 300 es
precision highp float;
layout(location=0) in vec4 centerSize;
layout(location=1) in vec4 rotationForm;
layout(location=2) in vec4 velocitySeed;
uniform vec4 view;
uniform vec4 optics;
uniform highp int kind;
out vec2 uv;
flat out vec4 data;
flat out vec3 normal;
flat out vec2 trail;
mat3 rotateXYZ(vec3 a) {
    vec3 s=sin(a),c=cos(a);
    return mat3(c.z,s.z,0,-s.z,c.z,0,0,0,1)*mat3(c.y,0,-s.y,0,1,0,s.y,0,c.y)*mat3(1,0,0,0,c.x,s.x,0,-s.x,c.x);
}
void main() {
    vec2 q=vec2(float(gl_VertexID&1),float(gl_VertexID>>1))*2.0-1.0;
    float distance=centerSize.z;
    float dof=clamp(max(0.0,1.0-distance/(.9+optics.x*3.5))*optics.y,0.0,1.0);
    float radius=centerSize.w*mix(1.0,1.5,dof);
    mat3 spin=rotateXYZ(rotationForm.xyz);
    vec3 drift=velocitySeed.xyz*optics.z*.010/max(radius,.02);
    vec2 localDrift=clamp((transpose(spin)*drift).xy,vec2(-.26),vec2(.26));
    vec3 delta=spin*vec3(q*radius*(1.0+abs(localDrift)),0.0);
    normal=spin[2];
    trail=vec2(0.0);
    if(kind==1) {
        vec2 axis=normalize(velocitySeed.xy+vec2(.00001,-.001));
        delta=vec3(axis*q.y*(radius*2.2+length(velocitySeed.xy)*.023)+vec2(-axis.y,axis.x)*q.x*radius*.32,0);
        normal=vec3(0,0,1);
    } else if(kind>=4) {
        delta=vec3(q*radius,0);
        normal=vec3(0,0,1);
    } else if(kind==0) {
        delta=mix(delta,vec3(q*radius*(1.0+abs(localDrift)),0),dof*.94);
        trail=localDrift;
    }
    if(kind!=0) delta.xy+=velocitySeed.xy*q.y*optics.z*.025;
    vec2 p=centerSize.xy+delta.xy+view.yz*(.5+distance*.03);
    float z=max(.2,distance+delta.z);
    gl_Position=vec4(p*vec2(1.83/view.x,1.83),z-.24,z);
    uv=kind==0?q*(1.0+abs(localDrift)):q;
    data=vec4(rotationForm.w,velocitySeed.w,dof,distance);
}
