// Eko 3D (Three.js): el Eko del vídeo de presentación, en 3D de verdad, dentro de la app.
// Cuerpo de arcilla, luz suave con sombras, sombra en el suelo y accesorios en 3D (gorro de fiesta, corona,
// gafas, pajarita). Cada pieza copia en cada fotograma la transformación de su grupo del SVG (#head, #body,
// #armL…), así que todas las animaciones de la app siguen igual; la cara (ojos, bocas, cejas, rubor) sigue
// siendo la del SVG, pintada encima, como los objetos que aún no tienen versión 3D.
// Ajustes › Aspecto › «Eko en 3D». Sin WebGL, el Eko plano de siempre.
import * as THREE from "./vendor/three/three.module.js";

const svg = document.getElementById("mochi");
const pod = document.getElementById("pod");
const stage = document.getElementById("stage");
const wanted = () => !window.EkoSettings || window.EkoSettings.get().look3d !== false;

function start() {
  // ---------- renderer ----------
  let renderer;
  try {
    renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true, premultipliedAlpha: true, powerPreference: "low-power" });
  } catch (e) { console.warn("Eko 3D: sin WebGL", e); return; }
  renderer.setClearColor(0x000000, 0);
  renderer.outputColorSpace = THREE.SRGBColorSpace;
  renderer.shadowMap.enabled = false;   // sin mapa de sombras: hacía bandas; el sombreado de contacto (ao) lo sustituye
  renderer.shadowMap.type = THREE.VSMShadowMap;
  const canvas = renderer.domElement;
  canvas.id = "eko3d";
  canvas.setAttribute("aria-hidden", "true");

  const scene = new THREE.Scene();
  // cámara ortográfica de frente, en píxeles CSS del escenario (x →, y ↑ = -y de pantalla)
  const camera = new THREE.OrthographicCamera(0, 420, 0, -380, 1, 4000);
  camera.position.set(0, 0, 2000);

  // ---------- luces (como el plató del vídeo: principal suave arriba a la izquierda, relleno y contraluz) ----------
  scene.add(new THREE.HemisphereLight(0xf6f4f2, 0x8f7a70, 0.75));
  const key = new THREE.DirectionalLight(0xfff6ee, 2.5);
  key.castShadow = true;
  key.shadow.mapSize.set(384, 384);
  Object.assign(key.shadow.camera, { left: -260, right: 260, top: 260, bottom: -260, near: 1, far: 2400 });
  key.shadow.camera.updateProjectionMatrix();
  key.shadow.bias = -0.0004; key.shadow.normalBias = 1; key.shadow.radius = 12; key.shadow.blurSamples = 24;
  const fill = new THREE.DirectionalLight(0xeef2ff, 0.55);
  const rim = new THREE.DirectionalLight(0xffffff, 1.5);
  scene.add(key, key.target, fill, fill.target, rim, rim.target);
  const KEY_DIR = new THREE.Vector3(-0.18, 0.8, 0.58).normalize();
  const FILL_DIR = new THREE.Vector3(0.7, 0.15, 0.7).normalize();
  const RIM_DIR = new THREE.Vector3(0.45, 0.55, -0.75).normalize();

  // entorno suave (un estudio: cielo cálido, suelo oscuro y dos ventanas) para que el oro y los brillos reflejen algo
  {
    const env = new THREE.Scene();
    const sky = new THREE.SphereGeometry(10, 32, 16), col = [];
    const top = new THREE.Color("#fff6ee"), bot = new THREE.Color("#6e5a52");
    for (let i = 0; i < sky.attributes.position.count; i++) { const y = sky.attributes.position.getY(i) / 10; col.push(...bot.clone().lerp(top, Math.min(1, Math.max(0, y * 0.8 + 0.5))).toArray()); }
    sky.setAttribute("color", new THREE.Float32BufferAttribute(col, 3));
    env.add(new THREE.Mesh(sky, new THREE.MeshBasicMaterial({ vertexColors: true, side: THREE.BackSide })));
    const win = (x, y, z, w, h, v) => { const m = new THREE.Mesh(new THREE.PlaneGeometry(w, h), new THREE.MeshBasicMaterial({ color: new THREE.Color(v, v, v) })); m.position.set(x, y, z); m.lookAt(0, 0, 0); env.add(m); };
    win(-5, 6, 5, 6, 4, 3.5); win(6, 1, 4, 3, 5, 1.6);
    const pm = new THREE.PMREMGenerator(renderer);
    scene.environment = pm.fromScene(env, 0.04).texture;
    scene.environmentIntensity = 0.32;
    pm.dispose();
  }

  // ---------- materiales ----------
  const clay = new THREE.MeshPhysicalMaterial({
    color: new THREE.Color("#EDE3DA"), roughness: 0.5, metalness: 0,
    sheen: 0.35, sheenRoughness: 0.5, sheenColor: new THREE.Color("#fff1e8"),
    specularIntensity: 0.35, envMapIntensity: 0.55,
  });
  // Sombreado de contacto (como la oclusión del render del vídeo): debajo de la cabeza, la parte de arriba del
  // cuerpo y donde las patas entran en el cuerpo la luz no llega; y un toque de «subsurface» cálido en la sombra.
  // contacto con los complementos: un gorro oscurece la cabeza justo bajo el ala; la bufanda, el cuello
  const contact = { uHatY: { value: 999 }, uHatK: { value: 0 }, uHatX: { value: 0 }, uScarfK: { value: 0 } };
  const clayShader = (sh) => {
    Object.assign(sh.uniforms, contact);
    sh.vertexShader = sh.vertexShader
      .replace("#include <common>", "#include <common>\nvarying vec3 vObjP; varying vec3 vObjN;")
      .replace("#include <begin_vertex>", "#include <begin_vertex>\nvObjP = position; vObjN = normal;");
    sh.fragmentShader = sh.fragmentShader
      .replace("#include <common>", "#include <common>\nvarying vec3 vObjP; varying vec3 vObjN;\nuniform float uHatY; uniform float uHatK; uniform float uHatX; uniform float uScarfK;")
      .replace("#include <opaque_fragment>", `
        float ao = 1.0;
        #ifdef AO_HEAD
          // panza de la cabeza: cuanto más mira hacia abajo y más cerca del cuerpo, más oscura
          float down = smoothstep(-0.15, 1.0, -normalize(vObjN).y);
          ao *= 1.0 - 0.3 * down * smoothstep(40.0, -58.0, vObjP.y);
          // sombra suave del gorro sobre la frente (el ala tapa la luz de arriba)
          float hy = uHatY + uHatX * vObjP.x;
          ao *= 1.0 - 0.38 * uHatK * smoothstep(hy - 30.0, hy + 2.0, vObjP.y);
        #endif
        #ifdef AO_BODY
          float tb = smoothstep(-118.0, -40.0, vObjP.y); ao *= 1.0 - 0.42 * tb * tb;
          ao *= 1.0 - 0.3 * uScarfK * smoothstep(-86.0, -60.0, vObjP.y);
        #endif
        #ifdef AO_LEG
          ao *= 1.0 - 0.4 * smoothstep(-136.0, -118.0, vObjP.y);
        #endif
        #ifdef AO_ARM
          ao *= 1.0 - 0.25 * smoothstep(-80.0, -60.0, vObjP.y);
        #endif
        outgoingLight *= ao;
        outgoingLight += diffuseColor.rgb * vec3(0.07, 0.04, 0.03) * (0.5 - 0.5 * dot(normal, normalize(vec3(-0.4, 0.75, 0.55))));
        #include <opaque_fragment>`);
  };
  const clayFor = (def) => { const m = clay.clone(); m.defines = { [def]: "" }; m.onBeforeCompile = clayShader; m.customProgramCacheKey = () => "clay-" + def; return m; };
  const clayHead = clayFor("AO_HEAD"), clayBody = clayFor("AO_BODY"), clayLeg = clayFor("AO_LEG"), clayArm = clayFor("AO_ARM");
  // complementos: misma luz que la arcilla, con oclusión suave en lo que mira hacia abajo (bajo alas, pliegues, bases)
  const accShader = (sh) => {
    sh.fragmentShader = sh.fragmentShader.replace("#include <opaque_fragment>", `
      float hemi = smoothstep(-0.85, 0.65, normal.y);
      outgoingLight *= mix(0.62, 1.0, hemi);
      // las luces suman más de 1: sin esto los colores se queman hacia pastel. Hombro suave que conserva el tono + algo de saturación
      {
        vec3 c = outgoingLight; float mx = max(max(c.r, c.g), c.b), kn = 0.8;
        if (mx > kn) c *= (kn + (1.0 - kn) * (1.0 - exp(-(mx - kn) / (1.0 - kn)))) / mx;
        float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
        outgoingLight = max(mix(vec3(l), c, 1.18), 0.0);
      }
      #include <opaque_fragment>`);
  };
  const mat = (hex, rough = 0.5, extra = {}) => {
    const m = new THREE.MeshPhysicalMaterial({ color: new THREE.Color(hex), roughness: rough, envMapIntensity: extra.metalness ? 1.6 : 0.8, ...extra });
    m.onBeforeCompile = accShader; m.customProgramCacheKey = () => "acc";
    return m;
  };
  // fieltro: el brillo de terciopelo va teñido del propio color (blanco lo lavaba todo a pastel)
  // ---- tela de verdad: relieve de fibras (fieltro), de puntos (lana) y de pelo (borreguito). Sin brillo de plástico ----
  const fabricTex = (size, paint) => {
    const c = document.createElement("canvas"); c.width = c.height = size; paint(c.getContext("2d"), size);
    const t = new THREE.CanvasTexture(c); t.wrapS = t.wrapT = THREE.RepeatWrapping; t.anisotropy = 8; return t;
  };
  let seed = 7; const rnd = () => ((seed = (seed * 16807) % 2147483647) / 2147483647);
  const feltBump = fabricTex(256, (x, w) => {           // fieltro: maraña de fibras cortas
    x.fillStyle = "#7f7f7f"; x.fillRect(0, 0, w, w); x.lineCap = "round";
    for (let i = 0; i < 5200; i++) {
      const px = rnd() * w, py = rnd() * w, a = rnd() * Math.PI, l = 2 + rnd() * 7, v = rnd() < 0.5 ? 255 : 0;
      x.strokeStyle = `rgba(${v},${v},${v},${0.05 + rnd() * 0.12})`; x.lineWidth = 0.6 + rnd() * 1.2;
      for (const o of [0, w]) for (const q of [0, w]) { x.beginPath(); x.moveTo(px - o, py - q); x.lineTo(px - o + Math.cos(a) * l, py - q + Math.sin(a) * l); x.stroke(); }
    }
  });
  const knitBump = fabricTex(128, (x, w) => {           // punto de media: columnas de uves
    x.fillStyle = "#2a2a2a"; x.fillRect(0, 0, w, w); const n = 4, cw = w / n;
    for (let i = 0; i < n; i++) for (let j = 0; j < n; j++) for (const sd of [-1, 1]) {
      const cx = i * cw + cw / 2 + sd * cw * 0.2, cy = j * cw + cw / 2, g = x.createRadialGradient(cx, cy, 0, cx, cy, cw * 0.42);
      g.addColorStop(0, "#f0f0f0"); g.addColorStop(0.7, "#9a9a9a"); g.addColorStop(1, "rgba(42,42,42,0)");
      x.save(); x.translate(cx, cy); x.rotate(sd * 0.55); x.scale(0.42, 1); x.translate(-cx, -cy); x.fillStyle = g; x.beginPath(); x.arc(cx, cy, cw * 0.46, 0, Math.PI * 2); x.fill(); x.restore();
    }
  });
  const furBump = fabricTex(256, (x, w) => {            // borreguito: rizos pequeños
    x.fillStyle = "#606060"; x.fillRect(0, 0, w, w);
    for (let i = 0; i < 1400; i++) { const px = rnd() * w, py = rnd() * w, r = 2 + rnd() * 4, g = x.createRadialGradient(px, py, 0, px, py, r); g.addColorStop(0, "rgba(255,255,255,.55)"); g.addColorStop(1, "rgba(255,255,255,0)"); x.fillStyle = g; x.fillRect(px - r, py - r, r * 2, r * 2); }
  });
  const rep = (t, rx, ry) => { const c = t.clone(); c.repeat.set(rx, ry); c.needsUpdate = true; return c; };
  const fabric = (hex, extra = {}) => mat(hex, 1, { specularIntensity: 0.03, sheen: extra.map ? 0.3 : 0.75, sheenColor: new THREE.Color(hex).lerp(new THREE.Color("#ffffff"), 0.45), sheenRoughness: 0.8, bumpScale: 1.6, ...extra });
  const felt = (hex, extra = {}) => fabric(hex, { bumpMap: rep(feltBump, 6, 3), ...extra });
  const knit = (hex, rx, ry, extra = {}) => fabric(hex, { bumpMap: rep(knitBump, rx, ry), bumpScale: 3.2, ...extra });
  const fur = (hex, rx = 6, ry = 3, extra = {}) => fabric(hex, { bumpMap: rep(furBump, rx, ry), bumpScale: 1.1, sheen: 1, sheenColor: new THREE.Color("#ffffff"), ...extra });

  // ---------- geometría (unidades del SVG; y hacia arriba = -y del SVG; z hacia quien mira) ----------
  const cubic = (p0, p1, p2, p3, n) => {
    const out = [];
    for (let i = 0; i <= n; i++) { const t = i / n, u = 1 - t;
      out.push([u * u * u * p0[0] + 3 * u * u * t * p1[0] + 3 * u * t * t * p2[0] + t * t * t * p3[0],
                u * u * u * p0[1] + 3 * u * u * t * p1[1] + 3 * u * t * t * p2[1] + t * t * t * p3[1]]); }
    return out;
  };
  const arc = (cx, cy, r, a0, a1, n) => { const o = []; for (let i = 0; i <= n; i++) { const a = a0 + (a1 - a0) * i / n; o.push([cx + r * Math.cos(a), cy + r * Math.sin(a)]); } return o; };
  // perfil (radio, y del SVG) de arriba abajo -> torno de Three (de abajo arriba, y hacia arriba)
  const latheFrom = (prof, depth, segs) => {
    const pts = []; let last = null;
    for (const [r, y] of prof.slice().reverse()) {
      if (last && Math.abs(last[0] - r) < 1e-4 && Math.abs(last[1] - y) < 1e-4) continue;
      pts.push(new THREE.Vector2(Math.max(0, r), -y)); last = [r, y];
    }
    const g = new THREE.LatheGeometry(pts, segs);
    g.rotateY(-Math.PI / 2);          // costura detrás
    g.scale(1, 1, depth);
    // normales exactas del torno (sin promediar triángulos: nada de pellizcos en la coronilla ni costuras)
    const nr = g.attributes.normal;
    for (let i = 0; i < nr.count; i++) { const x = nr.getX(i), y = nr.getY(i), z = nr.getZ(i) / depth, l = Math.hypot(x, y, z) || 1; nr.setXYZ(i, x / l, y / l, z / l); }
    return g;
  };
  const headProf = [...cubic([0, -104], [50, -104], [100, -80], [100, 8], 64), ...cubic([100, 8], [100, 44], [70, 58], [0, 58], 48).slice(1)];
  // cuerpo: superelipse (misma silueta que el rectángulo redondeado del dibujo, sin tramo recto que haga banda de luz)
  const bodyProf = Array.from({ length: 97 }, (_, i) => { const t = -Math.PI / 2 + Math.PI * i / 96, c = Math.cos(t), sn = Math.sin(t); return [52 * Math.pow(Math.max(0, c), 2 / 2.5), 93 + 53 * Math.sign(sn) * Math.pow(Math.abs(sn), 2 / 2.5)]; });
  const legProf = [[0, 118], ...arc(0, 133, 15, -Math.PI / 2, 0, 24), [15, 147], ...arc(0, 161, 15, 0, Math.PI / 2, 24)];
  // radio de la cabeza a una altura y del SVG -> para apoyar cosas en su superficie
  const headR = (y) => { let best = 0; for (let i = 1; i < headProf.length; i++) { const [r0, y0] = headProf[i - 1], [r1, y1] = headProf[i]; if ((y0 - y) * (y1 - y) <= 0 && y0 !== y1) best = Math.max(best, r0 + (r1 - r0) * (y - y0) / (y1 - y0)); } return best; };
  const headZ = (x, y) => 0.86 * Math.sqrt(Math.max(0, headR(y) ** 2 - x * x));


  const mesh = (geo, m) => { const o = new THREE.Mesh(geo, m); o.castShadow = true; o.receiveShadow = true; return o; };
  const legGeo = (x) => { const g = latheFrom(legProf, 1.0, 48); g.translate(x, 0, 0); return g; };
  const armGeo = (x, deg) => { const g = new THREE.SphereGeometry(1, 64, 48); g.scale(14, 34, 13); g.rotateZ(-deg * Math.PI / 180); g.translate(x, -92, -4); return g; };

  const D = Math.PI / 180;
  // ---------- esqueleto ----------
  // Cada pieza es un grupo cuya matriz se calcula en cada fotograma: matriz de #pet (posición, salto, inclinación,
  // aplastado: lo que ya hace la app) × la pose propia en 3D (giro real del cuerpo y la cabeza, brazos y patas
  // articulados en hombros y caderas), a partir de window.EKO_RIG que deja main.js al dibujar.
  const newPart = (obj) => { const g = new THREE.Group(); g.matrixAutoUpdate = false; if (obj) g.add(obj); scene.add(g); return g; };
  const R = {
    legL: newPart(mesh(legGeo(-21), clayLeg)), legR: newPart(mesh(legGeo(21), clayLeg)),
    armL: newPart(mesh(armGeo(-60, 12), clayArm)), armR: newPart(mesh(armGeo(60, -12), clayArm)),
    body: newPart(mesh(latheFrom(bodyProf, 0.84, 96), clayBody)),
    head: newPart(mesh(latheFrom(headProf, 0.86, 128), clayHead)),
  };
  const local = {};   // pose de cada pieza respecto a #pet (unidades del SVG, y hacia arriba)
  for (const k in R) local[k] = new THREE.Matrix4();

  // ---------- cara: ojos, cejas, bocas, rubor… pintados en la cabeza ----------
  // Se dibujan los mismos elementos del SVG (con sus formas y expresiones) en una textura que va pegada a la
  // cabeza 3D: al girarse, la cara gira con ella. Solo se repinta cuando cambia algo de la cara.
  const FX0 = -110, FY0 = -30, FWU = 220, FHU = 120, FS = 1024 / FWU;
  const faceCanvas = document.createElement("canvas");
  faceCanvas.width = Math.round(FWU * FS); faceCanvas.height = Math.round(FHU * FS);
  const fctx = faceCanvas.getContext("2d");
  const faceTex = new THREE.CanvasTexture(faceCanvas);
  faceTex.colorSpace = THREE.SRGBColorSpace; faceTex.anisotropy = 4;
  const faceGeo = latheFrom(headProf, 0.86, 128);
  {
    const pos = faceGeo.attributes.position, uv = faceGeo.attributes.uv;
    for (let i = 0; i < pos.count; i++) {
      const x = pos.getX(i), y = pos.getY(i), z = pos.getZ(i);
      // por detrás: fuera de la textura pero del mismo lado, para que ningún triángulo barra toda la cara (dejaba una raya)
      if (z < 2) uv.setXY(i, x >= 0 ? 3 : -2, 1 - (-y - FY0) / FHU);
      else uv.setXY(i, (x - FX0) / FWU, 1 - (-y - FY0) / FHU);
    }
  }
  const faceMat = new THREE.MeshStandardMaterial({ map: faceTex, transparent: true, roughness: 0.6, depthWrite: false, polygonOffset: true, polygonOffsetFactor: -4, polygonOffsetUnits: -4 });
  const faceMesh = new THREE.Mesh(faceGeo, faceMat);
  faceMesh.renderOrder = 2;
  R.head.add(faceMesh);

  const $ = (q) => document.querySelector(q);
  const headNode = document.getElementById("head");
  const faceRoots = ["eyes", "mouth", "mouthShapes", "snack", "accFace"].map((id) => document.getElementById(id)).filter(Boolean);
  const faceSkip = new Set([document.getElementById("readGlasses")]);
  const imgCache = new Map();
  const gradColor = (url) => {
    const id = (url.match(/url\(["']?#([^"')]+)/) || [])[1];
    const stop = id && document.querySelector(`#${CSS.escape(id)} stop`);
    return stop ? (stop.getAttribute("stop-color") || getComputedStyle(stop).stopColor) : "#888";
  };
  const blurOf = (el) => {
    const f = el.getAttribute("filter"); if (!f) return 0;
    const id = (f.match(/url\(#([^)]+)\)/) || [])[1];
    const g = id && document.querySelector(`#${CSS.escape(id)} feGaussianBlur`);
    return g ? parseFloat(g.getAttribute("stdDeviation")) || 0 : 0;
  };
  let faceDirty = true;
  function paintFace() {
    const hm = headNode.getCTM(); if (!hm) return;
    const inv = hm.inverse();
    fctx.setTransform(1, 0, 0, 1, 0, 0);
    fctx.clearRect(0, 0, faceCanvas.width, faceCanvas.height);
    let pending = false;
    const walk = (el, alpha) => {
      if (faceSkip.has(el)) return;
      const cs = getComputedStyle(el);
      if (cs.display === "none") return;
      const a = alpha * (parseFloat(cs.opacity) || 0);
      if (a <= 0.003) return;
      const tag = el.tagName.toLowerCase();
      if (tag === "g") { for (const c of el.children) walk(c, a); return; }
      const m = inv.multiply(el.getCTM());
      fctx.setTransform(FS * m.a, FS * m.b, FS * m.c, FS * m.d, FS * (m.e - FX0), FS * (m.f - FY0));
      const blur = blurOf(el);
      fctx.filter = blur ? `blur(${(blur * FS * Math.sqrt(Math.abs(m.a * m.d - m.b * m.c))).toFixed(1)}px)` : "none";
      fctx.globalAlpha = a;
      if (tag === "image") {
        const href = el.getAttribute("href");
        let img = imgCache.get(href);
        if (!img) { img = new Image(); img.onload = () => { faceDirty = true; }; img.src = href; imgCache.set(href, img); }
        if (img.complete && img.naturalWidth) fctx.drawImage(img, +el.getAttribute("x") || 0, +el.getAttribute("y") || 0, +el.getAttribute("width"), +el.getAttribute("height"));
        else pending = true;
        return;
      }
      const p = new Path2D();
      const n = (k) => parseFloat(el.getAttribute(k)) || 0;
      if (tag === "path") { const d = el.getAttribute("d"); if (!d) return; p.addPath(new Path2D(d)); }
      else if (tag === "circle") p.arc(n("cx"), n("cy"), Math.max(0, n("r")), 0, Math.PI * 2);
      else if (tag === "ellipse") p.ellipse(n("cx"), n("cy"), Math.max(0, n("rx")), Math.max(0, n("ry")), 0, 0, Math.PI * 2);
      else if (tag === "line") { p.moveTo(n("x1"), n("y1")); p.lineTo(n("x2"), n("y2")); }
      else if (tag === "rect") p.rect(n("x"), n("y"), n("width"), n("height"));
      else return;
      const fill = cs.fill, stroke = cs.stroke;
      if (fill && fill !== "none") {
        fctx.fillStyle = fill.startsWith("url") ? gradColor(fill) : fill;
        fctx.globalAlpha = a * (parseFloat(cs.fillOpacity) || 1);
        fctx.fill(p, cs.fillRule === "evenodd" ? "evenodd" : "nonzero");
      }
      const sw = parseFloat(cs.strokeWidth);
      if (stroke && stroke !== "none" && sw > 0) {
        fctx.strokeStyle = stroke.startsWith("url") ? gradColor(stroke) : stroke;
        fctx.globalAlpha = a * (parseFloat(cs.strokeOpacity) || 1);
        fctx.lineWidth = sw; fctx.lineCap = cs.strokeLinecap; fctx.lineJoin = cs.strokeLinejoin;
        fctx.stroke(p);
      }
    };
    for (const r of faceRoots) walk(r, 1);
    fctx.filter = "none"; fctx.globalAlpha = 1;
    faceTex.needsUpdate = true;
    if (pending) faceDirty = true;
  }
  // huella barata de todo lo que cambia la cara (expresión, parpadeo, mirada, boca, objetos de la cara)
  const sigEls = ["eyes", "mouth", "mouthShapes", "snack", "accFace"].map((id) => document.getElementById(id)).filter(Boolean);
  const openEls = [...document.querySelectorAll("#eyes .open")];
  const accFaceKids = [...(document.getElementById("accFace")?.querySelectorAll("[data-acc],[data-prop]") || [])];
  let lastSig = "", lastPaint = 0;
  const faceSig = () => {
    const d = stage.dataset;
    let s = `${d.eyes}|${d.brows}|${d.mouth}|${d.mood}|${stage.className}|${document.body.className}`;
    for (const e of sigEls) s += "|" + e.getAttribute("transform") + e.getAttribute("rx") + e.getAttribute("ry") + e.getAttribute("cx") + e.getAttribute("cy") + e.style.display;
    for (const e of openEls) s += "|" + e.getAttribute("transform");
    for (const e of accFaceKids) s += e.style.display;
    return s;
  };

  // ---------- sombra de contacto en el suelo (sigue a la elipse del SVG) ----------
  const shadowTex = (() => {
    const c = document.createElement("canvas"); c.width = c.height = 128;
    const x = c.getContext("2d"), gr = x.createRadialGradient(64, 64, 0, 64, 64, 64);
    gr.addColorStop(0, "rgba(42,26,18,1)"); gr.addColorStop(0.45, "rgba(42,26,18,.55)"); gr.addColorStop(1, "rgba(42,26,18,0)");
    x.fillStyle = gr; x.fillRect(0, 0, 128, 128);
    const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; return t;
  })();
  const shadowMat = new THREE.MeshBasicMaterial({ map: shadowTex, transparent: true, depthWrite: false, opacity: 0.5 });
  const shadowGeo = new THREE.PlaneGeometry(190, 34); shadowGeo.translate(0, -176, -160);
  const shadowMesh = new THREE.Mesh(shadowGeo, shadowMat); shadowMesh.renderOrder = -1;
  const shadowG = newPart(shadowMesh);
  const shadowNode = document.getElementById("shadow");

  // ---------- accesorios en 3D ----------
  // torno: perfil [r, y] (de abajo hacia fuera, subiendo y volviendo por arriba hacia dentro)
  const lathe = (pts, seg = 64) => new THREE.LatheGeometry(pts.map(([r, y]) => new THREE.Vector2(r, y)), seg);
  // caja con todas las aristas redondeadas, centrada
  const roundBox = (w, h, d, r = 4, rc = r) => {
    const sw = w / 2 - r, sh = h / 2 - r, c = Math.min(rc, sw, sh) * 0.999, s = new THREE.Shape();
    s.moveTo(-sw + c, -sh); s.lineTo(sw - c, -sh); s.quadraticCurveTo(sw, -sh, sw, -sh + c); s.lineTo(sw, sh - c); s.quadraticCurveTo(sw, sh, sw - c, sh);
    s.lineTo(-sw + c, sh); s.quadraticCurveTo(-sw, sh, -sw, sh - c); s.lineTo(-sw, -sh + c); s.quadraticCurveTo(-sw, -sh, -sw + c, -sh);
    const g = new THREE.ExtrudeGeometry(s, { depth: Math.max(0.01, d - 2 * r), bevelEnabled: true, bevelThickness: r, bevelSize: r, bevelSegments: 5, curveSegments: 10 });
    g.translate(0, 0, -(d - 2 * r) / 2); g.computeVertexNormals(); return g;
  };
  // gorro de fiesta: fieltro azul con lunares blancos y pompón
  const dots = (() => {
    const c = document.createElement("canvas"); c.width = 512; c.height = 256;
    const x = c.getContext("2d"); x.fillStyle = "#5E9BE3"; x.fillRect(0, 0, 512, 256);
    x.fillStyle = "#FBFAF7";
    for (let row = 0; row < 6; row++) for (let i = 0; i < 9; i++) {
      const px = (i + (row % 2) * 0.5) * 512 / 9, py = 22 + row * 40, r = 8 + (row * 7 + i * 3) % 5;
      x.beginPath(); x.ellipse(px, py, r * (1.5 - row * 0.1), r, 0, 0, Math.PI * 2); x.fill();
    }
    const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; t.wrapS = THREE.RepeatWrapping; return t;
  })();
  const hat = new THREE.Group();
  {
    const cone = mesh(new THREE.ConeGeometry(47, 120, 64, 1, true), felt("#ffffff", { map: dots, bumpMap: rep(feltBump, 5, 2), sheenColor: new THREE.Color("#a9cdf5"), side: THREE.DoubleSide }));
    cone.position.y = 60; cone.scale.z = 0.86;
    const pom = mesh(new THREE.SphereGeometry(16, 32, 20), fur("#8EBBF0", 3, 2, { sheenColor: new THREE.Color("#d8e8fb") }));
    pom.position.y = 124;
    const rim = mesh(new THREE.TorusGeometry(47, 4.6, 12, 72), felt("#4F8CD8"));
    rim.rotation.x = Math.PI / 2; rim.scale.y = 0.86; rim.position.y = 1;
    hat.add(cone, pom, rim);
  }
  // corona dorada: banda de una pieza con cinco puntas, bolitas y gemas
  const crown = new THREE.Group();
  {
    const gold = mat("#F7C443", 0.3, { metalness: 0.45, clearcoat: 0.7, clearcoatRoughness: 0.2 });
    // banda con grosor: sección de cápsula (cara exterior, canto superior redondo, cara interior, canto inferior)
    const N = 200, TH = 3.4, baseH = 40, peakH = 46, pos = [], idx = [], sec = [];
    const SA = 10, SB = 6; // puntos por cara recta y por semicírculo
    for (let j = 0; j <= SA; j++) sec.push([0, j / SA, 0]);                       // exterior, sube
    for (let j = 1; j < SB; j++) { const t = Math.PI * j / SB; sec.push([-(1 - Math.cos(t)), 1, Math.sin(t)]); } // canto superior
    for (let j = 0; j <= SA; j++) sec.push([-2, 1 - j / SA, 0]);                  // interior, baja
    for (let j = 1; j < SB; j++) { const t = Math.PI * j / SB; sec.push([-(1 + Math.cos(t)), 0, Math.sin(t)]); } // canto inferior
    const M = sec.length;
    for (let i = 0; i <= N; i++) {
      const a = 2 * Math.PI * i / N, pk = Math.pow(0.5 + 0.5 * Math.cos(5 * (a - Math.PI / 2)), 4), h = baseH + peakH * pk;
      for (const [dr, f, bump] of sec) {
        const y = f * h + bump * TH * 0.5 * (f > 0.5 ? 1 : -1), r = 72 + 12 * (Math.min(h, Math.max(0, y)) / (baseH + peakH)) + dr * TH * 0.5;
        pos.push(r * Math.cos(a), y, 0.86 * r * Math.sin(a));
      }
    }
    for (let i = 0; i < N; i++) for (let j = 0; j < M; j++) { const a0 = i * M + j, a1 = (i + 1) * M + j, b0 = i * M + (j + 1) % M, b1 = (i + 1) * M + (j + 1) % M; idx.push(a0, b0, a1, a1, b0, b1); }
    const g = new THREE.BufferGeometry(); g.setAttribute("position", new THREE.Float32BufferAttribute(pos, 3)); g.setIndex(idx); g.computeVertexNormals();
    crown.add(mesh(g, mat("#F7C443", 0.3, { metalness: 0.45, clearcoat: 0.7, clearcoatRoughness: 0.2, side: THREE.DoubleSide })));
    // cordón redondo en la base
    const cord = mesh(new THREE.TorusGeometry(76, 3.6, 12, 120), gold); cord.rotation.x = Math.PI / 2; cord.scale.y = 0.86; cord.position.y = 2; crown.add(cord);
    for (let k = 0; k < 5; k++) {
      const a = Math.PI / 2 + k * 2 * Math.PI / 5, r = 82.5;
      const b = mesh(new THREE.SphereGeometry(k === 0 ? 11 : 9.5, 28, 18), gold);
      b.position.set(r * Math.cos(a), baseH + peakH + 5, 0.86 * r * Math.sin(a)); crown.add(b);
    }
    const gem = (hex, a, s, y) => {
      const m = mesh(new THREE.SphereGeometry(s, 24, 16), mat(hex, 0.08, { clearcoat: 1 }));
      const rr = 72 + 12 * y / 86 + 1.5; m.position.set(rr * Math.cos(a), y, 0.86 * rr * Math.sin(a) + 1);
      m.lookAt(m.position.x * 2, y, m.position.z * 2); m.scale.z = 0.55; crown.add(m);
    };
    gem("#F0609A", Math.PI / 2, 11, 21); gem("#4FB7E6", Math.PI / 2 - 0.72, 8, 20); gem("#4FB7E6", Math.PI / 2 + 0.72, 8, 20); gem("#4FB7E6", Math.PI / 2 - 1.45, 7, 19); gem("#4FB7E6", Math.PI / 2 + 1.45, 7, 19);
  }
  // gafas redondas marrones: aros sobre los ojos, puente y patillas hacia atrás
  const glasses = new THREE.Group();
  {
    const frame = mat("#5A3B2E", 0.32, { clearcoat: 0.6 });
    for (const s of [-1, 1]) {
      const cx = 32 * s, cy = -20, z = headZ(cx, 20) + 4.5;
      const ring = mesh(new THREE.TorusGeometry(22, 2.8, 12, 56), frame); ring.position.set(cx, cy, z); ring.rotation.y = s * 0.28; glasses.add(ring);
      const lens = new THREE.Mesh(new THREE.CircleGeometry(21, 40), new THREE.MeshPhysicalMaterial({ color: 0xffffff, roughness: 0.05, transparent: true, opacity: 0.1, depthWrite: false }));
      lens.position.copy(ring.position); lens.rotation.y = ring.rotation.y; glasses.add(lens);
      // la patilla va pegada a la piel y se mete en la cabeza antes del contorno (no asoma como una raya)
      const tp = [[cx + 21.5 * s, z - 6], [64 * s, headZ(64, 20) + 3.2], [76 * s, headZ(76, 20) + 2.6], [86 * s, headZ(86, 20) + 1.2], [92 * s, headZ(92, 20) - 4]];
      const temple = new THREE.CatmullRomCurve3(tp.map(([x, zz], i) => new THREE.Vector3(x, cy + 2 + i * 0.8, zz)));
      glasses.add(mesh(new THREE.TubeGeometry(temple, 28, 2.4, 10), frame));
    }
    const bz = headZ(0, 20) + 4.5;
    const bridge = new THREE.QuadraticBezierCurve3(new THREE.Vector3(-11, -18, bz - 3), new THREE.Vector3(0, -12, bz + 2), new THREE.Vector3(11, -18, bz - 3));
    glasses.add(mesh(new THREE.TubeGeometry(bridge, 12, 2.4, 8), frame));
  }
  // pajarita roja
  const bowtie = new THREE.Group();
  {
    const red = felt("#D9323A", { bumpMap: rep(feltBump, 2, 2), bumpScale: 1.2 });
    // alas abullonadas: silueta de lazo extruida con bisel grande y un pliegue en el centro
    const wing = new THREE.Shape();
    wing.moveTo(2, -6); wing.bezierCurveTo(10, -9, 18, -19, 26, -17); wing.bezierCurveTo(33, -15, 34, -6, 33, 0);
    wing.bezierCurveTo(34, 6, 33, 15, 26, 17); wing.bezierCurveTo(18, 19, 10, 9, 2, 6); wing.lineTo(2, -6);
    const wg = new THREE.ExtrudeGeometry(wing, { depth: 4, bevelEnabled: true, bevelThickness: 6, bevelSize: 4, bevelSegments: 8, curveSegments: 24 });
    wg.translate(0, 0, -2);
    const wp = wg.attributes.position;
    for (let i = 0; i < wp.count; i++) { const x = wp.getX(i), y = wp.getY(i), z = wp.getZ(i); wp.setZ(i, z * (0.55 + 0.45 * Math.min(1, x / 18)) - 2.2 * Math.exp(-y * y / 30) * Math.min(1, x / 10) * Math.sign(z || 1) - 3 * Math.min(1, x / 26)); }
    wg.computeVertexNormals();
    for (const s of [-1, 1]) { const w = mesh(wg, red); w.scale.x = s; w.position.x = s * 3; bowtie.add(w); }
    const knot = mesh(roundBox(15, 19, 13, 5.5), red); knot.position.z = 2; bowtie.add(knot);
    bowtie.scale.setScalar(0.92);
  }
  // gorro blando (Papá Noel, elfo): cono que se dobla hacia atrás, ribete mullido y pompón o cascabel
  const tubeVar = (curve, n, radius, radial = 40) => {
    const fr = curve.computeFrenetFrames(n, false), pos = [], nor = [], idx = [], P = new THREE.Vector3(), N = new THREE.Vector3();
    for (let i = 0; i <= n; i++) {
      curve.getPointAt(i / n, P); const r = radius(i / n);
      for (let j = 0; j <= radial; j++) {
        const a = j / radial * Math.PI * 2;
        N.copy(fr.normals[i]).multiplyScalar(Math.cos(a)).addScaledVector(fr.binormals[i], Math.sin(a)).normalize();
        pos.push(P.x + r * N.x, P.y + r * N.y, P.z + r * N.z); nor.push(N.x, N.y, N.z);
      }
    }
    for (let i = 0; i < n; i++) for (let j = 0; j < radial; j++) { const a = i * (radial + 1) + j, b = a + radial + 1; idx.push(a, a + 1, b, b, a + 1, b + 1); }
    const g = new THREE.BufferGeometry(); g.setAttribute("position", new THREE.Float32BufferAttribute(pos, 3)); g.setAttribute("normal", new THREE.Float32BufferAttribute(nor, 3)); g.setIndex(idx);
    g.computeVertexNormals(); return g;
  };
  const floppyHat = (body, brim, tip, maps = {}) => {
    const g = new THREE.Group();
    const curve = new THREE.CatmullRomCurve3([new THREE.Vector3(0, 56, 0), new THREE.Vector3(6, 112, -6), new THREE.Vector3(42, 148, -22), new THREE.Vector3(80, 142, -46), new THREE.Vector3(98, 110, -66)]);
    const coneG = tubeVar(curve, 60, (u) => 88 * Math.pow(1 - u, 1.05) + 5), cuv = [];
    for (let i = 0; i <= 60; i++) for (let j = 0; j <= 40; j++) cuv.push(j / 40, i / 60);
    coneG.setAttribute("uv", new THREE.Float32BufferAttribute(cuv, 2));
    const cone = mesh(coneG, maps.body ? felt("#ffffff", { map: maps.body }) : felt(body));
    cone.scale.z = 0.88; g.add(cone);
    const ring = mesh(new THREE.TorusGeometry(97, 20, 24, 120), maps.brimMat || (maps.brim ? knit("#ffffff", 60, 4, { map: maps.brim }) : felt(brim)));
    ring.rotation.x = Math.PI / 2; ring.scale.set(1, 0.86, 1.05); ring.position.y = 58; g.add(ring);
    const end = curve.getPointAt(1); tip.position.copy(end); tip.position.z *= 0.88; g.add(tip);
    return g;
  };
  const santa = floppyHat("#C9202B", "#F7F2EA", mesh(new THREE.SphereGeometry(23, 28, 18), fur("#FFFDF8", 4, 3)), { brimMat: fur("#FFFDF8", 40, 5) });
  // elfo como en el dibujo: verde con estrellitas doradas, ribete a rayas rojas y blancas y cascabel
  const texOf = (w, h, paint, rx = 1, ry = 1) => { const c = document.createElement("canvas"); c.width = w; c.height = h; paint(c.getContext("2d"), w, h); const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; t.wrapS = t.wrapT = THREE.RepeatWrapping; t.repeat.set(rx, ry); return t; };
  const elfBody = texOf(512, 512, (x, w, h) => { x.fillStyle = "#2F8A3E"; x.fillRect(0, 0, w, h); x.fillStyle = "#F5CF5A";
    for (let i = 0; i < 11; i++) { const cx = (i * 211) % w, cy = 50 + ((i * 157) % (h - 100)), r = 18; x.beginPath(); for (let k = 0; k < 10; k++) { const a = -Math.PI / 2 + k * Math.PI / 5, rr = k % 2 ? r * 0.45 : r; x.lineTo(cx + rr * Math.cos(a), cy + rr * Math.sin(a)); } x.closePath(); x.fill(); } });
  const elfCuff = texOf(256, 64, (x, w, h) => { for (let i = 0; i < 8; i++) { x.fillStyle = i % 2 ? "#F7F2EA" : "#D52A30"; x.fillRect(i * w / 8, 0, w / 8 + 1, h); } }, 5, 1);
  const elf = floppyHat("#2F8A3E", "#D52A30", mesh(new THREE.SphereGeometry(13, 28, 18), mat("#F5C445", 0.3, { metalness: 0.45, clearcoat: 0.7 })), { body: elfBody, brim: elfCuff });
  // cuernos de reno: tronco curvo con dos puntas, de felpa marrón, y un puño más oscuro en la base
  const antlers = new THREE.Group();
  {
    const fur = mat("#8A4B2C", 1, { sheen: 1, sheenColor: new THREE.Color("#d9a07c"), sheenRoughness: 0.6 });
    const cuffM = mat("#6B3520", 1, { sheen: 0.8, sheenColor: new THREE.Color("#b77a58") });
    for (const s of [-1, 1]) {
      const a = new THREE.Group();
      const beam = new THREE.CatmullRomCurve3([new THREE.Vector3(0, 0, 0), new THREE.Vector3(2 * s, 40, 0), new THREE.Vector3(-4 * s, 72, 0), new THREE.Vector3(4 * s, 96, 0)]);
      a.add(mesh(tubeVar(beam, 30, (u) => 10.5 - 3 * u, 20), fur));
      const tine = (pts, r0) => a.add(mesh(tubeVar(new THREE.CatmullRomCurve3(pts.map((p) => new THREE.Vector3(p[0] * s, p[1], p[2] || 0))), 16, (u) => r0 - 2.5 * u, 16), fur));
      tine([[1, 44], [14, 52], [24, 66]], 8.5);
      tine([[-3, 70], [-14, 76], [-20, 88]], 7.5);
      for (const [x, y] of [[4, 96], [24, 66], [-20, 88]]) { const b = mesh(new THREE.SphereGeometry(x === 4 ? 7.5 : 6, 16, 12), fur); b.position.set(x * s, y, 0); a.add(b); }
      const cuff = mesh(new THREE.CylinderGeometry(15, 16, 18, 28), cuffM); cuff.position.y = 4; a.add(cuff);
      a.position.set(46 * s, 82, -10); a.rotation.z = -18 * s * D; a.rotation.x = -8 * D;
      antlers.add(a);
    }
  }
  // ---------- más complementos en 3D (fase 2) ----------
  const canvasTex = (w, h, paint, repeat) => {
    const c = document.createElement("canvas"); c.width = w; c.height = h; paint(c.getContext("2d"), w, h);
    const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace;
    if (repeat) { t.wrapS = t.wrapT = THREE.RepeatWrapping; } return t;
  };
  const star = (x, cx, cy, r) => { x.beginPath(); for (let i = 0; i < 10; i++) { const a = -Math.PI / 2 + i * Math.PI / 5, rr = i % 2 ? r * 0.45 : r; x.lineTo(cx + rr * Math.cos(a), cy + rr * Math.sin(a)); } x.closePath(); x.fill(); };
  // tubo con radio variable y coordenadas de textura (u alrededor, v a lo largo)
  const tubeUV = (curve, n, radius, radial = 40) => {
    const g = tubeVar(curve, n, radius, radial), uv = [];
    for (let i = 0; i <= n; i++) for (let j = 0; j <= radial; j++) uv.push(j / radial, i / n);
    g.setAttribute("uv", new THREE.Float32BufferAttribute(uv, 2)); return g;
  };

  // gorro de dormir: azul con estrellas, ribete azul claro y pompón blanco
  const nightcap = new THREE.Group();
  {
    const stars = canvasTex(512, 512, (x, w, h) => {
      x.fillStyle = "#3F74C4"; x.fillRect(0, 0, w, h); x.fillStyle = "#F7D46A";
      for (let i = 0; i < 12; i++) star(x, (i * 211) % w, 40 + ((i * 157) % (h - 80)), 34 + (i % 3) * 5);
    }, true);
    const curve = new THREE.CatmullRomCurve3([new THREE.Vector3(0, 56, 0), new THREE.Vector3(8, 110, -4), new THREE.Vector3(48, 140, -18), new THREE.Vector3(90, 130, -44), new THREE.Vector3(106, 98, -64)]);
    const cone = mesh(tubeUV(curve, 60, (u) => 88 * Math.pow(1 - u, 1.05) + 5), felt("#ffffff", { map: stars }));
    cone.scale.z = 0.88; nightcap.add(cone);
    const ring = mesh(new THREE.TorusGeometry(97, 20, 24, 120), knit("#3F7FCF", 60, 4));
    ring.rotation.x = Math.PI / 2; ring.scale.set(1, 0.86, 1.05); ring.position.y = 58; nightcap.add(ring);
    const pom = mesh(new THREE.SphereGeometry(16, 28, 18), felt("#FBF8F3")); pom.position.copy(curve.getPointAt(1)); pom.position.z *= 0.88; nightcap.add(pom);
  }
  // gorro de bruja: cono alto que se dobla, ala ancha, cinta lila con hebilla dorada
  const witch = new THREE.Group();
  {
    const purple = felt("#4E2483");
    const curve = new THREE.CatmullRomCurve3([new THREE.Vector3(0, 54, 0), new THREE.Vector3(2, 130, -4), new THREE.Vector3(14, 186, -12), new THREE.Vector3(42, 216, -32), new THREE.Vector3(62, 204, -52)]);
    const cone = mesh(tubeUV(curve, 70, (u) => 90 * Math.pow(1 - u, 1.25) + 3), purple); cone.scale.z = 0.88; witch.add(cone);
    // ala con grosor que se afina hacia fuera y acaba en un borde enrollado hacia arriba
    const brim = mesh(lathe([[80, 47], [100, 48], [120, 50], [134, 52], [142, 55.5], [146, 61], [145, 66.5], [140, 67.5], [136, 63], [128, 60.5], [110, 60], [96, 60.5], [80, 61]], 128), purple);
    brim.scale.z = 0.86; witch.add(brim);
    const band = mesh(lathe([[88, 56.5], [93.2, 58], [90.2, 64], [87.4, 70], [84.2, 76], [81.6, 80.5], [79.2, 82]], 96), felt("#9F72D6")); band.scale.z = 0.9; witch.add(band);
    const buckle = mesh(new THREE.TorusGeometry(15, 3.6, 10, 4), mat("#F2BE45", 0.3, { metalness: 0.45, clearcoat: 0.7 })); buckle.rotation.z = Math.PI / 4; buckle.scale.set(1.15, 0.95, 1); buckle.position.set(0, 69, 0.9 * 87.5 + 3.4); buckle.rotation.x = -0.12; witch.add(buckle);
  }
  // gorro de calabaza: cúpula naranja con gajos, ala gruesa enrollada, rabito y hoja
  const pumpkin = new THREE.Group();
  {
    const orange = felt("#E8762A", { sheenColor: new THREE.Color("#ffc58f") });
    const dome = new THREE.SphereGeometry(100, 96, 32, 0, Math.PI * 2, 0, Math.PI / 2);
    const p = dome.attributes.position;
    for (let i = 0; i < p.count; i++) { const x = p.getX(i), z = p.getZ(i), y = p.getY(i), a = Math.atan2(z, x), k = 1 - 0.13 * (1 - Math.pow(Math.abs(Math.sin(a * 4)), 0.4)) * Math.min(1, y / 25 + 0.25); p.setXYZ(i, x * k, y * (0.98 - 0.05 * (1 - Math.pow(Math.abs(Math.sin(a * 4)), 0.4)) * y / 100), z * k); }
    dome.computeVertexNormals();
    const d = mesh(dome, orange); d.position.y = 40; d.scale.z = 0.88; pumpkin.add(d);
    const brimG = new THREE.TorusGeometry(98, 16, 20, 288), bp = brimG.attributes.position;
    // punto elástico: canalé que hincha el tubo a intervalos
    for (let i = 0; i < bp.count; i++) { const x = bp.getX(i), y = bp.getY(i), z = bp.getZ(i), a = Math.atan2(y, x), cx = 98 * Math.cos(a), cy = 98 * Math.sin(a), f = 1 + 0.07 * Math.pow(0.5 + 0.5 * Math.cos(a * 72), 0.6); bp.setXYZ(i, cx + (x - cx) * f, cy + (y - cy) * f, z * f); }
    brimG.computeVertexNormals();
    const brim = mesh(brimG, knit("#D9661F", 72, 4)); brim.rotation.x = Math.PI / 2; brim.scale.set(1, 0.86, 1); brim.position.y = 42; pumpkin.add(brim);
    const stem = mesh(tubeVar(new THREE.CatmullRomCurve3([new THREE.Vector3(0, 128, 0), new THREE.Vector3(1, 150, 0), new THREE.Vector3(12, 166, 2), new THREE.Vector3(26, 166, 4), new THREE.Vector3(30, 156, 4)]), 24, (u) => 10 - 5 * u, 16), mat("#6B4226", 1));
    pumpkin.add(stem);
    const leaf = mesh(new THREE.SphereGeometry(20, 28, 14), felt("#4F9A3C")); leaf.scale.set(1.5, 0.32, 0.95); leaf.position.set(30, 140, 14); leaf.rotation.set(0.3, 0.4, -0.35); pumpkin.add(leaf);
  }
  // bufanda de punto: roja con raya blanca alrededor del cuello y una punta colgando con rayas y flecos
  const scarf = new THREE.Group();
  {
    const knitTex = (stripes) => canvasTex(256, 256, (x, w, h) => {
      x.fillStyle = "#D63A3A"; x.fillRect(0, 0, w, h); x.fillStyle = "#F5EFE6";
      if (stripes) for (let i = 0; i < 4; i++) x.fillRect(0, h * (0.12 + i * 0.22), w, h * 0.09); else x.fillRect(0, h * 0.4, w, h * 0.2);
      x.strokeStyle = "rgba(0,0,0,.12)"; x.lineWidth = 2;
      for (let i = 0; i < w; i += 10) { x.beginPath(); x.moveTo(i, 0); x.lineTo(i, h); x.stroke(); }
    }, true);
    const ringT = canvasTex(256, 64, (x, w, h) => { for (let i = 0; i < 8; i++) { x.fillStyle = i % 2 ? "#F5EFE6" : "#D63A3A"; x.fillRect(i * w / 8, 0, w / 8 + 1, h); } x.strokeStyle = "rgba(0,0,0,.1)"; x.lineWidth = 2; for (let i = 0; i < h; i += 8) { x.beginPath(); x.moveTo(0, i); x.lineTo(w, i); x.stroke(); } }, true); ringT.repeat.set(3, 1);
    const ring = mesh(new THREE.TorusGeometry(54, 18, 24, 96), knit("#ffffff", 3, 1, { map: ringT, bumpMap: rep(knitBump, 48, 4) })); ring.rotation.x = Math.PI / 2; ring.scale.set(1, 0.88, 0.95); ring.position.y = -53; scarf.add(ring);
    const tailT = knitTex(true);
    const tail = mesh(new THREE.CapsuleGeometry(16, 48, 8, 24), knit("#ffffff", 3, 6, { map: tailT })); tail.scale.set(1, 1, 0.45); tail.position.set(26, -94, 52); tail.rotation.set(-0.12, 0, -0.14); scarf.add(tail);
    for (let i = 0; i < 5; i++) { const f = mesh(new THREE.CylinderGeometry(2, 2, 11, 6), felt("#D63A3A")); f.position.set(20 + i * 4.2, -132, 54); scarf.add(f); }
  }
  // vampiro: capa negra por fuera y roja por dentro, cuello alto, y pechera blanca
  const vampire = new THREE.Group();
  {
    const outer = mat("#1E1A22", 0.6, { sheen: 0.6, sheenColor: new THREE.Color("#7a6a8a"), side: THREE.FrontSide });
    const inner = mat("#B3202C", 0.45, { sheen: 0.4, sheenColor: new THREE.Color("#ff8a8a"), side: THREE.BackSide });
    const capeGeo = new THREE.CylinderGeometry(56, 100, 112, 80, 8, true, Math.PI * 0.4, Math.PI * 1.2);
    const cp = capeGeo.attributes.position;
    // pliegues de tela: ondas que nacen finas en el cuello y se abren hacia abajo, con el bajo ondulado
    for (let i = 0; i < cp.count; i++) {
      const x = cp.getX(i), y = cp.getY(i), z = cp.getZ(i), a = Math.atan2(x, z), f = (56 - y) / 112, k = 1 + 0.075 * f * Math.sin(a * 9 + 0.6);
      cp.setXYZ(i, x * k, y + (y < -40 ? Math.sin(a * 9 + 0.6) * 4 * f : 0), z * k);
    }
    capeGeo.computeVertexNormals();
    for (const m of [outer, inner]) { const c = mesh(capeGeo, m); c.position.y = -100; c.scale.z = 0.86; vampire.add(c); }
    const collarGeo = new THREE.CylinderGeometry(78, 50, 54, 48, 1, true, Math.PI * 0.62, Math.PI * 0.76);
    for (const m of [outer, inner]) { const c = mesh(collarGeo, m); c.position.y = -26; c.position.z = -6; c.rotation.x = 0.18; c.scale.z = 0.86; vampire.add(c); }
    const shirt = mesh(new THREE.ConeGeometry(14, 22, 3), mat("#F4F1EE", 0.8)); shirt.rotation.z = Math.PI; shirt.scale.z = 0.3; shirt.position.set(0, -62, 44); vampire.add(shirt);
  }
  // cascos: diadema crema con almohadilla azul y dos auriculares a los lados
  const headphones = new THREE.Group();
  {
    const cream = mat("#EDE6DA", 0.62, { specularIntensity: 0.25 }), blue = fabric("#5F8FD3", { bumpMap: rep(feltBump, 4, 2), bumpScale: 1 });
    const band = mesh(new THREE.TorusGeometry(114, 9, 16, 80, Math.PI), cream); band.position.y = 4; headphones.add(band);
    const pad = mesh(new THREE.TorusGeometry(114, 11.5, 16, 48, Math.PI * 0.36), blue); pad.position.y = 4; pad.rotation.z = Math.PI * 0.33; headphones.add(pad);
    for (const s of [-1, 1]) {
      // concha abombada (torno) con la cara plana hacia la cabeza
      const cup = mesh(lathe([[0, -11], [25, -11], [29.5, -8.5], [31.5, -2], [30.5, 5], [26.5, 10], [18, 13.5], [0, 14.5]], 56), cream);
      cup.rotation.z = -s * Math.PI / 2; cup.position.set(s * 106, -16, 0); headphones.add(cup);
      const plate = mesh(new THREE.SphereGeometry(25, 40, 20), blue); plate.scale.set(0.2, 1, 1); plate.position.set(s * 123.5, -16, 0); cup.scale.set(1.18, 1.1, 1.18); headphones.add(plate);
      const cush = mesh(new THREE.TorusGeometry(22, 8.5, 16, 48), blue); cush.rotation.y = Math.PI / 2; cush.scale.z = 1.25; cush.position.set(s * 94, -16, 0); headphones.add(cush);
      const yoke = mesh(new THREE.TorusGeometry(33, 3.2, 10, 40, Math.PI), cream); yoke.rotation.y = Math.PI / 2; yoke.position.set(s * 106, -16, 0); headphones.add(yoke);
    }
  }
  // paraguas rosa: cúpula con varillas, palo y mango en J
  const umbrella = new THREE.Group();
  {
    const pink = mat("#F08DAA", 0.65, { sheen: 0.5, sheenColor: new THREE.Color("#ffd1de"), side: THREE.DoubleSide });
    const can = new THREE.SphereGeometry(96, 64, 16, 0, Math.PI * 2, 0, Math.PI * 0.42);
    const cp = can.attributes.position;
    for (let i = 0; i < cp.count; i++) { const x = cp.getX(i), z = cp.getZ(i), y = cp.getY(i), a = Math.atan2(z, x), r = Math.hypot(x, z) / 96, k = 1 - 0.06 * r * r * Math.abs(Math.sin(a * 4)); cp.setXYZ(i, x * k, y * 0.72 - r * r * 8 * Math.abs(Math.sin(a * 4)), z * k); }
    can.computeVertexNormals();
    const c = mesh(can, pink); c.position.y = 96; umbrella.add(c);
    const grey = mat("#9AA0A8", 0.35, { metalness: 0.6 });
    // varillas por encima de las costuras y contera en cada punta
    const ribM = mat("#E7799A", 0.5);
    for (let k = 0; k < 8; k++) {
      const a = k * Math.PI / 4, pts = [];
      for (let j = 0; j <= 12; j++) { const ph = 0.42 * Math.PI * j / 12, r = 97.5 * Math.sin(ph); pts.push(new THREE.Vector3(r * Math.cos(a), 96 + 97.5 * Math.cos(ph) * 0.72, r * Math.sin(a))); }
      umbrella.add(mesh(new THREE.TubeGeometry(new THREE.CatmullRomCurve3(pts), 24, 1.6, 6), ribM));
      const tipK = mesh(new THREE.SphereGeometry(3.2, 12, 8), grey); tipK.position.copy(pts[12]); umbrella.add(tipK);
    }
    const pole = mesh(new THREE.CylinderGeometry(2.4, 2.4, 190, 10), grey); pole.position.y = 75; umbrella.add(pole);
    const hook = mesh(new THREE.TorusGeometry(9, 3.5, 10, 24, Math.PI), mat("#F07A9C", 0.5)); hook.position.set(-9, -20, 0); hook.rotation.z = Math.PI; umbrella.add(hook);
    const tip = mesh(new THREE.SphereGeometry(4, 12, 8), grey); tip.position.y = 172; umbrella.add(tip);
    // la cúpula va más alta que en el dibujo plano: en 3D tiene que pasar por encima de la cabeza y de los gorros, no atravesarlos
    for (const o of umbrella.children) if (o !== pole && o !== hook) o.position.y += 46;
    pole.scale.y = (190 + 46) / 190; pole.position.y = 75 + 23;
  }
  // taza humeante
  const mug = new THREE.Group();
  {
    const cream = mat("#F3ECE2", 0.35, { clearcoat: 0.4 });
    // cerámica con grosor: base redondeada, pared, borde boleado y hueco interior
    const body = mesh(lathe([[0, -20], [14.5, -20], [16.8, -19], [17.6, -16.5], [19.2, 16], [19.4, 18.8], [18.4, 20.4], [17, 20], [16.4, 17.5], [15, -14.5], [12, -16], [0, -16]], 56), cream); mug.add(body);
    const coffee = mesh(new THREE.CircleGeometry(16.1, 40), mat("#4A2E22", 0.15, { clearcoat: 1 })); coffee.rotation.x = -Math.PI / 2; coffee.position.y = 13; mug.add(coffee);
    const handle = mesh(tubeVar(new THREE.CatmullRomCurve3([new THREE.Vector3(18.2, 11, 0), new THREE.Vector3(28, 12, 0), new THREE.Vector3(31, 2, 0), new THREE.Vector3(27, -8, 0), new THREE.Vector3(17.8, -10, 0)]), 28, (u) => 4.4 - 0.8 * Math.sin(Math.PI * u), 14), cream);
    handle.scale.z = 0.8; mug.add(handle);
  }
  // pincel: mango de madera, virola plateada y punta pintada
  const brush = new THREE.Group();
  {
    const h = mesh(new THREE.CylinderGeometry(3.2, 4.2, 62, 12), mat("#C98B4E", 0.6)); h.position.y = -10; brush.add(h);
    const f = mesh(new THREE.CylinderGeometry(4.4, 4.4, 12, 12), mat("#B9BEC6", 0.3, { metalness: 0.8 })); f.position.y = 27; brush.add(f);
    const tip = mesh(new THREE.ConeGeometry(5, 18, 14), mat("#3FB0C6", 0.5)); tip.position.y = 42; brush.add(tip);
  }
  // palomitas: cubo de rayas rojas y blancas con palomitas
  const popcorn = new THREE.Group();
  {
    const stripes = canvasTex(256, 64, (x, w, h) => { for (let i = 0; i < 16; i++) { x.fillStyle = i % 2 ? "#F6F1EA" : "#D8303A"; x.fillRect(i * w / 16, 0, w / 16, h); } });
    const tub = mesh(lathe([[0, -26], [20, -26], [22.4, -24.6], [29.6, 23], [31.6, 25.4], [31, 27.8], [29, 27.4], [27.8, 24], [20.6, -22], [0, -22]], 64), mat("#ffffff", 0.6, { map: stripes })); popcorn.add(tub);
    const kern = mat("#F7E7B8", 0.9, { sheen: 0.6, sheenColor: new THREE.Color("#fff6d8") });
    for (let i = 0; i < 40; i++) { const a = i * 2.4, r = (i * 7) % 27; const k = mesh(new THREE.IcosahedronGeometry(7.5 + (i % 3), 1), kern); k.position.set(r * Math.cos(a), 27 + (1 - r / 27) * 16 + ((i * 5) % 7), r * Math.sin(a) * 0.9); k.rotation.set(i, i * 2, 0); popcorn.add(k); }
  }
  // libro abierto: tapas azules y páginas crema
  const book = new THREE.Group();
  {
    const cover = mat("#3F6FC0", 0.6), paper = mat("#F7F1E4", 0.9);
    for (const s of [-1, 1]) {
      const side = new THREE.Group(); side.rotation.z = -s * 0.18; side.position.x = s * 1; book.add(side);
      const c = mesh(roundBox(46, 3.4, 48, 1.4), cover); c.position.set(s * 22, 0, 0); side.add(c);
      // bloque de páginas que se curva hacia el lomo, como un libro abierto de verdad
      const pgG = new THREE.BoxGeometry(42, 7, 43, 24, 2, 2), pp = pgG.attributes.position;
      for (let i = 0; i < pp.count; i++) { const x = pp.getX(i), y = pp.getY(i), u = (x * s + 21) / 42; pp.setY(i, (y + 3.5) * (0.35 + 0.65 * Math.sin(Math.min(1, u * 1.6) * Math.PI / 2)) - 3.5 + 6 * Math.sin(u * Math.PI) * (y > 0 ? 1 : 0.4)); }
      pgG.computeVertexNormals();
      const pg = mesh(pgG, paper); pg.position.set(s * 21, 5, 0); side.add(pg);
    }
    const spine = mesh(new THREE.CylinderGeometry(3.2, 3.2, 48, 16), cover); spine.rotation.x = Math.PI / 2; spine.position.y = -0.6; book.add(spine);
    book.rotation.x = 1.15; book.scale.setScalar(0.88);
  }
  // cámara de fotos: cuerpo naranja y plata, objetivo grande
  const camera3d = new THREE.Group();
  {
    const tan = mat("#C8743A", 0.7), silver = mat("#D9DCE0", 0.3, { metalness: 0.7 });
    camera3d.add(mesh(roundBox(70, 28, 26, 4, 6), tan));
    const top = mesh(roundBox(70, 13, 27, 3.5, 5), silver); top.position.y = 17; camera3d.add(top);
    const hump = mesh(roundBox(24, 12, 22, 3.5), silver); hump.position.set(4, 26, -1); camera3d.add(hump);
    const lens = mesh(lathe([[0, -7], [16, -7], [17, -5], [16.5, 4], [15.5, 7], [12.5, 7.4], [11.5, 5.5], [0, 5.5]], 48), silver); lens.rotation.x = Math.PI / 2; lens.position.set(4, 2, 18); camera3d.add(lens);
    const ringL = mesh(new THREE.TorusGeometry(12.6, 1.6, 10, 40), mat("#2B2B30", 0.4)); ringL.position.set(4, 2, 25.4); camera3d.add(ringL);
    const glass = mesh(new THREE.CircleGeometry(10, 32), mat("#1F2A44", 0.05, { clearcoat: 1, metalness: 0.3 })); glass.position.set(4, 2, 23.7); camera3d.add(glass);
    const btn = mesh(new THREE.CylinderGeometry(5, 5, 5, 16), silver); btn.position.set(22, 24, 0); camera3d.add(btn);
  }

  // ---------- fase 3: fantasma, capa de héroe, caja y piedra-papel-tijera ----------
  // fantasma: sábana que cae sobre la cabeza, se ciñe debajo y se abre en un bajo de picos que flota;
  // algo translúcida y con un brillo frío, flotando arriba y abajo
  const ghost = new THREE.Group(), ghostBody = new THREE.Group(); ghost.add(ghostBody);
  const ghostProf = (() => {
    const cub = (p0, p1, p2, p3, n) => Array.from({ length: n + 1 }, (_, i) => { const t = i / n, u = 1 - t; return [0, 1].map((k) => u * u * u * p0[k] + 3 * u * u * t * p1[k] + 3 * u * t * t * p2[k] + t * t * t * p3[k]); });
    const top = cub([0, -122], [60, -122], [116, -92], [116, 6], 44);
    const neck = cub([116, 6], [116, 40], [100, 52], [101, 78], 20).slice(1);
    const skirt = cub([101, 78], [102, 120], [118, 150], [132, 172], 28).slice(1);
    return [...top, ...neck, ...skirt].reverse().map(([r, y]) => [r, -y]);   // de abajo arriba (normales hacia fuera)
  })();
  const sheetR = (ySvg) => { for (let i = 1; i < ghostProf.length; i++) { const [r0, y0] = ghostProf[i - 1], [r1, y1] = ghostProf[i]; if ((-ySvg - y0) * (-ySvg - y1) <= 0 && y0 !== y1) return r0 + (r1 - r0) * (-ySvg - y0) / (y1 - y0); } return 110; };
  const ghostGeo = lathe(ghostProf, 160);
  const ghostRest = Float32Array.from(ghostGeo.attributes.position.array);
  {
    const sheet = mesh(ghostGeo, fabric("#F8FAFF", { bumpMap: rep(feltBump, 10, 5), bumpScale: 0.35, sheen: 1, sheenColor: new THREE.Color("#ffffff"), sheenRoughness: 0.45,
      emissive: new THREE.Color("#dde7ff"), emissiveIntensity: 0.22, transparent: true, opacity: 0.95, side: THREE.DoubleSide }));
    sheet.scale.z = 0.88; sheet.renderOrder = 3; ghostBody.add(sheet);
  }
  // ojos y boquita: agujeros oscuros y mates, como recortados en la tela
  const holeM = mat("#120C10", 0.9, { specularIntensity: 0.1 });
  const ghostEyes = [0, 1].map(() => { const e = mesh(new THREE.SphereGeometry(1, 24, 16), holeM); e.renderOrder = 4; ghostBody.add(e); return e; });
  const ghostMouth = mesh(new THREE.SphereGeometry(1, 24, 16), holeM); ghostMouth.renderOrder = 4; ghostBody.add(ghostMouth);
  const ghostEyeNodes = [...document.querySelectorAll("#ghostEyes ellipse")];
  let ghostT = 0;
  const onSheet = (o, xs, ys, rx, ry) => {
    const R = sheetR(ys) + 0.5, th = yawH + Math.asin(Math.max(-0.9, Math.min(0.9, xs / R)));
    o.position.set(R * Math.sin(th), -ys, 0.88 * R * Math.cos(th)); o.rotation.set(0, th, 0); o.scale.set(rx, ry, 4);
  };
  const ghostUpdate = (dt) => {
    ghostT += dt;
    const t = ghostT, rig = window.EKO_RIG || {}, drift = (rig.walking || rig.fly) ? Math.max(-1, Math.min(1, rig.t || 0)) : 0;
    const sw = Math.sin(t * 1.7) * 7 - drift * 22, p = ghostGeo.attributes.position;
    for (let i = 0; i < p.count; i++) {
      const x = ghostRest[i * 3], y = ghostRest[i * 3 + 1], z = ghostRest[i * 3 + 2], a = Math.atan2(z, x);
      const k = Math.max(0, Math.min(1, (-10 - y) / 162));               // 0 en la cabeza, 1 en el bajo
      const hem = Math.max(0, Math.min(1, (-120 - y) / 52)), h2 = hem * hem;
      // pliegues que nacen bajo la cabeza y se abren hacia abajo, moviéndose despacio
      const fold = 1 + 0.085 * Math.pow(k, 1.4) * Math.sin(a * 8 + 0.7 * Math.sin(t * 1.3 + a * 3)) + h2 * 0.05 * Math.sin(t * 2.1 + a * 3);
      // bajo en picos que ondean
      const tips = Math.pow(Math.abs(Math.sin(a * 5 + t * 0.9)), 2.2) * 18 + Math.sin(t * 3.2 + a * 7) * 4;
      p.setXYZ(i, x * fold + sw * k * k, y - h2 * tips, z * fold);
    }
    p.needsUpdate = true; ghostGeo.computeVertexNormals();
    ghostBody.position.y = 7 + Math.sin(t * 2.2) * 5;               // flota
    ghostBody.rotation.z = Math.sin(t * 1.1) * 0.025;
    // ojos: siguen la mirada y el parpadeo del dibujo; boquita en «o» debajo
    let mx = 0;
    ghostEyeNodes.forEach((n, i) => {
      const cx = +n.getAttribute("cx") || 0, cy = +n.getAttribute("cy") || 16, rx = +n.getAttribute("rx") || 11, ry = +n.getAttribute("ry") || 15;
      mx += cx / 2; onSheet(ghostEyes[i], cx, cy, rx * 1.3, Math.max(1.5, ry * 1.35));
    });
    onSheet(ghostMouth, mx, 56, 8 + Math.sin(t * 2.2) * 0.8, 10 + Math.sin(t * 2.2) * 1.5);
  };

  // capa de héroe: la tela sigue la física de la app (CAPE.pts) pero cuelga por detrás del cuerpo de verdad
  const heroCape = new THREE.Group();
  const CU = 17, CV = 25, capeGeo3 = new THREE.BufferGeometry();
  {
    capeGeo3.setAttribute("position", new THREE.Float32BufferAttribute(new Float32Array(CU * CV * 3), 3));
    const uv = [], idx = [];
    for (let j = 0; j < CV; j++) for (let i = 0; i < CU; i++) uv.push(i / (CU - 1), 1 - j / (CV - 1));
    for (let j = 0; j < CV - 1; j++) for (let i = 0; i < CU - 1; i++) { const a = j * CU + i, b = a + 1, c = a + CU, d = c + 1; idx.push(a, b, c, b, d, c); }
    capeGeo3.setAttribute("uv", new THREE.Float32BufferAttribute(uv, 2)); capeGeo3.setIndex(idx);
    const out = mesh(capeGeo3, fabric("#C2303C", { bumpMap: rep(feltBump, 3, 4), bumpScale: 0.8, side: THREE.FrontSide }));
    const inn = mesh(capeGeo3, fabric("#8E1A27", { bumpMap: rep(feltBump, 3, 4), bumpScale: 0.8, side: THREE.BackSide }));
    out.frustumCulled = inn.frustumCulled = false;
    heroCape.add(out, inn);
  }
  const capeNode = document.getElementById("cape");
  const cv3 = new THREE.Vector3(), cv4 = new THREE.Vector3();
  const capeCtl = Array.from({ length: 5 }, () => Array.from({ length: 7 }, () => new THREE.Vector3()));
  const capeUpdate = () => {
    const C = window.EKO_RIG && window.EKO_RIG.cape;
    if (!C || !C.pts) return;
    const rel = relCTM(petNode, capeNode), gr = C.grow, e = 1 - Math.pow(1 - gr, 3), gx = 0.35 + 0.65 * e, gy = Math.max(0.02, e);
    const n = C.cols.length, seg = C.seg;
    for (let c = 0; c < n; c++) for (let i = 0; i <= seg; i++) {
      const x0 = C.cols[c], ay = 52 - Math.pow(x0 / 40, 2) * 5;
      const rx = x0 * (1 + i * C.flare), ry = ay + i * C.len * 0.97, p = C.pts[c][i];
      // desvío que ha calculado la física (viento, vuelo) respecto a la tela en reposo, en el plano de la pantalla
      cv3.set(p.x * gx, -(50 + (p.y - 50) * gy), 0).applyMatrix4(rel);
      cv4.set(rx * gx, -(50 + (ry - 50) * gy), 0).applyMatrix4(rel);
      const dx = cv3.x - cv4.x, dy = cv3.y - cv4.y;
      // reposo: por detrás de la espalda, girando con el cuerpo
      const zb = -(Math.sqrt(Math.max(0, 60 * 60 - x0 * x0)) * 0.92 + 5 + i * 3.2);
      capeCtl[c][i].set(rx * gx, -(50 + (ry - 50) * gy), zb).applyMatrix4(local.body).add(cv3.set(dx, dy, 0));
    }
    // superficie suave: Catmull-Rom por columnas y luego por filas
    const cols = capeCtl.map((col) => new THREE.CatmullRomCurve3(col, false, "centripetal"));
    const pos = capeGeo3.attributes.position, rowPts = Array.from({ length: n }, () => new THREE.Vector3());
    for (let j = 0; j < CV; j++) {
      for (let c = 0; c < n; c++) cols[c].getPoint(j / (CV - 1), rowPts[c]);
      const row = new THREE.CatmullRomCurve3(rowPts, false, "centripetal");
      for (let i = 0; i < CU; i++) { row.getPoint(i / (CU - 1), cv3); pos.setXYZ(j * CU + i, cv3.x, cv3.y, cv3.z); }
    }
    pos.needsUpdate = true; capeGeo3.computeVertexNormals();
  };
  // broche de la capa: tira roja al cuello y botón dorado delante
  const capeClasp = new THREE.Group();
  {
    const band = mesh(new THREE.TorusGeometry(53, 5, 12, 64, Math.PI), fabric("#B82835", { bumpMap: rep(feltBump, 6, 1), bumpScale: 0.8 }));
    band.rotation.x = Math.PI / 2 + 0.24; band.scale.set(1, 0.92, 1); band.position.y = -60; capeClasp.add(band);
    const btn = mesh(new THREE.SphereGeometry(7, 24, 16), mat("#F5C445", 0.3, { metalness: 0.45, clearcoat: 0.7 })); btn.scale.z = 0.6; btn.position.set(0, -72, 52); capeClasp.add(btn);
  }

  // caja de cartón con cinta en cruz
  const box3d = new THREE.Group();
  {
    const card = mat("#C98A50", 0.9, { specularIntensity: 0.15, bumpMap: rep(feltBump, 2, 2), bumpScale: 0.6 });
    box3d.add(mesh(roundBox(50, 48, 46, 4.5), card));
    const tape = mat("#EADBB4", 0.55, { specularIntensity: 0.35 });
    const t1 = mesh(roundBox(52.4, 50.4, 11, 1.2), tape); box3d.add(t1);
    const t2 = mesh(roundBox(11, 50.4, 48.4, 1.2), tape); box3d.add(t2);
    const lid = mesh(new THREE.BoxGeometry(46, 0.6, 1.2), mat("#9C6635", 0.9)); lid.position.set(0, 24.2, 0); box3d.add(lid);
  }
  const heldBoxNode = document.getElementById("heldBox");

  // piedra, papel o tijera en la mano
  const rpsRock = new THREE.Group();
  {
    const g = new THREE.IcosahedronGeometry(1, 5), p = g.attributes.position;
    for (let i = 0; i < p.count; i++) { const x = p.getX(i), y = p.getY(i), z = p.getZ(i), k = 1 + 0.06 * Math.sin(x * 3.1 + y * 2.3) + 0.04 * Math.sin(z * 4.7 - x * 2); p.setXYZ(i, x * 24 * k, y * 18 * k, z * 17 * k); }
    g.computeVertexNormals();
    const speck = canvasTex(256, 128, (x, w, h) => { x.fillStyle = "#6F7074"; x.fillRect(0, 0, w, h); for (let i = 0; i < 70; i++) { x.fillStyle = `rgba(225,222,215,${0.5 + (i % 3) * 0.15})`; x.beginPath(); x.ellipse((i * 97) % w, (i * 53) % h, 2 + (i % 4), 1.6 + (i % 3), i, 0, Math.PI * 2); x.fill(); } }, true);
    const r = mesh(g, mat("#ffffff", 0.85, { map: speck, specularIntensity: 0.2, bumpMap: rep(feltBump, 3, 2), bumpScale: 0.8 })); r.rotation.z = -0.25; rpsRock.add(r);
  }
  const rpsPaper = new THREE.Group();
  {
    const g = new THREE.PlaneGeometry(40, 48, 20, 24), p = g.attributes.position;
    for (let i = 0; i < p.count; i++) { const x = p.getX(i), y = p.getY(i), cu = Math.max(0, (x + y - 30) / 14); p.setZ(i, 2.5 * Math.sin(y / 48 * Math.PI * 1.2) + cu * cu * 6 - 2 * Math.cos(x / 40 * Math.PI)); }
    g.computeVertexNormals();
    const s = mesh(g, fabric("#F2E3C4", { side: THREE.DoubleSide, bumpMap: rep(feltBump, 2, 2), bumpScale: 0.4, sheen: 0.3 })); s.rotation.z = 0.12; rpsPaper.add(s);
  }
  const rpsScissors = new THREE.Group();
  {
    const orange = mat("#E8673A", 0.45, { clearcoat: 0.4 }), steel = mat("#B9BEC6", 0.25, { metalness: 0.8 });
    for (const s of [-1, 1]) {
      const h = mesh(new THREE.TorusGeometry(8.5, 3.4, 12, 32), orange); h.scale.set(1.15, 0.85, 1); h.position.set(s * 10, -14, s * 0.5); h.rotation.z = s * 0.5; rpsScissors.add(h);
      const bl = mesh(new THREE.ConeGeometry(4.6, 36, 4), steel); bl.scale.set(1, 1, 0.3); bl.rotation.z = s * 0.42; bl.position.set(-s * 7, 15, s * 0.8); rpsScissors.add(bl);
    }
    const pin = mesh(new THREE.CylinderGeometry(3, 3, 5, 16), steel); pin.rotation.x = Math.PI / 2; pin.position.y = -1; rpsScissors.add(pin);
  }
  const rps3d = new THREE.Group(); rps3d.add(rpsRock, rpsPaper, rpsScissors); for (const o of rps3d.children) o.scale.setScalar(1.3);
  const rpsNode = document.getElementById("rpsHeldImage");
  const rpsUpdate = () => {
    const h = (rpsNode && rpsNode.getAttribute("href")) || "";
    rpsRock.visible = h.includes("rock"); rpsPaper.visible = h.includes("paper"); rpsScissors.visible = h.includes("scissors");
  };
  const shownStyle = (node) => node && getComputedStyle(node).display !== "none";
  const fixed = (x, y, z, rz = 0, rx = 0) => new THREE.Matrix4().makeTranslation(x, y, z)
    .multiply(new THREE.Matrix4().makeRotationZ(rz * D)).multiply(new THREE.Matrix4().makeRotationX(rx * D));
  const accFaceNode = document.getElementById("accFace");
  const accs = [
    // gorro y corona: inclinados como en el dibujo y un poco hacia atrás, sobre la cabeza 3D
    { obj: hat, part: "head", node: $('[data-acc="party"]'), on: (n) => n.style.display === "inline", rel: () => fixed(16, 94, -6, -9, -8), hatY: 98, hatX: -0.16, hatK: 0.45 },
    { obj: santa, part: "head", node: $('#hat [data-acc="santa"]'), on: (n) => n.style.display === "inline", rel: () => fixed(0, 0, 0), hatY: 48 },
    { obj: elf, part: "head", node: $('#hat [data-acc="elf"]'), on: (n) => n.style.display === "inline", rel: () => fixed(0, 0, 0), hatY: 48 },
    { obj: antlers, part: "head", node: $('#hat [data-acc="reindeer"]'), on: (n) => n.style.display === "inline", rel: () => fixed(0, 0, 0) },
    { obj: crown, part: "head", node: $('[data-acc="crown"]'), on: (n) => n.style.display === "inline", rel: () => fixed(3, 74, 0, -6), hatY: 76, hatX: -0.1 },
    // gafas: con la cara (siguen un poco la mirada, como en el dibujo)
    { obj: glasses, part: "head", node: document.getElementById("readGlasses"), on: (n) => stage.classList.contains("has-readglasses") || shownStyle(n), rel: () => relCTM(headNode, accFaceNode) },
    { obj: bowtie, part: "body", node: $('[data-prop="bowtie"]'), on: (n) => shownStyle(n), rel: () => fixed(0, -57, 46) },
    { obj: nightcap, part: "head", node: $('[data-prop="nightcap"]'), on: (n) => shownStyle(n), rel: () => fixed(0, 0, 0), hatY: 48 },
    { obj: witch, part: "head", node: $('#hat [data-acc="witch"]'), on: (n) => n.style.display === "inline", rel: () => fixed(0, 0, 4, 0, 9), hatY: 54 },
    { obj: pumpkin, part: "head", node: $('#hat [data-acc="pumpkin"]'), on: (n) => n.style.display === "inline", rel: () => fixed(0, 0, 0), hatY: 30 },
    { obj: headphones, part: "head", node: $('#propHead [data-prop="headphones"]'), on: (n) => shownStyle(n), rel: () => fixed(0, 0, 0) },
    { obj: scarf, part: "body", node: $('#accBody [data-acc="scarf"]'), on: (n) => n.style.display === "inline", rel: () => fixed(0, 0, 0), scarf: true },
    { obj: vampire, part: "body", node: $('#accBack [data-acc="vampire"]'), on: (n) => n.style.display === "inline", rel: () => fixed(0, 0, 0) },
    // en la mano derecha: van con la mano del brazo 3D, siempre derechos
    { obj: mug, node: $('[data-prop="mug"]'), on: (n) => shownStyle(n), place: () => handAt().multiply(T(-12, 14, 16)) },
    { obj: brush, node: $('[data-prop="brush"]'), on: (n) => shownStyle(n), place: () => handAt().multiply(tmp.makeRotationZ(25 * D)).multiply(T(0, 12, 12)) },
    // con las dos manos, delante de la barriga
    { obj: popcorn, node: $('[data-prop="popcorn"]'), on: (n) => shownStyle(n), place: () => frontAt(n => n, $('[data-prop="popcorn"]'), 0, -104, 62) },
    { obj: book, node: $('[data-prop="book"]'), on: (n) => shownStyle(n), place: () => frontAt(n => n, $('[data-prop="book"]'), 0, -100, 58) },
    { obj: camera3d, node: $('[data-prop="camera"]'), on: (n) => shownStyle(n), place: () => cameraAt($('[data-prop="camera"]')) },
    { obj: umbrella, node: $('[data-prop="umbrella"]'), on: (n) => shownStyle(n), place: () => yawBM.clone().multiply(T(0, 0, -24)).multiply(relCTM(petNode, $('[data-prop="umbrella"]'))) },
    // fase 3
    { obj: ghost, node: $('[data-acc="ghost"]'), on: (n) => n.style.display === "inline", place: () => relCTM(petNode, $('#accFront')), update: (dt) => ghostUpdate(dt), ghost: true },
    { obj: heroCape, node: capeNode, on: (n) => n.style.display === "inline" && !!(window.EKO_RIG && window.EKO_RIG.cape && window.EKO_RIG.cape.pts), place: () => new THREE.Matrix4(), update: capeUpdate, noPop: true },
    { obj: capeClasp, part: "body", node: $('#accBody [data-fly="cape"]'), on: (n) => shownStyle(n), rel: () => fixed(0, 0, 0) },
    { obj: box3d, node: heldBoxNode, on: (n) => n.style.display === "inline", place: () => { const r = relCTM(petNode, heldBoxNode), y = r.elements[13], x = r.elements[12]; const zf = Math.max(0, Math.min(1, (-y - 20) / 60)) * Math.max(0, 1 - Math.abs(x) / 110); return r.multiply(yawBM).multiply(T(1, 3, 60 * zf)); } },
    { obj: rps3d, node: rpsNode, on: (n) => n.style.display === "inline", place: () => handAt().multiply(T(-6, 22, 74)), update: rpsUpdate },
  ].filter((a) => a.node);
  for (const a of accs) { a.g = newPart(a.obj); a.t = 0; }
  // transformación de un elemento del SVG relativa a otro, pasada a y hacia arriba
  function relCTM(from, to) {
    const a = from.getCTM(), b = to.getCTM();
    if (!a || !b) return new THREE.Matrix4();
    const m = a.inverse().multiply(b);
    return new THREE.Matrix4().set(m.a, -m.c, 0, m.e, -m.b, m.d, 0, -m.f, 0, 0, 1, 0, 0, 0, 0, 1);
  }

  // sitios de los objetos que sostiene, en coordenadas de #pet
  const hv = new THREE.Vector3();
  function handAt() {
    hv.set(65, -118, 0).applyMatrix4(local.armR);
    return T(hv.x, hv.y, hv.z).multiply(yawBM);
  }
  function frontAt(_, node, x, y, z) {
    return relCTM(petNode, node).multiply(yawBM).multiply(T(x, y, z));
  }
  function cameraAt(node) {
    const r = relCTM(petNode, node), ty = r.elements[13];
    const cu = Math.max(0, Math.min(1, 1 + (ty - relCTM(petNode, node.parentNode).elements[13]) / 82));   // 0 en el pecho, 1 delante de la cara
    return yawBM.clone().multiply(T(0, 0, 52 + 46 * cu)).multiply(r).multiply(T(14, -14.5, 0));
  }
  // ---------- capa de detrás (#accBack: capas, paraguas…) debajo del lienzo ----------
  const NS = "http://www.w3.org/2000/svg";
  const accBack = document.getElementById("accBack");
  let backSvg = null, backG = null, wrap = null;
  if (accBack) {
    wrap = document.createElementNS(NS, "g"); wrap.id = "accBackWrap";
    accBack.parentNode.insertBefore(wrap, accBack); wrap.appendChild(accBack);
    backSvg = document.createElementNS(NS, "svg"); backSvg.id = "mochiBack"; backSvg.setAttribute("aria-hidden", "true");
    backG = document.createElementNS(NS, "g");
    const use = document.createElementNS(NS, "use"); use.setAttribute("href", "#accBack");
    backG.appendChild(use); backSvg.appendChild(backG);
    pod.insertBefore(backSvg, svg);
  }
  pod.insertBefore(canvas, svg);
  Object.assign(canvas.style, { position: "absolute", pointerEvents: "none" });

  const backHidden = [...document.querySelectorAll('#accBack [data-acc="vampire"], #accBack [data-prop="umbrella"], #accBack #cape')];
  const api = { on: false };
  const setOn = (v) => {
    api.on = v;
    document.body.classList.toggle("eko3d", v);
    canvas.style.display = v ? "" : "none";
    if (backSvg) backSvg.style.display = v ? "" : "none";
    for (const n of backHidden) n.style.visibility = v ? "hidden" : "";
    faceDirty = true;
  };

  // ---------- pose 3D a partir de EKO_RIG ----------
  const T = (x, y, z = 0) => new THREE.Matrix4().makeTranslation(x, y, z);
  const tmp = new THREE.Matrix4(), yawM = new THREE.Matrix4(), v3 = new THREE.Vector3();
  const clamp = (v, a, b) => Math.max(a, Math.min(b, v));
  // gira en el plano de la pantalla (como el dibujo) alrededor de un punto que ya ha girado con el cuerpo
  const pivotRot = (out, px, py, deg, yaw) => {
    v3.set(px, py, 0).applyMatrix4(yaw);
    return out.multiply(T(v3.x, v3.y, v3.z)).multiply(tmp.makeRotationZ(-deg * D)).multiply(T(-v3.x, -v3.y, -v3.z));
  };
  let yawB = 0, yawH = 0, walkK = 0, leanS = 0;
  const yawBM = new THREE.Matrix4();
  function pose(rig, dt) {
    // giro de verdad: hacia donde anda se pone de perfil (casi 90°), al mirarte vuelve de frente
    const goalB = clamp(rig.t, -1, 1) * 82 * D, goalH = clamp(rig.th, -1, 1) * 85 * D;
    const k = Math.min(1, dt * 14);
    yawB += (goalB - yawB) * k; yawH += (goalH - yawH) * k;
    const yB = new THREE.Matrix4().makeRotationY(yawB);
    yawBM.copy(yB);
    const yH = new THREE.Matrix4().makeRotationY(yawH);
    const sd = rig.sitDrop || 0;
    local.body.copy(T(0, -sd)).multiply(yB);
    local.head.copy(T(rig.lag || 0, -sd - (rig.headDrop || 0)));
    // al andar, la cabeza va derecha y mirando al frente: compensa la inclinación del cuerpo y sube un poco la barbilla
    walkK += ((rig.walking ? 1 : 0) - walkK) * Math.min(1, dt * 6);
    const lean = rig.walking ? (rig.lean || 0) : 0;
    leanS += (lean - leanS) * Math.min(1, dt * 10);
    pivotRot(local.head, 0, -40, (rig.tilt || 0) - leanS * 0.9, yawM.identity()).multiply(yH);
    local.head.multiply(T(0, -40)).multiply(tmp.makeRotationX(-10 * D * walkK * Math.abs(clamp(rig.t, -1, 1)))).multiply(T(0, 40));
    local.armL.copy(T(0, -sd)); pivotRot(local.armL, -50, -58, rig.aL || 0, yB).multiply(yB);
    local.armR.copy(T(0, -sd)); pivotRot(local.armR, 50, -58, rig.aR || 0, yB).multiply(yB);
    const legs = T(0, -176).multiply(new THREE.Matrix4().makeScale(1, 1 - 0.5 * (rig.sit || 0), 1)).multiply(T(0, 176));
    const sp = rig.spread || 0;
    local.legL.copy(legs).multiply(T(-sp, -(rig.lL || 0))); pivotRot(local.legL, -21, -122, rig.rL || 0, yB).multiply(yB);
    local.legR.copy(legs).multiply(T(sp, -(rig.lR || 0))); pivotRot(local.legR, 21, -122, rig.rR || 0, yB).multiply(yB);
  }

  const size = new THREE.Vector2();
  const center = new THREE.Vector3();
  const petW = new THREE.Matrix4(), w = new THREE.Matrix4();
  const petNode = document.getElementById("pet");
  const ctmToWorld = (m, ox, oy, out) => {
    const det = m.a * m.d - m.b * m.c;
    out.set(m.a, -m.c, 0, m.e + ox, -m.b, m.d, 0, -(m.f + oy), 0, 0, Math.sqrt(Math.abs(det)), 0, 0, 0, 0, 1);
    return Math.abs(det) > 1e-9;
  };
  const setG = (g, m) => { g.matrix.copy(m); g.matrixWorldNeedsUpdate = true; g.visible = true; };
  let lastT = performance.now();
  function draw() {
    const clip = svg.style.clipPath || "";
    let inset = null;
    if (clip && clip !== "none") {
      inset = clip.match(/^inset\(\s*(-?[\d.]+)px\s+(-?[\d.]+)px\s+(-?[\d.]+)px\s+(-?[\d.]+)px\s*\)$/);
      if (!inset) { if (api.on) setOn(false); return; }   // recorte raro: Eko plano un momento
    }
    const want = wanted();
    if (want !== api.on) setOn(want);
    if (!api.on) return;
    const now = performance.now(), dt = Math.min(0.1, (now - lastT) / 1000); lastT = now;

    // el lienzo cubre el escenario entero (saltos, giros, inclinaciones)
    const cw = stage.clientWidth, ch = stage.clientHeight;
    canvas.style.left = -pod.offsetLeft + "px"; canvas.style.top = -pod.offsetTop + "px";
    canvas.style.width = cw + "px"; canvas.style.height = ch + "px";
    const cr = canvas.getBoundingClientRect(), sr = svg.getBoundingClientRect();
    if (!cr.width || !sr.width) return;
    const scale = cr.width / cw;
    const ox = (sr.left - cr.left) / scale, oy = (sr.top - cr.top) / scale;
    const dpr = Math.min(3, Math.max(2, (window.devicePixelRatio || 1) * 1.5) * scale);   // un poco de supermuestreo: bordes limpios
    if (Math.abs(renderer.getPixelRatio() - dpr) > 1e-3) renderer.setPixelRatio(dpr);
    renderer.getSize(size);
    if (size.x !== cw || size.y !== ch) { renderer.setSize(cw, ch, false); camera.right = cw; camera.bottom = -ch; camera.updateProjectionMatrix(); }

    const cs = getComputedStyle(svg);
    const vis = cs.visibility === "hidden" || cs.display === "none" ? "hidden" : "";
    canvas.style.opacity = cs.opacity; canvas.style.visibility = vis;
    canvas.style.filter = cs.filter !== "none" ? cs.filter : "";
    if (inset) {
      const [t, r, b, l] = inset.slice(1).map(Number);
      canvas.style.clipPath = `inset(${oy + t}px ${cw - ox - svg.clientWidth + r}px ${ch - oy - svg.clientHeight + b}px ${ox + l}px)`;
    } else if (canvas.style.clipPath) canvas.style.clipPath = "";
    if (backSvg) {
      const bs = backSvg.style;
      bs.position = "absolute"; bs.overflow = "visible"; bs.pointerEvents = "none";
      bs.left = svg.offsetLeft + "px"; bs.top = svg.offsetTop + "px"; bs.width = cs.width; bs.height = cs.height;
      bs.transform = cs.transform !== "none" ? cs.transform : ""; bs.transformOrigin = cs.transformOrigin;
      bs.opacity = cs.opacity; bs.visibility = vis; bs.clipPath = clip;
      backSvg.setAttribute("viewBox", svg.getAttribute("viewBox"));
      const pm = wrap.getCTM();
      if (pm) backG.setAttribute("transform", `matrix(${pm.a} ${pm.b} ${pm.c} ${pm.d} ${pm.e} ${pm.f})`);
    }

    // luces centradas en Eko
    center.set(ox + svg.clientWidth / 2, -(oy + svg.clientHeight / 2), 0);
    for (const [L, Dir] of [[key, KEY_DIR], [fill, FILL_DIR], [rim, RIM_DIR]]) { L.target.position.copy(center); L.position.copy(center).addScaledVector(Dir, 1000); }

    // cuerpo
    const pm = petNode.getCTM();
    const petOk = pm && ctmToWorld(pm, ox, oy, petW) && getComputedStyle(petNode).display !== "none";
    if (petOk && window.EKO_RIG) pose(window.EKO_RIG, dt);
    for (const k in R) { if (petOk) setG(R[k], w.copy(petW).multiply(local[k])); else R[k].visible = false; }

    // cara
    const sig = faceSig();
    if (faceDirty || sig !== lastSig || now - lastPaint > 1000) { lastSig = sig; faceDirty = false; lastPaint = now; paintFace(); }

    // sombra en el suelo
    const sm = shadowNode && shadowNode.getCTM();
    if (sm && ctmToWorld(sm, ox, oy, w)) {
      setG(shadowG, w);
      const o = parseFloat(shadowNode.style.opacity || shadowNode.getAttribute("opacity") || "0.28");
      shadowMat.opacity = Math.min(1, (isNaN(o) ? 0.28 : o) * 1.9);
    } else shadowG.visible = false;

    // accesorios
    for (const a of accs) {
      a.t = petOk && a.on(a.node) ? Math.min(1, a.t + dt / 0.38) : 0;
      if (a.t <= 0) { a.g.visible = false; continue; }
      const u = a.t - 1, s = a.noPop || a.t >= 1 ? 1 : 1 + 2.7 * u * u * u + 1.7 * u * u;   // «pop» como los objetos de la app
      a.obj.scale.setScalar(Math.max(0.001, s));
      if (a.update) a.update(dt);
      if (a.place) setG(a.g, w.copy(petW).multiply(a.place()));
      else setG(a.g, w.copy(R[a.part].matrix).multiply(a.rel()));
    }
    // con la sábana de fantasma puesta, brazos y piernas van dentro (en el dibujo también se esconden)
    if (accs.some((a) => a.ghost && a.t > 0)) for (const k of ["armL", "armR", "legL", "legR"]) if (R[k]) R[k].visible = false;
    // sombra de contacto de gorros y bufanda sobre la arcilla
    let hy = 999, hx = 0, hk = 0, sk = 0;
    for (const a of accs) {
      if (a.t <= 0) continue;
      if (a.hatY != null && a.t * (a.hatK ?? 1) > hk) { hk = a.t * (a.hatK ?? 1); hy = a.hatY; hx = a.hatX || 0; }
      if (a.scarf) sk = Math.max(sk, a.t);
    }
    contact.uHatY.value = hy; contact.uHatX.value = hx; contact.uHatK.value = hk; contact.uScarfK.value = sk;
    renderer.render(scene, camera);
  }

  canvas.addEventListener("webglcontextlost", (e) => { e.preventDefault(); setOn(false); });
  let started = false;
  const boot = () => { if (!started) { draw(); requestAnimationFrame(boot); } };
  requestAnimationFrame(boot);
  Object.assign(api, {
    frame: () => { started = true; draw(); },
    draw,
    setEnabled: (v) => { if (window.EkoSettings) window.EkoSettings.set("look3d", !!v); draw(); },
    THREE, scene, renderer, faceCanvas,
  });
  window.EKO3D = api;
}

if (svg && pod && stage) start();
