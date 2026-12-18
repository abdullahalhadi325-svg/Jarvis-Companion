Extend the existing "Jarvis Companion" Android app for packets
P0-05 + P0-06 combined: the orb shader port spike and the
wake-word measurement harness. Build ONLY what is specified here, nothing extra,
no placeholders, complete working code. This is a spike to prove the
approved orb visual on a real phone (in-app + transparent overlay) and
to measure its frame budget, and to measure wake-word detection,
false wakes, wake-to-orb latency and listening battery cost by
numbers; it is not the finished voice feature. The
current code already in this project is the P0-01 skeleton plus packet
P0-03 (Speech Spike: sherpa-onnx KWS/VAD/Bangla STT/Piper TTS spike
screen, model download/storage, RECORD_AUDIO + INTERNET permissions),
at base commit 946f21c7dc3c7530bfe9104b1381c3b6c01f33e1 on main.
Extend it, do not rewrite it, and do not remove or regress anything
that already exists (including the Speech Spike screen, its home
entry, and its permissions).

Frozen, do not change:
- Package name exactly: com.hadi.jarvis.companion. Single Gradle module,
  Kotlin + Jetpack Compose.
- minSdk 29, targetSdk 34, compileSdk 34, arm64-v8a only (abiFilters).
- Core contracts and the controller (JarvisState: Idle, Listening,
  Thinking, Speaking, Working, Error) exactly as they are. The orb
  package must NOT import controller, ui, speech, or any other module
  package; modules import only core. Define OrbVisualState (IDLE,
  LISTENING, THINKING, SPEAKING, WORKING, ERROR) inside the orb package
  and let ui map JarvisState to it. If the existing package-boundary
  test does not allow ui to import orb, add exactly that one narrow
  allowlist entry (ui -> orb), do not weaken the test in any other way,
  and report that you did it. The package-boundary test must keep passing.
- Existing design tokens in ui/theme (near-black #0A0A0B background,
  white text, lime accent #A3E635, no gradients, no emoji in UI). Use
  tokens everywhere in screens; no hardcoded colors in screens. The
  only exceptions: the orb shader's own color constants (the approved
  visual identity), and the spike screen's dark/light test-background
  toggle behind the orb (a measurement instrument, labelled as such).
  UI text in English; the caption under the orb is Bangla (the only
  Bangla UI text).
- Signing config reading KEYSTORE_PATH, KEYSTORE_PASSWORD, KEY_ALIAS,
  KEY_PASSWORD from environment variables, exactly as it is. Never put
  any secret, keystore, password or API key in code, resources, or
  comments. This repository is public.
- The wake-listening service (P0-06 part) lives in the speech
  package; modules are joined only in the root composition root
  (JarvisApplication.kt). Core stays untouched.
- No new dependencies. OpenGL ES 2.0 is in the Android framework; if
  you believe a dependency is required, stop and report instead of
  adding one. Do not change Gradle files, the version catalog, or
  .gitignore in this packet.

Files you may touch:
- orb package: replace the placeholder with the real orb implementation
  described below (renderer, shader source, state parameters, overlay
  window manager, frame statistics).
- ui: one new "Orb Spike" screen and one new "Wake Measure"
  screen, both reachable from the home screen, plus their
  navigation entries. Keep every existing screen and entry.
- AndroidManifest.xml: add only SYSTEM_ALERT_WINDOW,
  FOREGROUND_SERVICE, FOREGROUND_SERVICE_MICROPHONE and
  POST_NOTIFICATIONS, plus one wake-service entry (exported=false,
  foregroundServiceType="microphone"). Keep every existing
  permission. No receiver, no other service, no activity other
  than what already exists.
- Unit tests for the pure logic listed below. Existing tests must keep
  passing.
- speech package (narrowly, as specified in the P0-06 part
  below), diagnostics package (new files only), and the root
  composition root JarvisApplication.kt (wiring only).
- README.md: update the packet line to P0-05 + P0-06.
Files you must NOT touch: core, controller, audio, router,
tools, context, profiler, models, online, ledger, proactive, document,
sync packages; signing config; gradle wrapper; ui/theme
tokens (read them, do not edit them).

THE APPROVED ORB SHADER (exact source, port it, do not redesign it)

Below is the exact WebGL1 / GLSL ES 1.00 shader from the approved orb
preview (orb-preview.html, SHA-256
6b0bf690b98e52d73c4f2edb9147439ab2d10f66449e8b464887da7e22222455).
That shader IS the approved visual identity: an outer pale pink-white
wavy flame shell (radius ~0.60), an inner golden particle ring
(radius ~0.34) with a dark centre, golden wisps in the gap, pink dust
inside the shell, dense fine sand grain over the glow, a lub-dub
heartbeat (~54 bpm, fract(t*0.9)), and a voice-level beat. Port it
exactly to Android OpenGL ES 2.0: same value-noise/fbm/ridge math,
same radii, same colors, same constants, same wisps/dust/grain. Do
not replace it with a gradient circle, rings, emoji, or particles of
your own invention. Store the shader source as Kotlin raw-string
constants in the orb package with a header comment naming the preview
file and its SHA-256 above.

VERT:
attribute vec2 aPos;
void main(){ gl_Position = vec4(aPos, 0.0, 1.0); }

FRAG:
precision highp float;
uniform vec2  uRes;
uniform float uTime;
uniform float uVoice;
float hash(vec2 p){
  p = fract(p * vec2(123.34, 456.21));
  p += dot(p, p + 45.32);
  return fract(p.x * p.y);
}
float noise(vec2 p){
  vec2 i = floor(p);
  vec2 f = fract(p);
  vec2 u = f * f * (3.0 - 2.0 * f);
  float a = hash(i);
  float b = hash(i + vec2(1.0, 0.0));
  float c = hash(i + vec2(0.0, 1.0));
  float d = hash(i + vec2(1.0, 1.0));
  return mix(mix(a,b,u.x), mix(c,d,u.x), u.y);
}
float fbm(vec2 p){
  float v = 0.0;
  float amp = 0.5;
  mat2 rot = mat2(0.80, 0.60, -0.60, 0.80);
  for(int i = 0; i < 5; i++){
    v += amp * noise(p);
    p = rot * p * 2.03 + vec2(11.7, 7.3);
    amp *= 0.5;
  }
  return v;
}
float ridge(vec2 p){
  float n = fbm(p);
  return 1.0 - abs(2.0 * n - 1.0);
}
vec2 rot2(vec2 p, float a){
  float c = cos(a); float s = sin(a);
  return mat2(c, -s, s, c) * p;
}
float gauss(float d, float sigma){
  float x = d / sigma;
  return exp(-0.5 * x * x);
}
void main(){
  float t = uTime;
  vec2 p = (gl_FragCoord.xy * 2.0 - uRes) / min(uRes.x, uRes.y);
  p.y -= 0.05;
  float phase = fract(t * 0.9);
  float beat = exp(-phase * 9.0) + 0.55 * exp(-abs(phase - 0.18) * 14.0);
  float pulse = beat * 0.5 + uVoice;
  p /= 1.0 + beat * 0.014 + uVoice * 0.035;
  float r = length(p);
  vec2 dir = r > 0.0001 ? p / r : vec2(1.0, 0.0);
  vec2 warp = vec2(
    fbm(p * 1.9 + vec2( t * 0.070, -t * 0.045)),
    fbm(p * 1.9 + vec2(-t * 0.055,  t * 0.065) + 5.2)
  ) - 0.5;
  float nOut  = fbm(dir * 1.8 + vec2( t * 0.110, -t * 0.085));
  float nOut2 = fbm(dir * 3.9 + vec2(-t * 0.150,  t * 0.120) + 3.1);
  float rOut = 0.600
             + (nOut  - 0.5) * 0.095
             + (nOut2 - 0.5) * 0.038
             + pulse * 0.012;
  float dOut = r - rOut;
  vec2 pOutFlow = rot2(p, t * 0.045);
  float filOut = ridge(pOutFlow * 5.5 + warp * 3.2 + vec2(0.0, t * 0.10));
  filOut = pow(filOut, 2.4);
  float shellMask = 0.30 + 0.95 * smoothstep(0.22, 0.82,
      fbm(dir * 2.4 + vec2(t * 0.07, t * 0.05) + 7.7));
  float outCore  = gauss(dOut, 0.0075);
  float outHalo  = gauss(dOut, 0.026);
  float outBloom = gauss(dOut, 0.095);
  float wispNoise = ridge(rot2(p, -t * 0.06) * 6.5 + warp * 4.0 - vec2(t * 0.12, 0.0));
  float wispOut = pow(wispNoise, 3.0) * exp(-max(dOut, 0.0) * 11.0) * step(0.0, dOut);
  float wispIn  = pow(wispNoise, 3.0) * exp( min(dOut, 0.0) * 16.0) * step(dOut, 0.0);
  float nIn = fbm(dir * 2.3 + vec2(-t * 0.140, t * 0.100) + 1.3);
  float flameField = fbm(dir * 3.2 + vec2(-t * 0.190, -t * 0.130) + 4.6);
  float flame = pow(smoothstep(0.42, 0.95, flameField), 2.0);
  float rIn = 0.340
            + (nIn - 0.5) * 0.075
            + flame * 0.115 * (0.72 + 0.55 * pulse);
  float dIn = r - rIn;
  vec2 pInFlow = rot2(p, -t * 0.075);
  float filIn = ridge(pInFlow * 7.0 + warp * 3.6 + vec2(t * 0.14, 0.0));
  filIn = pow(filIn, 2.2);
  float inMask = 0.45 + 0.85 * smoothstep(0.20, 0.85,
      fbm(dir * 2.9 + vec2(-t * 0.09, t * 0.08) + 9.2));
  float inCore  = gauss(dIn, 0.0095);
  float inHalo  = gauss(dIn, 0.034);
  float inBloom = gauss(dIn, 0.115);
  float innerWisp = pow(ridge(pInFlow * 8.5 + warp * 4.5 - vec2(0.0, t * 0.16)), 3.0)
                  * exp(min(dIn, 0.0) * 7.5) * step(dIn, 0.0);
  float gapWisp = pow(ridge(pInFlow * 6.0 + warp * 4.0 + vec2(t * 0.10, 0.0)), 3.0)
                * exp(-max(dIn, 0.0) * 8.0) * step(0.0, dIn)
                * (1.0 - smoothstep(-0.06, 0.10, dOut));
  float shellDust = pow(fbm(rot2(p, t * 0.03) * 9.0 + warp * 5.0), 2.6)
                  * (1.0 - smoothstep(-0.10, 0.06, dOut))
                  * smoothstep(-0.16, 0.02, dIn);
  float grain = fbm(p * 46.0 + warp * 6.0 + vec2(t * 0.25, -t * 0.18));
  float grain2 = fbm(p * 95.0 - warp * 8.0 - vec2(t * 0.35, t * 0.22));
  float dust = 0.72 + 0.55 * grain + 0.35 * grain2;
  vec3 col = vec3(0.0);
  col += vec3(0.30, 0.018, 0.010) * exp(-r * 2.1);
  col += vec3(0.22, 0.030, 0.012) * exp(-abs(p.y) * 15.0) * exp(-abs(p.x) * 1.7);
  col += vec3(0.10, 0.012, 0.020) * exp(-r * 1.1);
  float glowBoost = 0.88 + 0.35 * pulse;
  vec3 outWhite = vec3(1.00, 0.90, 0.86);
  vec3 outPink  = vec3(1.00, 0.52, 0.46);
  vec3 outRed   = vec3(0.95, 0.20, 0.14);
  col += outWhite * outCore  * (0.55 + 1.5 * filOut) * shellMask * 1.55 * glowBoost;
  col += outPink  * outHalo  * (0.35 + 1.1 * filOut) * shellMask * 0.85 * glowBoost * dust;
  col += outRed   * outBloom * shellMask * 0.42 * glowBoost;
  col += outPink  * wispOut  * 0.85 * shellMask * glowBoost;
  col += outPink  * wispIn   * 0.45 * shellMask;
  col += vec3(1.0, 0.62, 0.55) * shellDust * 0.30;
  vec3 goldBright = vec3(1.00, 0.88, 0.34);
  vec3 gold       = vec3(1.00, 0.66, 0.06);
  vec3 goldDeep   = vec3(0.98, 0.34, 0.02);
  col += goldBright * inCore  * (0.55 + 1.6 * filIn) * inMask * 1.85 * glowBoost;
  col += gold       * inHalo  * (0.35 + 1.2 * filIn) * inMask * 1.00 * glowBoost * dust;
  col += goldDeep   * inBloom * inMask * 0.50 * glowBoost;
  col += gold       * innerWisp * 0.80 * glowBoost;
  col += goldDeep   * gapWisp   * 0.65;
  col += goldBright * flame * gauss(dIn, 0.020) * 0.9 * pulse;
  col *= 0.35 + 0.65 * smoothstep(0.0, 0.30, r);
  col = 1.0 - exp(-col * 1.55);
  col = pow(col, vec3(0.92));
  float vig = (1.0 - smoothstep(0.45, 1.55, r));
  col *= 0.25 + 0.75 * vig;
  gl_FragColor = vec4(col, 1.0);
}

Allowed shader changes ONLY (everything else byte-for-byte identical,
including every numeric constant; list every changed line in your
report):
1. New uniforms: uScale (float), uOffset (vec2), uAlpha (float),
   uGlow (float), uBeatAmp (float), uBeatPhase (float). uRes, uTime,
   uVoice stay.
2. Entrance transform: after "p.y -= 0.05;" insert
   "p = (p - uOffset) / max(uScale, 0.001);"
   so the orb can emerge small from the notch/camera area and shrink
   back. uScale=1, uOffset=vec2(0) must reproduce the preview framing.
3. Heartbeat phase: replace "float phase = fract(t * 0.9);" with
   "float phase = fract(uBeatPhase);" and
   "float pulse = beat * 0.5 + uVoice;" with
   "float pulse = beat * 0.5 * uBeatAmp + uVoice;".
   uTime is a CPU-accumulated morph clock (see below), so swirl speed
   can change per state without the pattern jumping; the heartbeat
   phase is CPU-accumulated for the same reason.
4. State brightness: replace "float glowBoost = 0.88 + 0.35 * pulse;"
   with "float glowBoost = (0.88 + 0.35 * pulse) * uGlow;".
   This stays BEFORE the tonemap so bloom roll-off is preserved.
5. Light tier via preprocessor: the fbm loop bound "i < 5" becomes
   "i < ORB_OCTAVES", and the grain2 line is wrapped in
   "#if ORB_GRAIN2 ... #else float grain2 = 0.0; #endif".
   Compile two program variants from the same source body by prepending
   "#define ORB_OCTAVES 5\n#define ORB_GRAIN2 1\n" (FULL) or
   "#define ORB_OCTAVES 3\n#define ORB_GRAIN2 0\n" (LIGHT).
   Do not use a uniform loop bound.
6. Transparent output (the preview is opaque: alpha:false context,
   final alpha 1.0, black background, red ambient and vignette across
   the whole screen). Replace ONLY the final line
   "gl_FragColor = vec4(col, 1.0);" with exactly this logic, keeping
   the tonemap lines ("col = 1.0 - exp(-col * 1.55);",
   "col = pow(col, vec3(0.92));") and the vignette lines unchanged and
   BEFORE it:
     float glowA = clamp(max(col.r, max(col.g, col.b)) * 1.35, 0.0, 1.0);
     float alphaFloor = max(0.94 * (1.0 - smoothstep(0.26, 0.40, r)),
                            0.45 * (1.0 - smoothstep(0.55, 0.78, r)));
     float edgeFade = 1.0 - smoothstep(0.80, 0.98, r);
     float alpha = max(glowA, alphaFloor) * edgeFade * uAlpha;
     gl_FragColor = vec4(col * edgeFade * uAlpha, alpha);
   Why, and do not "simplify" this: output is premultiplied alpha.
   Alpha is derived AFTER the tonemap from the tonemapped color, and
   rgb is NOT multiplied by alpha again; deriving alpha before the
   tonemap or multiplying rgb by alpha double-dims the faint glow and
   washes out the centre, which fails the visual gate. alphaFloor
   keeps the dark centre dark and the ball solid on light backgrounds
   (with glow-only alpha the centre would show the background through
   and the orb would become a hollow ring on white). edgeFade keeps
   the deep-red ambient and the horizontal flare as a halo around the
   orb that dies before the view edge: never a black or red rectangle,
   never color spread across the screen, no hard cut edge. It must
   look like the same orb on light and dark backgrounds. Name these
   constants at the top of the added block so they can be tuned in one
   place; do not scatter other magic numbers.

RENDERER (orb package)
- One reusable orb view based on GLSurfaceView: setEGLContextClientVersion(2),
  EGL config chooser RGBA8888 with 8-bit alpha, depth 0, stencil 0,
  holder.setFormat(PixelFormat.TRANSLUCENT), setZOrderOnTop(true),
  renderMode = RENDERMODE_WHEN_DIRTY. A Choreographer frame callback
  drives requestRender() while the orb is visible (every vsync in
  FULL, capped to 30 fps in LIGHT) and stops when hidden, paused, or
  removed. No busy loop, no rendering while invisible.
- Fullscreen-quad triangle exactly like the preview (positions
  -1,-1, 3,-1, -1,3), attribute aPos, uniforms uRes/uTime/uVoice plus
  the new uniforms above. Compile/link errors must surface honestly
  (log with the GLSL info log and show an error state on the spike
  screen), never a silent black box.
- Inputs: OrbVisualState, voiceLevel Float 0..1 (target), caption text
  (handled by the caption view, not the shader), tier FULL or LIGHT,
  entrance progress. Voice smoothing exactly like the preview (fast
  attack 0.35, slow release 0.08) but frame-rate independent:
  k' = 1 - (1-k)^(dtSeconds*60), so 60 fps feels identical to the
  preview and the LIGHT 30 fps cap does not change the beat feel.
  Voice level must drive orb scale, flame reach and glow together
  through the shader's existing pulse path, not scale alone.
- CPU clocks, accumulated only while rendering, reset when the orb is
  dismissed/hidden so a new entrance starts fresh and long sessions do
  not degrade float precision: morph clock for uTime advances at the
  state's swirl speed; beat phase for uBeatPhase advances at the
  state's beat rate in cycles/second. Pausing (background, screen
  off, surface destroyed) must not make the pattern or beat jump on
  resume.
- State parameters (starting values; keep them in ONE table in code so
  they can be tuned after visual review; same orb identity in every
  state, only motion/brightness/beat character changes; transitions
  between states interpolate parameters over ~250 ms, no snapping):
    IDLE:      glow 0.72, beatAmp 0.55, beatRate 0.55, swirl 0.70, voiceGain 0.0
    LISTENING: glow 1.00, beatAmp 0.80, beatRate 0.90, swirl 1.00, voiceGain 1.0
    THINKING:  glow 0.95, beatAmp 0.70, beatRate 1.15, swirl 1.70, voiceGain 0.0
    SPEAKING:  glow 1.08, beatAmp 0.85, beatRate 0.90, swirl 1.15, voiceGain 1.15
    WORKING:   glow 0.90, beatAmp 0.75, beatRate 1.00, swirl 1.25, voiceGain 0.0
    ERROR:     glow 0.45, beatAmp 0.15, beatRate 0.35, swirl 0.35, voiceGain 0.0
  Effective uVoice = smoothed voiceLevel * voiceGain, clamped 0..1.15.
  ERROR dims and slows the same orb; never recolor it into a different
  orb. Note the preview heartbeat is 0.9 cycles/s (~54 bpm).
- Render scale below full resolution like the preview: surface size =
  view size in dp * pxPerDp, FULL 1.35 px/dp, LIGHT 0.95 px/dp, capped
  at the view's pixel size (holder.setFixedSize). uRes is the surface
  size. Log surface size, render scale, tier and display refresh rate
  when rendering starts and when tier changes. The glow is soft by
  design; do not render at full density and do not add MSAA.
- Geometry: the orb view is square. In shader space the shell diameter
  is 0.60 of the view width, leaving margin for wisps and halo inside
  the view. In-app orb view 260 dp; overlay orb view 220 dp. The
  caption sits BELOW the orb view with disjoint bounds (never
  overlapping the GL surface, which is z-ordered on top).
- Lifecycle: surface created/destroyed and context loss recompile the
  program and restore state/tier/caption without resetting them;
  rotation keeps state; onPause/onResume of the view are called
  correctly both in-app and in the overlay (the overlay has no
  Activity lifecycle, so the overlay manager owns this). Rapid state
  switching, repeated show/hide, background/foreground and rotation
  must not crash or leak windows.

ENTRANCE (emerging from the notch/camera cutout)
- On show, the orb emerges small from the top-centre notch/camera
  cutout area and grows smoothly to full size over ~300 ms
  (decelerate easing, no jump, no overshoot), then settles into the
  current state. The first rendered frame already shows a small dot
  (uScale starts at 0.10, uAlpha fades in over the first ~80 ms);
  never start from scale 0 or alpha 0. On dismiss it shrinks back
  toward the same point and fades over ~220 ms; never vanish abruptly.
- Cutout position: read WindowInsets displayCutout (bounding rects)
  from the Activity, cache the rect, and reuse the cached value for
  the overlay (an overlay window may not receive cutout insets). If
  there is no cutout, fall back to top-centre of the screen. Compute
  uOffset so the small orb starts at the cutout centre and ends at
  vec2(0,0); note GL p.y is positive upward, so an offset toward the
  top notch is positive uOffset.y, and uOffset is in p units
  (deltaPx / (orbViewSizePx/2)). The start point must lie INSIDE the
  orb view (|uOffset| < 1) or the emerging dot is clipped invisible:
  position the overlay window so the final orb centre is ~76 dp below
  the top of the screen, letting the window extend above the screen
  top with negative y if needed (the empty halo margin clipping at
  the screen edge is expected); if the OEM clamps negative y, fall
  back to y=0 and log it. In-app, Replay entrance starts at
  uOffset=(0, 0.85) (top-centre of the orb view). Log the cutout rect
  used, or that the fallback was used.
- The caption fades/slides in during the last ~40% of the entrance and
  fades out first on dismiss. The caption never covers the orb.
- Log with monotonic timestamps (System.nanoTime,
  tag "JarvisOrbSpike"): show requested, first orb frame drawn,
  entrance finished, dismiss finished. First-frame latency is a
  measured number in this spike, not a claim.

CAPTION
- Bangla caption below the orb, white text on a near-black translucent
  pill (design tokens with alpha), centred, wrapping long sentences,
  readable on light and dark backgrounds, in-app and in the overlay.
  Overlay caption area has a fixed height for up to 3 lines so the
  overlay window does not resize while shown; in-app caption may wrap
  fully. Caption quality does not degrade in the LIGHT tier.
- Default captions per state on the spike screen (editable in the
  caption field): IDLE "", LISTENING "শুনছি…", THINKING "ভাবছে…",
  SPEAKING the caption field text, WORKING "কাজ চলছে…",
  ERROR "কাজটা করা যায়নি, আবার চেষ্টা করো।"
  Prefill the caption field with:
  "আমি শুনছি, তুমি বলো — আমি তোমার কথামতো কাজটা করে দিচ্ছি।"

TRANSPARENT OVERLAY + PERMISSION
- Overlay window: WindowManager.LayoutParams type
  TYPE_APPLICATION_OVERLAY, format PixelFormat.TRANSLUCENT, flags
  FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCH_MODAL (add
  FLAG_WATCH_OUTSIDE_TOUCH only if you use it), gravity
  TOP or CENTER_HORIZONTAL, x offset from the cached cutout centre
  (0 when centred/no cutout, clamped so the caption stays on screen),
  y chosen so the final orb centre is ~76 dp below the screen top
  (negative y allowed, see Entrance). Set layoutInDisplayCutoutMode
  so the window may extend into the cutout area; report which mode
  you used. Window size is tight around orb + caption (width =
  max(orb view, measured caption width), clamped 240..340 dp; height
  = orb view + fixed 76 dp caption area), so touches outside the
  window pass through to the app behind. Inside the window, a tap
  (down+up, small movement) within 76 dp of the orb centre triggers
  the pause/emergency-stop callback (spike wiring:
  dismiss overlay, state to IDLE, log it); touches inside the window
  but outside the orb radius and outside the caption must return false
  from the touch handler. Caption touches do not trigger stop.
- No foreground service and no notification in this packet: the
  overlay lives while the app process lives. If the Activity is
  destroyed, remove the overlay (no orphan window) and log it. If the
  app is backgrounded with the overlay shown, the overlay stays and
  keeps rendering; screen off pauses rendering. State this limit
  honestly in the README packet line; do not claim wake-from-background
  behavior.
- Permission: SYSTEM_ALERT_WINDOW only. Check the real state with
  Settings.canDrawOverlays and display it truthfully on the spike
  screen ("Overlay permission: On/Off"). The button "Open overlay
  settings" sends the user to the system settings screen
  (ACTION_MANAGE_OVERLAY_PERMISSION with this app's package Uri); the
  user taps Allow themselves. Never auto-grant, never show the
  permission as on when it is not, re-check on resume after returning
  from settings. If permission is denied or revoked, the orb still
  works fully inside the app and the UI honestly says overlay is off
  and how to enable it. If canDrawOverlays is true but adding the
  window fails, catch it, log the real exception, and show the honest
  reason; do not fake success and do not try to bypass OEM restrictions.

FRAME-BUDGET + BATTERY INSTRUMENTATION
- Collect Choreographer frame times (frameTimeNanos deltas) while the
  orb renders, separately for in-app and overlay, FULL and LIGHT.
  Compute p50, p95, share of frames over 33 ms, share over 50 ms
  (LIGHT: also over 66 ms), achieved fps, sample count and duration.
  Show the numbers live on the spike screen, write a summary line to
  the log (tag "JarvisOrbSpike", monotonic timestamps) on stop/reset,
  and provide "Reset stats" and "Copy stats" buttons. Exclude the
  first 500 ms after show from the steady-state numbers but report
  entrance first-frame latency separately. No "smooth" claim without
  numbers.
- Battery/temperature snapshot button on the spike screen: read the
  sticky ACTION_BATTERY_CHANGED intent (no permission needed) and
  display + log battery percent, temperature (tenths of a degree C),
  charging state, and monotonic timestamp. This supports a manual
  10-minute run comparison; do not invent mAh values the device does
  not report.

LIGHT TIER (4GB phones)
- LIGHT = ORB_OCTAVES 3, ORB_GRAIN2 0, render scale 0.95 px/dp,
  30 fps cap. Same orb identity (golden core, outer shell, wisps,
  dark centre), only less dense. Caption, tap-to-stop, entrance and
  all six states work fully in LIGHT. Switching tier while visible
  recompiles/switches program variant without crashing or resetting
  state, caption or clocks.

ORB SPIKE SCREEN (spike instrument, not final UI; English UI, tokens)
- Clearly labelled "Orb Spike". Orb at top (fixed, not scrolling over
  controls), caption below it, then controls below the caption:
  six state buttons (Idle/Listening/Thinking/Speaking/Working/Error),
  voice-level slider 0..1, "Simulate voice" toggle using the preview's
  envelope exactly: target = min(1, 0.35 + 0.40*|sin(t*5.3)*
  sin(t*2.17+1.3)| + 0.25*|sin(t*11.7 + sin(t*3.1)*2.0)|) with t in
  seconds, then the same attack/release smoothing; FULL/LIGHT tier
  switch; dark/light test-background toggle behind the orb only;
  caption text field (prefilled above) applied live; "Replay entrance"
  button; overlay permission status + "Open overlay settings";
  "Show overlay" / "Hide overlay" buttons (Show disabled with honest
  text when permission is off); frame-budget numbers + Reset/Copy;
  battery snapshot button + last snapshot text. Tapping the in-app
  orb also triggers the same pause/emergency-stop callback (state to
  IDLE, log it).
- Everything real and working; errors shown honestly with the real
  reason. No fake success, no placeholder buttons.

WAKE-WORD MEASUREMENT HARNESS (packet P0-06, built in this same packet)

This packet also builds the wake-word measurement harness. Its job is
proof by numbers, not a finished voice feature: how often the Bangla
wake word "জার্ভিস" is detected, how often it false-wakes, how long
wake-to-orb takes, and what always-listening costs in battery. On
detection the orb overlay appears in Listening state and then the
harness returns to listening. No command handling, no STT, no TTS, no
tools in this packet. Build order inside this packet: orb first
(everything above), then this harness on top of it. The orb visual
gate and the wake-measurement gate are separate verdicts; report them
separately and never let one mask the other.

Files you may additionally touch for this part:
- speech package, narrowly: (a) a new wake-listening foreground
  service and its small state/callback types; (b) in the existing KWS
  engine, expose the keyword threshold as a start parameter instead of
  the current hardcoded value, and include the threshold in the
  spotter cache key so changing it really recreates the spotter with
  the new value; (c) the detection event may additionally carry the
  raw monotonic timestamp (System.nanoTime) and, only if the existing
  sherpa-onnx API genuinely provides one, a detection score. Do not
  change the pinned sherpa version, the KWS model, the keywords file
  generation, or any VAD/STT/TTS behaviour. If the API provides no
  score, log score as absent and say so in your report; never invent
  a score.
- diagnostics package: new files for the journey log and measurement
  statistics. Do not break the existing MeasurementLog.
- ui: one new "Wake Measure" screen plus its home entry and a ui-side
  host contract in the same pattern as the existing Speech Spike host
  contract. Keep every existing screen and entry.
- Root composition root (JarvisApplication.kt): wire service, orb
  overlay, journey log and the Wake Measure host together. This is
  the only place modules are joined; the package-boundary rule is
  unchanged (modules import only core; the only allowlist addition in
  this whole packet remains ui -> orb). The wake service lives in the
  speech package and must not import orb, ui or diagnostics; it
  reports through callbacks the root registers. The orb package must
  not import speech.
- AndroidManifest.xml: add only SYSTEM_ALERT_WINDOW (orb part),
  FOREGROUND_SERVICE, FOREGROUND_SERVICE_MICROPHONE and
  POST_NOTIFICATIONS, plus one service entry for the wake service
  (exported=false, foregroundServiceType="microphone"). RECORD_AUDIO
  and INTERNET already exist; keep them. No receiver, no other
  service, no other permission. No new dependencies; do not change
  Gradle files, the version catalog, or .gitignore.
- Unit tests for the statistics below; existing tests keep passing.
- README.md packet line: P0-05 + P0-06, stating honestly that wake
  listening runs only while the user started it from the app and the
  overlay needs its permission; no wake-from-killed-app claim.
Files you must NOT touch for this part either: core, controller,
audio, router, tools, context, profiler, models, online, ledger,
proactive, document, sync packages; signing config; gradle wrapper;
ui/theme tokens; the model manifest and download/storage logic (read
KWS model readiness through the root, do not duplicate downloads).

ONE CLOCK RULE
Every journey timestamp uses System.nanoTime() as the single
monotonic base: t_kws_callback (stamped in the detection callback,
before any UI work), t_orb_first_frame (the Choreographer
frameTimeNanos of the first orb frame actually drawn after the wake
show request, delivered through a first-frame callback from the orb
overlay manager), t_listening_ready (when the harness is accepting
detections again after handling one). Never mix
elapsedRealtimeNanos into these numbers or subtract across clock
bases. Wake-to-orb latency is t_orb_first_frame minus
t_kws_callback; state this definition in the export (it is not
measured from when the user started speaking, which cannot be
measured).

WAKE LISTENING SERVICE
- Started and stopped only by the user: Start/Stop on the Wake
  Measure screen, and a Stop action in the notification. Start is
  from the foreground app by the user's tap; do not try to start the
  microphone foreground service from the background.
- Honest persistent notification while listening: "Jarvis is
  listening for the wake word", with Stop. The notification exists
  exactly while the service is really listening; if the service
  dies or is killed, log the reason in the journey log and the
  screen must show listening off. Never show listening on when it
  is not.
- Permissions, all honest, user taps Allow themselves, never
  auto-grant, never display a permission as on when it is off,
  re-check on resume: RECORD_AUDIO (runtime), POST_NOTIFICATIONS
  (runtime), overlay (system settings, as in the orb part). If any
  is denied, Start is disabled or fails with the honest reason on
  screen; the rest of the app keeps working.
- KWS model readiness: if the KWS model is not downloaded/verified,
  Start is disabled with honest text pointing to the existing
  Models / Speech Spike flow. Do not download models from this
  screen.
- Mutual exclusion: the wake service and the Speech Spike KWS/VAD
  must never hold the microphone at the same time. Starting wake
  listening stops any spike KWS/VAD session and logs it; starting a
  spike session while wake listening runs is refused or stops wake
  listening first, with honest text either way. No silent double
  AudioRecord.
- On detection: stamp t_kws_callback, show the orb overlay in
  LISTENING state with Bangla caption "শুনছি…" through the root
  wiring, keep it about 3 seconds, dismiss it (shrink/fade as in
  the orb part), then stamp t_listening_ready and accept detections
  again. While an orb from a detection is shown, further detections
  are not counted (the screen shows NOT READY until
  t_listening_ready); the measurement protocol waits for READY
  before the next call. If overlay permission is off, detection
  still logs and counts, the screen shows the detection, and the
  log records orb_shown=false with the reason; wake-to-orb latency
  is then absent, never faked.
- Overlay ownership: a wake-triggered overlay is owned by the
  service/root, not by the Activity. Destroying the Activity must
  not remove a wake overlay mid-show and must not stop listening;
  the manual Orb Spike overlay keeps its Activity-tied behaviour
  from the orb part. Repeated detections, rapid start/stop,
  background/foreground and rotation must not crash, leak windows,
  or leave an orphan overlay.
- Cold vs warm: the first detection after each service start (model
  load included) is marked cold, later ones warm; model load time
  is logged separately. Report wake-to-orb p50/p95 separately for
  cold and warm; never hide cold numbers inside warm ones.

JOURNEY LOG (the measurement record)
- Append-only log persisted in app-private storage so a 2-3 hour
  run survives process death; reloaded on start; a Clear log button
  with confirmation. One record per event with fields: event type
  (detected / missed / false_wake / suppressed_while_not_ready /
  service_started / service_stopped / service_died / battery_start /
  battery_end / threshold_changed / session_started), monotonic
  timestamp (System.nanoTime), session mode and id, environment
  label, threshold value in effect, score or absent, cold/warm,
  t_kws_callback / t_orb_first_frame / t_listening_ready where
  applicable, orb_shown and reason if not, screen on/off, charging
  state, battery percent, battery temperature, charge counter if
  the device reports one, thermal state if available.
- NEVER log or store audio. NEVER log or store any transcript,
  partial or final, anywhere in this harness. A false wake is count
  and time and environment only. The export contains no audio and
  no transcript. This is verified by reading the code.

WAKE MEASURE SCREEN (spike instrument, English UI, design tokens)
- Clearly labelled "Wake Measure". Permission states (microphone,
  notifications, overlay) shown truthfully with buttons to request
  or open settings. KWS model readiness shown truthfully.
  Start/Stop listening. Big honest state: LISTENING READY /
  NOT READY (orb showing) / OFF.
- Session modes, chosen before starting a session: "Detection
  50-call", "False-wake watch", "Battery run", "Threshold tuning".
  Environment label selector: quiet-near (~0.5 m), quiet-1m,
  far (2-3 m), noisy (fan/TV/talk). The label is stamped on every
  event; changing it mid-session is allowed and logged.
- Detection 50-call mode: target distribution quiet-near 15,
  quiet-1m 15, far 10, noisy 10. Live counters per environment
  (detected, missed, target) and total progress out of 50.
  Detections count automatically; a "Mark miss" button records a
  call that was not detected. The threshold is locked for the whole
  50-call session (slider disabled, locked value displayed and
  logged); changing threshold requires ending the session. The
  screen warns, without blocking, when an environment exceeds its
  target. Pocket-phone calls are not part of the 50; if marked,
  they need a separate label and are excluded from the gate count.
- Threshold tuning mode: threshold slider wired to the real KWS
  threshold parameter (changing it recreates the spotter; the
  change and the value are logged; a fake slider that changes
  nothing fails this packet). Per-threshold detected/missed/false
  counters so at least 3 threshold values can be compared. The
  final 50-call gate run happens at one chosen threshold.
- False-wake watch mode: every detection during the watch counts
  automatically as a false wake (the user is not calling), with
  watch elapsed time and false-wakes per hour shown live; a manual
  "Mark false wake" button also exists for detections the user
  noticed but the harness classified otherwise. Target protocol is
  at least 2 hours in TV/video/talk noise; near-miss words can be
  spoken deliberately and are labelled as such. Count and time
  only, never a transcript.
- Wake-to-orb numbers live on screen: sample count, p50, p95,
  separately cold and warm, from the journey log. No latency claim
  without samples.
- Battery panel: Start battery session / End battery session
  buttons recording percent, charge counter if available,
  temperature, charging state and monotonic time at both ends;
  elapsed time and percent-per-hour computed and shown. A session
  can be labelled listening-on or listening-off (baseline) so the
  difference is the listening cost. Warn honestly if charging
  (a charging run is not a valid drain measurement). Protocol:
  screen off, not charging, at least 2-3 hours; the panel must not
  invent mAh the device does not report, and a coarse percent step
  must be shown as coarse, not rounded into a pass.
- Export: "Copy summary" and "Share summary" (plain text) with
  session mode, threshold, per-environment detected/missed out of
  targets, false-wake count and watch duration/rate, wake-to-orb
  p50/p95 cold and warm with sample counts, battery start/end,
  elapsed and percent-per-hour, device state notes, and the latency
  definition above. No audio, no transcript in the export.
- Everything real and working; errors shown honestly with the real
  reason. No fake success, no placeholder buttons, no simulated
  detections.

UNIT TESTS (additional, pure logic, must pass)
- p50/p95 on known sample sets, empty/single-sample safety, cold and
  warm kept separate.
- Percent-per-hour from start/end percent and elapsed time,
  including zero/negative elapsed safety.
- Counter aggregation: per-environment detected/missed against the
  15/15/10/10 targets, pocket label excluded from the gate total,
  false-wake rate per hour.

DO NOT ADD (replaces the orb part's DO NOT ADD for the whole packet)
Speech recognition, TTS, command handling, tool execution,
accessibility, networking, database, model downloads from the Wake
Measure screen, online APIs, or any permission other than
SYSTEM_ALERT_WINDOW, FOREGROUND_SERVICE,
FOREGROUND_SERVICE_MICROPHONE, POST_NOTIFICATIONS (RECORD_AUDIO and
INTERNET already exist). Microphone use is only the existing KWS
path inside the wake service and the existing Speech Spike; no new
recording code, no audio storage. Do not change core contracts, the
controller, or design tokens.

ACCEPTANCE (additional; orb acceptance below is unchanged)
- Compiles; unit tests pass including package-boundary test with no
  allowlist change beyond ui -> orb; manifest adds only the four
  permissions and one microphone foreground service named above;
  no new dependencies; APK native libraries arm64-v8a only.
- Permission flow honest end to end: denial of microphone,
  notifications or overlay never crashes, never shows as granted,
  and leaves the in-app orb and Speech Spike working.
- Notification truthful: present exactly while listening, Stop
  works, service death logged with reason and shown as off.
- Threshold slider proven real: changing it recreates the spotter
  with the new value (log shows old value, new value, recreation);
  locked during a 50-call session.
- Journey log: monotonic single-base timestamps, persisted across
  process death, export matches on-screen numbers; code inspection
  shows no audio or transcript is logged, stored or exported.
- Measurement gates (physical phone, Huawei P30; numbers reported
  as measured, bar never lowered after measuring): detection
  >= 45/50 at the chosen threshold with the 15/15/10/10 environment
  split; false wakes in the 2-hour noisy watch reported with rate
  (0 is a good sign, >= 3 sends the decision to threshold/fallback);
  wake-to-orb warm p50 <= 300 ms and p95 <= 500 ms over at least
  50 detections, cold reported separately; battery drain while
  listening < 1 percent per hour over a 2-3 hour screen-off,
  not-charging run, against a listening-off baseline. If a gate
  misses, report the number and the per-environment/threshold
  breakdown; the fallback decision (retune, two-word wake phrase,
  or button-first) belongs to the owner, not to this packet.
- Zero crashes: rapid start/stop, detection while backgrounded,
  Activity destroyed while listening, overlay permission revoked
  mid-session, microphone taken by the Speech Spike path, screen
  off/on during a battery run.

REPORT BACK (additional)
List every speech-package change line by line; state whether a
detection score is exposed by the API or absent; state the service
and permission declarations exactly as added; describe the journey
log schema and storage; state which acceptance numbers you could
measure and which need the physical phone (detection rate, false
wakes, wake-to-orb on the P30, battery per hour).

UNIT TESTS (orb part, pure logic, must pass)
- Frame statistics: percentile and over-threshold shares on known
  sample sets, empty/single-sample safety.
- Voice smoothing: attack/release step values at 60 fps match the
  preview coefficients; dt-corrected value at 30 fps matches two
  60 fps steps.
- State parameter table: all six states present, values in range,
  ERROR glow below IDLE, THINKING voiceGain 0.
- Entrance offset math: cutout centre to uOffset conversion and
  on-screen clamping, top-centre fallback when no cutout.
- Shader source guard: FRAG contains radii 0.600 and 0.340, uniforms
  uRes/uTime/uVoice, the tonemap constant 1.55, and does NOT contain
  the opaque final line "vec4(col, 1.0)".

ACCEPTANCE (numbers; the visual gate is separate and final)
- Compiles; unit tests pass including package-boundary test; APK
  contains only arm64-v8a native libraries (none expected from this
  packet); manifest adds only the four permissions and one microphone
  foreground service named in the P0-06 part.
- Frame budget on the target phone (Huawei P30, API 29), Speaking
  state with Simulate voice, 60 s steady each: FULL in-app and FULL
  overlay p50 frame time <= 16.7 ms, p95 <= 25 ms, frames over 33 ms
  <= 2%. LIGHT in-app and overlay: sustained 27-30 fps, p95 frame
  time <= 50 ms, frames over 66 ms <= 2%. Report the measured numbers,
  display refresh rate, surface size and render scale for each run;
  if a number misses, report it as measured, do not lower the bar.
- Entrance: first orb frame <= 150 ms after tapping Show in-app and
  <= 250 ms for overlay (permission already granted), measured from
  the monotonic log; entrance duration 300 +/- 50 ms.
- Transparency: over white, over black, and over another app, no
  black/red rectangle, no hard edge, halo fades out, dark centre stays
  dark on white. (Verified by screenshots and the owner's eye, not by
  the Build Mode preview: the preview can show the spike screen and
  in-app orb, but it cannot prove overlay transparency, notch
  emergence, touch pass-through, EMUI behavior, or P30 frame budget.)
- Overlay: touches outside the window reach the app behind; tapping
  the orb stops/dismisses; permission denied path keeps the in-app
  orb working with honest text; permission never shown on when off.
- Zero crashes: rapid state switching, repeated overlay show/hide,
  tier switching while visible, background/foreground, rotation,
  screen off/on.

REPORT BACK
Explain briefly what you built; list every file added or changed; list
every shader line you changed or added against the exact source above;
state the EGL config, layoutInDisplayCutoutMode, overlay window
parameters and sizes you used; state any boundary-test allowlist change;
report any acceptance number you could measure and say plainly which
ones need the physical phone.
