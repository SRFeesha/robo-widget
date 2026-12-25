// Wallpapers, the colours Android takes from them, and the four options.
import { Hct, SchemeTonalSpot, QuantizerCelebi, Score, argbFromRgb, hexFromArgb } from "@material/material-color-utilities";

// Drawn here rather than photographed, so nothing needs a licence. Each is a sky and four ridges, back to front.
export const WALLPAPERS = {
  Sea: { sky: ["#DCE8EE", "#8DB9CF"], hills: ["#6BA3BF", "#3F7F9F", "#235F7E", "#123F58"] },
  Forest: { sky: ["#EEF0DC", "#B9CDA0"], hills: ["#8FAE76", "#5F8752", "#3A6239", "#1F3F27"] },
  Dusk: { sky: ["#F6D5DC", "#B99AD0"], hills: ["#9778B8", "#73559B", "#51397A", "#322352"] },
  Clay: { sky: ["#FBE3C8", "#F0AE7C"], hills: ["#E08A52", "#C46733", "#96461F", "#5F2A14"] },
  Fog: { sky: ["#ECECEB", "#C9CAC9"], hills: ["#AFB1B0", "#8C8E8D", "#666867", "#3E403F"] },
};
const rgb = h => [1, 3, 5].map(i => parseInt(h.slice(i, i + 2), 16));
const mixRgb = (a, b, t) => a.map((v, i) => v + (b[i] - v) * t);

/** RGBA pixels, so the page and the check script see the same picture. */
export function paintWallpaper(name, w, h) {
  const { sky, hills } = WALLPAPERS[name], [s0, s1] = sky.map(rgb), layers = hills.map(rgb);
  const px = new Uint8ClampedArray(w * h * 4);
  for (let x = 0; x < w; x++) {
    const u = x / w;
    const ridge = layers.map((_, i) => .34 + i * .17 + .055 * Math.sin(u * (4 + i * 1.3) + i * 2.1) + .025 * Math.sin(u * (11 + i * 2) + i));
    for (let y = 0; y < h; y++) {
      const v = y / h;
      let i = layers.length - 1;
      while (i >= 0 && v < ridge[i]) i--;
      const c = i < 0 ? mixRgb(s0, s1, v / .4) : mixRgb(layers[i], s1, Math.max(0, .28 - (v - ridge[i]) * 1.6));
      px.set([...c, 255], (y * w + x) * 4);
    }
  }
  return px;
}

/** The wallpaper's seed colour, picked the way Material does. */
export function seedOf(name) {
  const px = paintWallpaper(name, 96, 96), colors = [];
  for (let i = 0; i < px.length; i += 4) colors.push(argbFromRgb(px[i], px[i + 1], px[i + 2]));
  // The quantizer starts from random points. Fix them, or the seed shifts a little on every load.
  const random = Math.random;
  let n = 1;
  Math.random = () => (n = n * 16807 % 2147483647) / 2147483647;
  try { return Score.score(QuantizerCelebi.quantize(colors, 128))[0]; } finally { Math.random = random; }
}

/** Android's system_accent1/2/3 colours. `step` is Android's own number: 0 is white, 1000 is black. */
export function systemColors(seed) {
  const s = new SchemeTonalSpot(Hct.fromInt(seed), false, 0);
  const tone = step => step === 10 ? 99 : step === 50 ? 95 : 100 - step / 10;
  const pick = p => step => hexFromArgb(p.tone(tone(step)));
  return { a1: pick(s.primaryPalette), a2: pick(s.secondaryPalette), a3: pick(s.tertiaryPalette) };
}
export const mix = (a, b, t = .5) => "#" + mixRgb(rgb(a), rgb(b), t).map(v => Math.round(v).toString(16).padStart(2, "0")).join("").toUpperCase();

export const OPTIONS = ["Today", "Card only", "Card and keys", "Full Material You"];

/** Every colour the widget uses. The Roborock key is fixed in widget.js. Lightness stays close to today's, so only hue moves. */
export function palette(option, seed, dark) {
  const today = {
    card: dark ? "#1C1917" : "#E9E7E4", ring: dark ? "#0F0D0C" : "#BCBAB5", shadow: dark ? .525 : .255,
    rim: "#CCCAC5", face: ["#F1F0EE", "#FFFFFF"], pressed: "#DAD8D3", ink: "#292524",
    failFace: "#292524", failInk: "#FAF9F7", doneInk: "#9A3A0C", dot: "#F26A2A",
  };
  if (option === 0) return today;
  const { a1, a2, a3 } = systemColors(seed);
  const card = { ...today, card: dark ? a2(900) : a2(100), ring: dark ? mix(a2(900), "#000000") : mix(a2(200), a2(300)) };
  if (option === 1) return card;
  if (option === 2) return {
    ...card, rim: a2(200), face: [a2(50), a2(10)], pressed: mix(a2(100), a2(200)),
    ink: a2(900), failFace: a2(800), failInk: a2(50),
  };
  return {
    ...card, card: dark ? a1(900) : a1(100), ring: dark ? mix(a1(900), "#000000") : a1(300),
    rim: a1(200), face: [mix(a1(50), a1(100)), a1(50)], pressed: a1(200), ink: a1(900), failFace: a1(800), failInk: a1(50),
    doneInk: a3(700), dot: a3(500),
  };
}

const lum = hex => rgb(hex).map(v => (v /= 255) <= .04045 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4).reduce((t, v, i) => t + v * [.2126, .7152, .0722][i], 0);
export const contrast = (a, b) => { const [x, y] = [lum(a), lum(b)].sort((p, q) => q - p); return (x + .05) / (y + .05); };
/** How different two colours look, hue included (OKLab distance x100). */
export function difference(a, b) {
  const lab = hex => {
    const [r, g, b] = rgb(hex).map(v => (v /= 255) <= .04045 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4);
    const l = Math.cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b), m = Math.cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b), s = Math.cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b);
    return [.2104542553 * l + .793617785 * m - .0040720468 * s, 1.9779984951 * l - 2.428592205 * m + .4505937099 * s, .0259040371 * l + .7827717662 * m - .808675766 * s];
  };
  const [p, q] = [lab(a), lab(b)];
  return 100 * Math.hypot(...p.map((v, i) => v - q[i]));
}

/** Worst contrast in each state. `need` is WCAG AA: 4.5 for text, 3 for marks. */
export const CHECKS = [
  { id: "idle", label: "Idle: icon on key", need: 3, of: c => Math.min(...c.face.map(f => contrast(c.ink, f))) },
  { id: "sending", label: "Sending: text", need: 4.5, of: c => contrast(c.ink, c.pressed) },
  { id: "success", label: "Success: text", need: 4.5, of: c => Math.min(...c.face.map(f => contrast(c.doneInk, f))) },
  { id: "dot", label: "Success: dot", need: 3, of: c => Math.min(...c.face.map(f => contrast(c.dot, f))) },
  { id: "failure", label: "Failure: text", need: 4.5, of: c => contrast(c.failInk, c.failFace) },
  { id: "red", label: "Red key on card", need: 3, of: c => Math.min(contrast("#E90027", c.card), contrast("#C90022", c.card)) },
];
export { hexFromArgb, Hct };
