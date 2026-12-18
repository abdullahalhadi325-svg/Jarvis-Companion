package com.hadi.jarvis.companion.orb

/**
 * Approved Jarvis Orb shader ported verbatim to Android OpenGL ES 2.0 (GLSL ES 1.00).
 *
 * Source preview: orb-preview.html
 * SHA-256: 6b0bf690b98e52d73c4f2edb9147439ab2d10f66449e8b464887da7e22222455
 *
 * Allowed modifications vs preview source (all other code & constants byte-for-byte identical):
 * 1. Added uniforms: uScale, uOffset, uAlpha, uGlow, uBeatAmp, uBeatPhase.
 * 2. Entrance transform inserted after `p.y -= 0.05;`: `p = (p - uOffset) / max(uScale, 0.001);`
 * 3. CPU-accumulated beat phase + amplitude: `phase = fract(uBeatPhase)` and `pulse = beat * 0.5 * uBeatAmp + uVoice`.
 * 4. Pre-tonemap state glow multiplier: `glowBoost = (0.88 + 0.35 * pulse) * uGlow`.
 * 5. Preprocessor LIGHT tier switches: `ORB_OCTAVES` loop bound and `ORB_GRAIN2` conditional.
 * 6. Premultiplied transparent alpha output block replacing ONLY `gl_FragColor = vec4(col, 1.0);`
 *    after tonemap and vignette.
 */
object OrbShader {

    const val PREVIEW_FILE_NAME = "orb-preview.html"
    const val PREVIEW_SHA256 = "6b0bf690b98e52d73c4f2edb9147439ab2d10f66449e8b464887da7e22222455"

    const val VERT: String = """attribute vec2 aPos;
void main(){ gl_Position = vec4(aPos, 0.0, 1.0); }
"""

    const val FRAG_BODY: String = """precision highp float;
uniform vec2  uRes;
uniform float uTime;
uniform float uVoice;
uniform float uScale;
uniform vec2  uOffset;
uniform float uAlpha;
uniform float uGlow;
uniform float uBeatAmp;
uniform float uBeatPhase;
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
  for(int i = 0; i < ORB_OCTAVES; i++){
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
  p = (p - uOffset) / max(uScale, 0.001);
  float phase = fract(uBeatPhase);
  float beat = exp(-phase * 9.0) + 0.55 * exp(-abs(phase - 0.18) * 14.0);
  float pulse = beat * 0.5 * uBeatAmp + uVoice;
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
#if ORB_GRAIN2
  float grain2 = fbm(p * 95.0 - warp * 8.0 - vec2(t * 0.35, t * 0.22));
#else
  float grain2 = 0.0;
#endif
  float dust = 0.72 + 0.55 * grain + 0.35 * grain2;
  vec3 col = vec3(0.0);
  col += vec3(0.30, 0.018, 0.010) * exp(-r * 2.1);
  col += vec3(0.22, 0.030, 0.012) * exp(-abs(p.y) * 15.0) * exp(-abs(p.x) * 1.7);
  col += vec3(0.10, 0.012, 0.020) * exp(-r * 1.1);
  float glowBoost = (0.88 + 0.35 * pulse) * uGlow;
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
  const float GLOW_ALPHA_GAIN = 1.35;
  const float CORE_ALPHA_FLOOR = 0.94;
  const float CORE_ALPHA_R0 = 0.26;
  const float CORE_ALPHA_R1 = 0.40;
  const float SHELL_ALPHA_FLOOR = 0.45;
  const float SHELL_ALPHA_R0 = 0.55;
  const float SHELL_ALPHA_R1 = 0.78;
  const float EDGE_FADE_R0 = 0.80;
  const float EDGE_FADE_R1 = 0.98;
  float glowA = clamp(max(col.r, max(col.g, col.b)) * GLOW_ALPHA_GAIN, 0.0, 1.0);
  float alphaFloor = max(CORE_ALPHA_FLOOR * (1.0 - smoothstep(CORE_ALPHA_R0, CORE_ALPHA_R1, r)),
                         SHELL_ALPHA_FLOOR * (1.0 - smoothstep(SHELL_ALPHA_R0, SHELL_ALPHA_R1, r)));
  float edgeFade = 1.0 - smoothstep(EDGE_FADE_R0, EDGE_FADE_R1, r);
  float alpha = max(glowA, alphaFloor) * edgeFade * uAlpha;
  gl_FragColor = vec4(col * edgeFade * uAlpha, alpha);
}
"""

    fun fragmentShaderFor(tier: OrbTier): String {
        val header = when (tier) {
            OrbTier.FULL -> "#define ORB_OCTAVES 5\n#define ORB_GRAIN2 1\n"
            OrbTier.LIGHT -> "#define ORB_OCTAVES 3\n#define ORB_GRAIN2 0\n"
        }
        return header + FRAG_BODY
    }
}
