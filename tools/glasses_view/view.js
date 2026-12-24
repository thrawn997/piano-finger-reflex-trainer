// Draws a film of the room (see RoomFilm.kt) as the glasses would show it to a player at the piano:
// a real keyboard and room behind, and the app's models and panels as light added on top.
import * as THREE from 'three';
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';
import { clone } from 'three/addons/utils/SkeletonUtils.js';
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js';

const q = new URLSearchParams(location.search);
const number = (name, or) => q.has(name) ? +q.get(name) : or;
const W = number('w', 1600), H = number('h', 900), SS = number('ss', 2);
const film = await (await fetch('/film/film.json')).json();
const renderer = new THREE.WebGLRenderer({ preserveDrawingBuffer: true });
renderer.setSize(W, H);
renderer.toneMapping = THREE.NoToneMapping;
document.body.appendChild(renderer.domElement);

// The room: sixty-one full-sized keys on a desk, with a wall behind.
const room = new THREE.Scene();
const pitch = film.keys.pitch, [c3x, top, c3z] = film.keys.c3;
const front = c3z + .02, back = front - .145;
const matt = (color, roughness) => new THREE.MeshStandardMaterial({ color, roughness });
function box(w, h, d, x, y, z, material) {
  const mesh = new THREE.Mesh(new THREE.BoxGeometry(w, h, d), material);
  mesh.position.set(x, y, z);
  mesh.castShadow = mesh.receiveShadow = true;
  room.add(mesh);
}
const ivory = matt(0xe9e6df, .35), ebony = matt(0x17171a, .3), shell = matt(0x2a2b30, .55);
const LOW = 14, HIGH = 49, C3 = 21;                                    // white keys, counted from the C below the lowest A
const middle = white => c3x + (white - C3) * pitch;
for (let k = LOW; k <= HIGH; k++) box(pitch - .0011, .016, .145, middle(k), top - .006, (front + back) / 2, ivory);
const black = { 0: -.10, 1: .10, 3: -.14, 4: 0, 5: .14 };              // how far each stands from the crack it covers
for (let k = LOW; k < HIGH; k++) if (k % 7 in black) box(.0118, .013, .094, middle(k) + pitch * (.5 + black[k % 7]), top + .0075, back + .047, ebony);
const left = middle(LOW) - pitch / 2, right = middle(HIGH) + pitch / 2, centre = (left + right) / 2;
box(right - left + .05, .055, .115, centre, top - .010, back - .0585, shell);
box(.024, .06, .26, left - .013, top - .013, back + .015, shell);
box(.024, .06, .26, right + .013, top - .013, back + .015, shell);
box(right - left + .05, .03, .27, centre, top - .038, back + .02, shell);
box(2.4, .03, .9, middle(C3 + 7), top - .073, c3z - .22, matt(0x5b4636, .7));
box(5, 3, .02, 0, 1.2, number('wall', c3z - .95), matt(0x6d6a66, .95));
const lamp = new THREE.DirectionalLight(0xffe9cf, 1.5);
lamp.position.set(-.8, 2.6, .6);
lamp.castShadow = true;
lamp.shadow.mapSize.set(2048, 2048);
lamp.shadow.radius = 5;
Object.assign(lamp.shadow.camera, { left: -1, right: 1, top: 1, bottom: -1, near: .1, far: 6 });
room.add(lamp, new THREE.HemisphereLight(0xcfd8ff, 0x50443a, .55));
room.background = new THREE.Color(0x24211f);
renderer.shadowMap.enabled = true;
renderer.shadowMap.type = THREE.PCFSoftShadowMap;

// What the app put there. Black is no light at all.
const virtual = new THREE.Scene();
virtual.background = new THREE.Color(0);
virtual.environment = new THREE.PMREMGenerator(renderer).fromScene(new RoomEnvironment(), .04).texture;
virtual.environmentIntensity = .55;
const loader = new GLTFLoader(), files = new Map(), pictures = new Map(), models = new Map(), panels = new Map();
const once = (map, key, make) => map.get(key) ?? map.set(key, make()).get(key);
const picture = name => once(pictures, name, async () => {
  const texture = await new THREE.TextureLoader().loadAsync('/film/' + name);
  texture.colorSpace = THREE.SRGBColorSpace;
  texture.anisotropy = 16;
  return texture;
});

// What a shader paints in the app is painted here by the same one: AGSL is GLSL but for a few names.
const flat = new THREE.OrthographicCamera(-1, 1, 1, -1, 0, 1);
const sheetOf = new THREE.PlaneGeometry(2, 2);
async function painted(name, uniforms) {
  const [w, h] = uniforms.size, source = await (await fetch(`/stage/${name}.agsl`)).text();
  const lengths = Object.fromEntries([...source.matchAll(/uniform float([234]?) (\w+)(?:\[(\d+)\])?/g)].map(([, wide, key, many]) => [key, [+wide || 1, +many || 0]]));
  const packed = key => {
    const [wide, many] = lengths[key], values = () => film_[key];
    if (!many) return wide === 1 ? values()[0] : new THREE[`Vector${wide}`](...values());
    return Array.from({ length: many }, (_, i) => new THREE[`Vector${wide}`](...values().slice(i * wide, i * wide + wide)));
  };
  let film_ = uniforms;
  const image = new THREE.WebGLRenderTarget(w, h, { generateMipmaps: true, minFilter: THREE.LinearMipmapLinearFilter, anisotropy: 16 });
  const material = new THREE.RawShaderMaterial({ glslVersion: THREE.GLSL3, uniforms: Object.fromEntries(Object.keys(lengths).map(key => [key, { value: packed(key) }])),
    vertexShader: 'in vec3 position; void main() { gl_Position = vec4(position.xy, 0., 1.); }',
    fragmentShader: `precision highp float; precision highp int;
#define float2 vec2
#define float3 vec3
#define float4 vec4
#define half2 vec2
#define half3 vec3
#define half4 vec4
#define half float
${source.replace(/half4 main\(/, 'vec4 paint(')}
out vec4 colour; void main() { colour = paint(vec2(gl_FragCoord.x, size.y - gl_FragCoord.y)); }` });
  const scene = new THREE.Scene();
  scene.add(new THREE.Mesh(sheetOf, material));
  // The app's colours are those of a screen, with their light already multiplied by how solid they are.
  const mesh = new THREE.Mesh(new THREE.PlaneGeometry(1, 1), new THREE.ShaderMaterial({ transparent: true, depthWrite: false, side: THREE.DoubleSide,
    uniforms: { image: { value: image.texture }, alpha: { value: 1 } }, blending: THREE.CustomBlending, blendSrc: THREE.OneFactor, blendDst: THREE.OneMinusSrcAlphaFactor,
    vertexShader: 'varying vec2 at; void main() { at = uv; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.); }',
    fragmentShader: `uniform sampler2D image; uniform float alpha; varying vec2 at;
      vec3 linear(vec3 c) { return mix(c / 12.92, pow((c + .055) / 1.055, vec3(2.4)), step(.04045, c)); }
      void main() { vec4 c = texture2D(image, at); gl_FragColor = vec4(linear(c.rgb), c.a) * alpha; }` }));
  mesh.renderOrder = -1;
  virtual.add(mesh);
  return { mesh, paint(now, alpha) {
    film_ = now;
    for (const key in lengths) material.uniforms[key].value = packed(key);
    mesh.material.uniforms.alpha.value = alpha;
    const was = renderer.getRenderTarget();
    renderer.setRenderTarget(image);
    renderer.render(scene, flat);
    renderer.setRenderTarget(was);
  } };
}
const paints = new Map();

async function show(frame) {
  const up = new Set();
  for (const m of frame.models) {
    up.add(m.id);
    if (!models.has(m.id)) {
      const file = await once(files, m.m, () => loader.loadAsync('/studio/' + m.m));
      const holder = new THREE.Group(), body = clone(file.scene);
      holder.add(body);
      virtual.add(holder);
      const mixer = new THREE.AnimationMixer(body);
      for (const clip of file.animations) mixer.clipAction(clip).play();
      models.set(m.id, { holder, mixer, length: Math.max(0, ...file.animations.map(clip => clip.duration)) });
    }
    const model = models.get(m.id);
    model.holder.visible = true;
    model.holder.position.fromArray(m.p);
    model.holder.quaternion.fromArray(m.q);
    model.holder.scale.fromArray(m.s);
    // The glasses play a model's animation once, from when it is put up.
    if (model.length) model.mixer.setTime(Math.min((frame.t - m.since) / 1000, model.length - .001));
  }
  for (const p of frame.panels) {
    if (q.has('hide') && new RegExp(q.get('hide')).test(p.name)) continue;
    up.add(p.id);
    if (p.shader) {
      const paint = await once(paints, p.id, () => painted(p.shader, p.u));
      paint.paint(p.u, p.a);
      panels.set(p.id, paint.mesh);
      paint.mesh.visible = true;
      paint.mesh.position.fromArray(p.p);
      paint.mesh.quaternion.fromArray(p.q);
      paint.mesh.scale.set(p.w * p.s[0], p.h * p.s[1], 1);
      continue;
    }
    const sheet = once(panels, p.id, () => {
      const mesh = new THREE.Mesh(new THREE.PlaneGeometry(1, 1), new THREE.MeshBasicMaterial({ transparent: true, depthWrite: false, side: THREE.DoubleSide }));
      virtual.add(mesh);
      return mesh;
    });
    sheet.visible = true;
    sheet.material.map = await picture(p.i);
    sheet.material.opacity = p.a;
    sheet.material.needsUpdate = true;
    sheet.position.fromArray(p.p);
    sheet.quaternion.fromArray(p.q);
    sheet.scale.set(p.w * p.s[0], p.h * p.s[1], 1);
  }
  for (const [id, model] of models) if (!up.has(id)) model.holder.visible = false;
  for (const [id, sheet] of panels) if (!up.has(id)) sheet.visible = false;
}

// The eye. The glasses fill 61 by 37 degrees; "seat" is a wider look round, with their edge drawn in.
const GLASSES = 37.4, fov = number('fov', GLASSES);
const eye = new THREE.PerspectiveCamera(fov, W / H, .02, 30);
const point = (name, or) => new THREE.Vector3().fromArray(q.has(name) ? q.get(name).split(',').map(Number) : or);
eye.position.copy(point('eye', film.eye));
eye.lookAt(point('look', film.look));
const half = degrees => Math.tan(degrees * Math.PI / 360);
const edge = fov > GLASSES ? new THREE.Vector2(half(GLASSES) * 16 / 9 / (half(fov) * W / H), half(GLASSES) / half(fov)) : new THREE.Vector2(9, 9);
const target = () => new THREE.WebGLRenderTarget(W * SS, H * SS, { samples: 4, type: THREE.HalfFloatType });
const seen = target(), light = target();
const lenses = new THREE.Mesh(new THREE.PlaneGeometry(2, 2), new THREE.ShaderMaterial({
  uniforms: { room: { value: seen.texture }, light: { value: light.texture }, dim: { value: number('dim', .42) }, edge: { value: edge } },
  vertexShader: 'varying vec2 at; void main() { at = uv; gl_Position = vec4(position.xy, 0., 1.); }',
  fragmentShader: `uniform sampler2D room, light; uniform float dim; uniform vec2 edge; varying vec2 at;
    vec3 shown(vec3 c) { return mix(c * 12.92, 1.055 * pow(max(c, vec3(0.)), vec3(1. / 2.4)) - .055, step(.0031308, c)); }
    void main() {
      vec2 p = abs(at * 2. - 1.);
      float inside = smoothstep(edge.x, edge.x - .01, p.x) * smoothstep(edge.y, edge.y - .015, p.y);
      gl_FragColor = vec4(shown(min(texture2D(room, at).rgb * dim + clamp(texture2D(light, at).rgb, 0., 1.) * inside, vec3(1.))), 1.);
    }`,
}));
renderer.setRenderTarget(seen);
renderer.render(room, eye);

window.frames_ = film.frames.length;
window.draw = async index => {
  await show(film.frames[index]);
  renderer.setRenderTarget(light);
  renderer.render(virtual, eye);
  renderer.setRenderTarget(null);
  renderer.render(lenses, flat);
};
window.ready = true;
