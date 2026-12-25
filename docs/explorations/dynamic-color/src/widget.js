// The default widget, 226x176dp. A port of tile() and grid() in ../gen_tiles.py and key() in ../gen_buttons.py:
// same geometry, but every colour comes from the palette `c`. check.mjs compares the two with today's colours.
const PLAY_PAUSE = '<path d="M2.6 6.5c0-1.5 1.6-2.4 2.9-1.6l5 3.3c1.2.8 1.2 2.7 0 3.5l-5 3.3c-1.3.8-2.9-.1-2.9-1.6z"/><path d="M14.4 5v10M18.2 5v10" stroke-width="2.5"/>';
const DOCK = '<path d="M3.6 9.7c0-.9.4-1.7 1.1-2.2l3.6-2.8c1-.8 2.4-.8 3.4 0l3.6 2.8c.7.5 1.1 1.3 1.1 2.2v3.7c0 1.6-1.2 2.8-2.8 2.8H6.4c-1.6 0-2.8-1.2-2.8-2.8z"/>';
const LOGO = "M1485 3839 c-91 -89 -165 -165 -165 -170 0 -5 414 -9 943 -9 l942 -1 -171 -167 c-166 -163 -679 -662 -959 -932 -183 -177 -388 -376 -979 -951 -93 -90 -181 -175 -194 -189 -89 -91 -58 -235 61 -285 56 -23 3138 -23 3194 0 119 50 150 194 61 285 -13 14 -266 264 -563 555 -296 292 -550 542 -563 558 -36 38 -34 39 -170 -96 l-123 -122 153 -150 c84 -82 275 -270 424 -417 l272 -268 -1087 0 -1086 0 145 142 c136 134 241 236 620 603 85 83 236 229 335 325 99 96 313 303 475 460 162 157 365 353 450 436 85 83 181 175 214 205 115 107 130 217 39 300 -54 50 -33 49 -1099 49 l-1004 0 -165 -161z";
const EMOJI = { Corridor: "🚪", Upstairs: "⬆️", Bathroom: "🚽", Kitchen: "🧑🏻‍🍳" };
const W = 226, H = 176, M = 11, GAP = 5, SPLIT = 9, R = 14, ICON = 26, FS = 10;
let ids = 0;

function key(c, x, y, w, h, name, [state, text] = []) {
  const u = `k${++ids}`, red = name === "logo", down = state === "down", bad = state === "bad";
  const words = text ? text.split("|") : [];
  const press = down ? 1.5 : 0, lift = words.length ? (words.length === 1 ? 8 : 13) : 0;
  const face = bad ? c.failFace : down ? c.pressed : `url(#${u}f)`, ink = bad ? c.failInk : c.ink;
  const [top, bottom] = red ? ["#E90027", "#C90022"] : c.face;
  const cx = x + w / 2, cy = y + h / 2;
  let o = `<defs><linearGradient id="${u}f" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${top}"/><stop offset="1" stop-color="${bottom}"/></linearGradient><filter id="${u}s" x="-20%" y="-20%" width="140%" height="160%"><feGaussianBlur stdDeviation="2"/></filter></defs>
<rect x="${x + 1}" y="${y + 2.5}" width="${w - 2}" height="${h - 1}" rx="${R}" fill="#191612" opacity="${c.shadow}" filter="url(#${u}s)"/><rect x="${x - .75}" y="${y - .75}" width="${w + 1.5}" height="${h + 1.5}" rx="${R + .75}" fill="${c.ring}"/><rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${R}" fill="${c.rim}"/><rect x="${x + 2}" y="${y + 2 + press}" width="${w - 4}" height="${h - 4 - press}" rx="${R - 2}" fill="${face}"/>`;
  if (EMOJI[name]) o += `<text x="${cx}" y="${cy - lift + ICON * .36 + press}" text-anchor="middle" font-size="${ICON}">${EMOJI[name]}</text>`;
  else if (red) o += `<g transform="translate(${cx} ${cy}) scale(${ICON * 1.05 / 343 * .95}) translate(-256.5 -256) translate(0 512) scale(.1 -.1)"><path d="${LOGO}" fill="#fff"/></g>`;
  else o += `<g transform="translate(${cx - ICON / 2} ${cy + press - lift - ICON / 2}) scale(${ICON / 20})" fill="none" stroke="${ink}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">${name === "dock" ? DOCK : PLAY_PAUSE}</g>`;
  words.forEach((t, i) => { o += `<text x="${cx}" y="${cy - lift + ICON * .5 + FS * 1.25 + i * FS * 1.15}" text-anchor="middle" font-size="${FS}" font-weight="500" fill="${state === "lit" ? c.doneInk : ink}">${t}</text>`; });
  if (state === "lit") o += `<circle cx="${x + w - 9}" cy="${y + 9}" r="3" fill="${c.dot}"/>`;
  return o;
}

export function widget(c, states = {}, label = "Widget") {
  const th = (H - 2 * M - SPLIT) / 2, col = (W - 2 * M - 3 * GAP) / 4;
  let o = "";
  for (const [k, i, n] of [["logo", 0, 1], ["toggle", 1, 2], ["dock", 3, 1]]) o += key(c, M + i * (col + GAP), M, col * n + GAP * (n - 1), th, k, states[k]);
  Object.keys(EMOJI).forEach((k, i) => { o += key(c, M + i * (col + GAP), M + th + SPLIT, col, th, k, states[k]); });
  return `<svg class="widget" role="img" aria-label="${label}" viewBox="0 0 ${W} ${H}"><rect width="${W}" height="${H}" rx="28" fill="${c.card}"/>${o}</svg>`;
}

export const SCENES = {
  "One of each": { toggle: ["down", "Pausing"], Corridor: ["lit", "Sent"], Kitchen: ["bad", "Check|vacuum"] },
  "All idle": {},
  "All sending": { toggle: ["down", "Pausing"], dock: ["down", "Docking"], Corridor: ["down", "Sending"], Upstairs: ["down", "Sending"], Bathroom: ["down", "Sending"], Kitchen: ["down", "Sending"] },
  "All success": { toggle: ["lit", "Paused"], dock: ["lit", "Docking"], Corridor: ["lit", "Sent"], Upstairs: ["lit", "Sent"], Bathroom: ["lit", "Sent"], Kitchen: ["lit", "Sent"] },
  "All failed": { toggle: ["bad", "Nothing running"], dock: ["bad", "Check|vacuum"], Corridor: ["bad", "No|internet"], Upstairs: ["bad", "Check|vacuum"], Bathroom: ["bad", "Log in|again"], Kitchen: ["bad", "Check|vacuum"] },
};
