import { createDialKit, createDialRoot } from "dialkit/vanilla";
import { widget, SCENES } from "./widget.js";
import { WALLPAPERS, OPTIONS, CHECKS, paintWallpaper, seedOf, palette, hexFromArgb } from "./color.js";

const NOTES = [
  "Fixed stone and off-white, as built.",
  "The card takes the wallpaper's hue. Keys and status stay as they are.",
  "Keys get a soft tint too. Orange still marks what just happened.",
  "Stronger tint, and the status color comes from the wallpaper as well.",
];
const names = Object.keys(WALLPAPERS), STATES = ["All idle", "All sending", "All success", "All failed"];
const seeds = Object.fromEntries(names.map(n => [n, seedOf(n)]));
const pictures = Object.fromEntries(names.map(n => {
  const canvas = Object.assign(document.createElement("canvas"), { width: 480, height: 480 });
  canvas.getContext("2d").putImageData(new ImageData(paintWallpaper(n, 480, 480), 480, 480), 0, 0);
  return [n, `url(${canvas.toDataURL("image/jpeg", .92)})`];
}));
const $ = id => document.getElementById(id);

const COMPARE = "Compare all", CURRENT = "This wallpaper";
const dial = createDialKit("Dynamic color", {
  option: { type: "select", options: [COMPARE, ...OPTIONS], default: COMPARE },
  wallpaper: { type: "select", options: names, default: "Sea" },
  mode: { type: "select", options: ["Light and dark", "Light", "Dark"], default: "Light and dark" },
  keys: { type: "select", options: Object.keys(SCENES), default: "One of each" },
  colorsFrom: { type: "select", options: [CURRENT, ...names], default: CURRENT },
  compareAll: { type: "action", label: "Compare all" },
  copyValues: { type: "action", label: "Copy values" },
  reset: { type: "action", label: "Reset" },
}, {
  id: "roborock-widget-dynamic-color",
  persist: true,
  onAction: path => {
    if (path === "compareAll") dial.setValue("option", COMPARE);
    if (path === "reset") dial.resetValues();
    if (path === "copyValues") navigator.clipboard.writeText(JSON.stringify(copyable(), null, 2));
  },
});
createDialRoot({ theme: "light", position: "top-right", productionEnabled: true });

function copyable() {
  const { compareAll, copyValues, reset, ...v } = dial.getValues(), from = v.colorsFrom === CURRENT ? v.wallpaper : v.colorsFrom;
  const picked = v.option === COMPARE ? OPTIONS : [v.option];
  return { ...v, seed: hexFromArgb(seeds[from]), colors: Object.fromEntries(picked.map(o => [o, { light: palette(OPTIONS.indexOf(o), seeds[from], false), dark: palette(OPTIONS.indexOf(o), seeds[from], true) }])) };
}
const modes = v => v.mode === "Light" ? [false] : v.mode === "Dark" ? [true] : [false, true];
const home = (wall, option, dark, scene, from = wall) =>
  `<div class="home${dark ? " dark" : ""}" style='background-image:${pictures[wall]}'>${widget(palette(option, seeds[from], dark), SCENES[scene], `${OPTIONS[option]}, ${wall} wallpaper, ${dark ? "dark" : "light"}, ${scene.toLowerCase()}`)}</div>`;

function render(v) {
  const fromOf = wall => v.colorsFrom === CURRENT ? wall : v.colorsFrom;
  const pair = (wall, o) => modes(v).map(dark => home(wall, o, dark, v.keys, fromOf(wall))).join("");
  if (v.option === COMPARE) {
    $("stage").innerHTML = `<div class="options">${OPTIONS.map((name, o) => `<article><h3>${o}. ${name}</h3><p>${NOTES[o]}</p><div>${pair(v.wallpaper, o)}</div></article>`).join("")}</div>`;
  } else {
    const o = OPTIONS.indexOf(v.option);
    $("stage").innerHTML = `<div class="one"><h3>${o}. ${v.option}</h3><p>${NOTES[o]}</p><div class="walls">${names.map(n => `<figure><div>${pair(n, o)}</div><figcaption><span class="swatch" style="background:${hexFromArgb(seeds[n])}"></span>${n}${n === "Fog" ? ": gray falls back to blue" : ""}</figcaption></figure>`).join("")}</div></div>`;
  }
  const dark = v.mode === "Dark";
  $("states-note").textContent = `${v.wallpaper} wallpaper, ${dark ? "dark" : "light"}. Follows the panel.`;
  $("states").innerHTML = `<div class="state-row head"><span></span>${STATES.map(s => `<span>${s.slice(4)[0].toUpperCase() + s.slice(5)}</span>`).join("")}</div>` +
    OPTIONS.map((name, o) => `<div class="state-row"><h3>${o}. ${name}</h3>${STATES.map(s => home(v.wallpaper, o, dark, s, fromOf(v.wallpaper))).join("")}</div>`).join("");
}

// The weakest result across all five wallpapers, light and dark.
$("contrast-note").textContent = "Weakest result across the five wallpapers, light and dark. Text needs 4.5, marks need 3.";
$("contrast").innerHTML = `<thead><tr><th scope="col">State</th><th scope="col">Needs</th>${OPTIONS.map(o => `<th scope="col">${o}</th>`).join("")}</tr></thead><tbody>${CHECKS.map(k => `<tr><th scope="row">${k.label}</th><td>${k.need}</td>${OPTIONS.map((_, o) => {
  const worst = Math.min(...names.flatMap(n => [false, true].map(d => k.of(palette(o, seeds[n], d)))));
  return `<td${worst < k.need ? ' class="low"' : ""}>${(Math.floor(worst * 10) / 10).toFixed(1)}</td>`;
}).join("")}</tr>`).join("")}</tbody>`;

dial.subscribe(render);
// 0 to 3 pick an option, A compares them. Typing in the panel is left alone.
addEventListener("keydown", e => {
  if (e.metaKey || e.ctrlKey || e.altKey || e.composedPath()[0].closest?.("input, textarea, [contenteditable], [role=listbox]")) return;
  if (/^[0-3]$/.test(e.key)) dial.setValue("option", OPTIONS[+e.key]);
  if (e.key.toLowerCase() === "a") dial.setValue("option", COMPARE);
});
