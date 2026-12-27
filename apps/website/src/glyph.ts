/**
 * The Ü of the icon as a lit 3D object, drawn by one fragment shader without a library.
 *
 * The letter is a signed distance field: half a torus and two capsules. Its two dots are lamps. A phone stands in the letter:
 * it stays an ordinary element of the page under the canvas, and the shader leaves a hole where the phone is in front, adds the
 * shadow and the light of the lamps on it and covers it where the bowl of the letter is nearer. So the phone is as sharp as
 * the rest of the page, and its picture is in the HTML.
 *
 * One unit is the radius of the bowl. The plane of the phone, z = 0, maps to the page without distortion.
 */
const vertex = 'attribute vec2 p;void main(){gl_Position=vec4(p,0.,1.);}';

const fragment = `
precision highp float;
uniform vec2 uSize;      // canvas in device pixels
uniform vec2 uOrigin;    // centre of the bowl in device pixels, y up
uniform float uUnit;     // device pixels in one unit
uniform vec3 uDotA, uDotB;
uniform float uGlow, uTurn, uTilt, uLetter;
uniform vec4 uPhone;     // centre and half size in units
uniform float uCorner, uPhoneZ;
uniform vec3 uTop, uBottom;

const float R = .395;
const float CAM = 9.;

float letter(vec3 p){
  // The letter turns around its own axis, the phone does not.
  float c = cos(uTurn), s = sin(uTurn); p.xz = mat2(c,-s,s,c)*p.xz;
  c = cos(uTilt); s = sin(uTilt); p.yz = mat2(c,-s,s,c)*p.yz;
  float d = p.y < 0. ? length(vec2(length(p.xy)-1., p.z)) : length(vec3(abs(p.x)-1., max(p.y-.92,0.), p.z));
  return d - R;
}
float dots(vec3 p){ return min(length(p-uDotA), length(p-uDotB)) - R; }
float box(vec2 p){ vec2 q = abs(p-uPhone.xy)-uPhone.zw+uCorner; return length(max(q,0.))+min(max(q.x,q.y),0.)-uCorner; }

vec3 normal(vec3 p){
  vec2 e = vec2(.0012,-.0012);
  return normalize(e.xyy*letter(p+e.xyy)+e.yyx*letter(p+e.yyx)+e.yxy*letter(p+e.yxy)+e.xxx*letter(p+e.xxx));
}
// How much of the light from l reaches p past the letter. The lamp is a ball, so the edge of the shadow is soft.
float shade(vec3 p, vec3 l, float k){
  vec3 d = l-p; float far = length(d); d /= far;
  float res = 1., t = .06;
  for(int i=0;i<18;i++){
    float h = letter(p+d*t);
    res = min(res, k*h/t);
    t += clamp(h,.05,.45);
    if(res<.005||t>far) break;
  }
  res = clamp(res,0.,1.);
  return res*res*(3.-2.*res);
}
float occlusion(vec3 p, vec3 n){
  float o = 0.;
  o += .14-letter(p+n*.14);
  o += (.34-letter(p+n*.34))*.6;
  return clamp(1.-o*1.1,0.,1.);
}
// A studio with one soft window above and a horizon, for reflections.
vec3 studio(vec3 d){
  vec3 c = mix(vec3(.02,.16,.115), vec3(.42,.66,.56), smoothstep(-.7,1.,d.y));
  float window = smoothstep(.15,1.,dot(d,normalize(vec3(-.45,.8,.55))));
  return c + vec3(1.,.985,.95)*window*window*1.1;
}
vec3 lamp(vec3 p, vec3 n, vec3 l){
  vec3 d = l-p; float q = dot(d,d);
  return vec3(.50,1.,.76)*(max(dot(n,d/sqrt(q)),0.)*.82+.18)/(1.+q*1.35);
}
vec3 wall(vec2 xy){
  float y = gl_FragCoord.y/uSize.y;
  vec3 c = mix(uBottom,uTop,smoothstep(0.,1.,y));
  vec3 p = vec3(xy,-.95), n = vec3(0.,0.,1.);
  float a = shade(p,uDotA,5.), b = shade(p,uDotB,5.);
  c += (lamp(p,n,uDotA)*a+lamp(p,n,uDotB)*b)*uGlow*.20;
  float key = shade(p, vec3(-2.6,5.2,4.4), 5.);
  c *= mix(.58,1.,mix(1.,key,uLetter));
  return c;
}
float noise(vec2 p){ return fract(sin(dot(p,vec2(12.9898,78.233)))*43758.5453); }

void main(){
  vec2 xy = (gl_FragCoord.xy-uOrigin)/uUnit;
  vec3 ro = vec3(0.,.5,CAM);
  vec3 rd = normalize(vec3(xy,0.)-ro);
  vec4 colour;

  // The balls are exact, only the letter is marched, and only near it.
  float tDot = 1e3; vec3 centre = uDotA;
  for(int i=0;i<2;i++){
    vec3 c = i==0?uDotA:uDotB; vec3 o = ro-c;
    float b = dot(o,rd), h = b*b-dot(o,o)+R*R;
    if(h>0.){ float t = -b-sqrt(h); if(t<tDot){ tDot=t; centre=c; } }
  }
  float t = CAM-1.7, hit = 1e3;
  if(uLetter>.001 && abs(xy.x)<1.75 && xy.y>-1.8 && xy.y<1.7){
    for(int i=0;i<56;i++){
      float h = letter(ro+rd*t);
      if(h<.0012*t*.3){ hit=t; break; }
      t += h*.96;
      if(t>CAM+2.2) break;
    }
  }
  float tPhone = (uPhoneZ-ro.z)/rd.z;
  vec3 atPhone = ro+rd*tPhone;
  float edge = box(atPhone.xy);
  float px = 1./uUnit;
  float phone = uPhone.z>0. ? smoothstep(px*.75,-px*.75,edge) : 0.;

  if(tDot<hit && tDot<1e2){
    vec3 p = ro+rd*tDot, n = normalize(p-centre);
    float f = pow(1.-max(dot(n,-rd),0.),3.);
    // Frosted glass lit from inside: bright in the middle, deeper at the rim.
    float facing = max(dot(n,-rd),0.);
    vec3 c = mix(vec3(.36,.78,.59), vec3(.72,.98,.85), smoothstep(.0,.95,facing));
    c *= .93+.10*n.y;
    c += vec3(1.,1.,.96)*pow(max(dot(reflect(rd,n),normalize(vec3(-.45,.8,.55))),0.),22.)*.42;
    c += studio(reflect(rd,n))*.22*f;
    c = mix(c*vec3(.42,.52,.48),c,uGlow);
    float cover = tDot<tPhone ? 1. : 1.-phone;
    colour = vec4(c,1.)*cover;
  } else if(hit<1e2 && (hit<tPhone || phone<.999)){
    vec3 p = ro+rd*hit, n = normal(p);
    float ao = occlusion(p,n);
    vec3 key = normalize(vec3(-2.6,5.2,4.4)-p);
    float k = max(dot(n,key),0.)*shade(p+n*.02,vec3(-2.6,5.2,4.4),7.);
    vec3 base = vec3(.965,.965,.925);
    // Wrapped light keeps the porcelain bright on the side that faces the reader.
    float soft = max((dot(n,key)+.55)/1.55,0.);
    vec3 c = base*(vec3(1.,.985,.945)*(k*.42+soft*soft*.50) + mix(vec3(.05,.21,.155),vec3(.40,.47,.43),n.y*.5+.5)*(.35+.65*ao)*.62 + .12*max(n.z,0.));
    c += base*(lamp(p,n,uDotA)*shade(p+n*.03,uDotA,3.)+lamp(p,n,uDotB)*shade(p+n*.03,uDotB,3.))*uGlow*.42;
    float f = .05+.55*pow(1.-max(dot(n,-rd),0.),4.);
    c += studio(reflect(rd,n))*f*(.3+.7*ao);
    c = 1.-exp(-c*2.45);
    float front = hit<tPhone ? 1. : 1.-phone;
    // The letter fades in over the picture that stands in for it.
    vec3 back = uLetter<.999 ? wall(xy) : c;
    colour = vec4(mix(back,c,uLetter),1.)*front;
  } else {
    colour = vec4(wall(xy),1.)*(1.-phone);
    // The phone throws a soft shadow on the wall.
    if(uPhone.z>0.){ vec2 q = xy-vec2(.10,-.16); colour.rgb *= 1.-.42*smoothstep(.42,-.12,box(q)); }
  }

  if(phone>.0 && tPhone<hit && tPhone<tDot){
    // On the glass: contact shadow of the letter and the light of the lamps.
    float dark = 1.-smoothstep(.0,.42,letter(atPhone+vec3(0.,0.,.06)));
    vec3 shine = (lamp(atPhone,vec3(0.,0.,1.),uDotA)+lamp(atPhone,vec3(0.,0.,1.),uDotB))*uGlow*.05;
    float a = dark*.38;
    colour += vec4(shine,a)*phone;
  }
  // Without a little noise the dark gradient shows steps.
  colour.rgb += (noise(gl_FragCoord.xy)-.5)/255.*1.4*colour.a;
  gl_FragColor = colour;
}`;

export type Scene = {
  /** Centre of the bowl and size of one unit in CSS pixels from the top left corner of the canvas. */
  origin: [number, number];
  unit: number;
  /** The phone in CSS pixels, or null. */
  phone: {x: number; y: number; width: number; height: number; radius: number} | null;
};
export type Glyph = {destroy: () => void};

type Options = {
  layout: () => Scene;
  /** 0 at the top of the page, 1 when the scene has left the screen. */
  progress: () => number;
  still: boolean;
  onReady: () => void;
  /** The browser took the graphics context back, so the page shows its drawing again. */
  onLost: () => void;
};

const top = [0x0e / 255, 0x6a / 255, 0x51 / 255], bottom = [0x06 / 255, 0x3c / 255, 0x2e / 255];

export function startGlyph(canvas: HTMLCanvasElement, {layout, progress, still, onReady, onLost}: Options): Glyph | null {
  const gl = canvas.getContext('webgl', {alpha: true, premultipliedAlpha: true, antialias: false, powerPreference: 'high-performance'});
  if (!gl) return null;
  const compile = (type: number, source: string) => {
    const shader = gl.createShader(type)!;
    gl.shaderSource(shader, source);
    gl.compileShader(shader);
    return shader;
  };
  const program = gl.createProgram()!;
  gl.attachShader(program, compile(gl.VERTEX_SHADER, vertex));
  gl.attachShader(program, compile(gl.FRAGMENT_SHADER, fragment));
  gl.linkProgram(program);
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) {
    if (!gl.isContextLost()) console.error(gl.getProgramInfoLog(program) || 'The letter did not compile');
    return null;
  }
  gl.useProgram(program);
  gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
  gl.enableVertexAttribArray(0);
  gl.bindAttribLocation(program, 0, 'p');
  gl.vertexAttribPointer(gl.getAttribLocation(program, 'p'), 2, gl.FLOAT, false, 0, 0);
  const at = Object.fromEntries(['uSize', 'uOrigin', 'uUnit', 'uDotA', 'uDotB', 'uGlow', 'uTurn', 'uTilt', 'uLetter', 'uPhone', 'uCorner', 'uPhoneZ', 'uTop', 'uBottom']
    .map(name => [name, gl.getUniformLocation(program, name)]));

  // Detail follows the speed of the device: a slow frame lowers the resolution of the canvas, the page around it stays sharp.
  let quality = Math.min(Math.max(window.devicePixelRatio || 1, 1.5), 2);
  let slow = 0, frame = 0, last = 0, began = 0, visible = true, ready = false;
  const pointer = {x: 0, y: 0};
  const turn = {value: 0, speed: 0}, tilt = {value: 0, speed: 0};
  // Every dot is a ball on a spring. It falls onto the letter and then leans towards the pointer.
  const balls = [-1, 1].map(side => ({home: [side, 2, 0], at: still ? [side, 2, 0] : [side, 4.6 + (side > 0 ? 1.1 : 0), 0], speed: [0, 0, 0]}));

  const spring = (state: {value: number; speed: number}, target: number, dt: number) => {
    state.speed += ((target - state.value) * 38 - state.speed * 9) * dt;
    state.value += state.speed * dt;
  };
  const draw = (now: number) => {
    frame = 0;
    if (!began) began = last = now;
    const elapsed = now - last;
    const dt = Math.min(elapsed / 1000, .033), time = (now - began) / 1000;
    last = now;
    if (ready && !still) {
      slow = elapsed > 24 ? slow + 1 : Math.max(0, slow - .5);
      if (slow > 14 && quality > .75) { quality = Math.max(.75, quality * .8); slow = 0; }
    }
    const {clientWidth: width, clientHeight: height} = canvas;
    // A large window would ask for more pixels than most graphics chips draw in time.
    quality = Math.min(quality, Math.sqrt(3.2e6 / Math.max(1, width * height)));
    const w = Math.round(width * quality), h = Math.round(height * quality);
    if (canvas.width !== w || canvas.height !== h) { canvas.width = w; canvas.height = h; gl.viewport(0, 0, w, h); }
    const {origin, unit, phone} = layout();
    const gone = still ? 0 : progress();

    spring(turn, still ? -.16 : pointer.x * .20 + Math.sin(time * .5) * .035, dt || .016);
    spring(tilt, still ? 0 : pointer.y * .07, dt || .016);
    if (still) turn.value = -.16;
    balls.forEach((ball, index) => {
      const target = [
        ball.home[0] + pointer.x * .13,
        ball.home[1] + Math.sin(time * 1.1 + index * 1.3) * .035 - pointer.y * .10 - gone * gone * 1.6,
        ball.home[2] + .12 + gone * .8,
      ];
      if (still) { ball.at = [ball.home[0], ball.home[1], .12]; return; }
      for (let axis = 0; axis < 3; axis++) {
        const stiff = time < 1.6 ? 46 : 30, damp = time < 1.6 ? 5.6 : 7;
        ball.speed[axis] += ((target[axis] - ball.at[axis]) * stiff - ball.speed[axis] * damp) * dt;
        ball.at[axis] += ball.speed[axis] * dt;
      }
    });

    gl.uniform2f(at.uSize, w, h);
    gl.uniform2f(at.uOrigin, origin[0] * quality, h - origin[1] * quality);
    gl.uniform1f(at.uUnit, unit * quality);
    gl.uniform3fv(at.uDotA, balls[0].at);
    gl.uniform3fv(at.uDotB, balls[1].at);
    gl.uniform1f(at.uGlow, still ? 1 : Math.min(1, Math.max(0, (time - .25) / .9)));
    gl.uniform1f(at.uTurn, turn.value);
    gl.uniform1f(at.uTilt, tilt.value);
    gl.uniform1f(at.uLetter, 1);
    if (phone) {
      gl.uniform4f(at.uPhone, (phone.x + phone.width / 2 - origin[0]) / unit, (origin[1] - phone.y - phone.height / 2) / unit, phone.width / 2 / unit, phone.height / 2 / unit);
      gl.uniform1f(at.uCorner, phone.radius / unit);
    } else gl.uniform4f(at.uPhone, 0, 0, 0, 0);
    gl.uniform1f(at.uPhoneZ, 0);
    gl.uniform3fv(at.uTop, top);
    gl.uniform3fv(at.uBottom, bottom);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    if (!ready) { ready = true; onReady(); }
    if (!still && visible) frame = requestAnimationFrame(draw);
  };
  const wake = () => { if (!frame && visible) { last = performance.now(); frame = requestAnimationFrame(draw); } };

  const move = (event: PointerEvent) => {
    if (event.pointerType === 'touch') return;
    pointer.x = event.clientX / innerWidth * 2 - 1;
    pointer.y = event.clientY / innerHeight * 2 - 1;
  };
  const seen = new IntersectionObserver(([entry]) => { visible = entry.isIntersecting; wake(); });
  const resized = new ResizeObserver(wake);
  const lost = (event: Event) => { event.preventDefault(); visible = false; onLost(); };
  seen.observe(canvas);
  resized.observe(canvas);
  canvas.addEventListener('webglcontextlost', lost);
  if (!still) addEventListener('pointermove', move, {passive: true});
  wake();
  return {destroy: () => {
    visible = false;
    cancelAnimationFrame(frame);
    seen.disconnect();
    resized.disconnect();
    canvas.removeEventListener('webglcontextlost', lost);
    removeEventListener('pointermove', move);
    gl.deleteProgram(program);
  }};
}
