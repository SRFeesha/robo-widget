// npm run build:phone [file]: the same comparison with every widget already drawn, for viewers that don't run scripts.
import { writeFileSync } from "node:fs";
import { build } from "esbuild";

const out = process.argv[2] || new URL("../widget-dynamic-color-phone.html", import.meta.url);
const load = async file => import("data:text/javascript;base64," + Buffer.from((await build({ entryPoints: [new URL(file, import.meta.url).pathname], bundle: true, format: "esm", write: false })).outputFiles[0].contents).toString("base64"));
const { widget, SCENES } = await load("src/widget.js");
const { WALLPAPERS, OPTIONS, seedOf, palette } = await load("src/color.js");
const home = (wall, o, dark) => {
  const { sky, hills } = WALLPAPERS[wall], shade = dark ? "linear-gradient(#0009,#0009)," : "";
  const svg = widget(palette(o, seedOf(wall), dark), SCENES["One of each"], `${OPTIONS[o]}, ${wall}, ${dark ? "dark" : "light"}`);
  return `<div class="home" style="background:${shade}linear-gradient(${sky[0]},${sky[1]} 40%,${hills[1]} 75%,${hills[2]})">${svg.replace(/(\d+\.\d{3})\d+/g, "$1")}</div>`;
};
const set = wall => OPTIONS.map((name, o) => `<h3>${o}. ${name}</h3><div class="pair">${home(wall, o, false)}${home(wall, o, true)}</div>`).join("");
const fog = wall => wall === "Fog" ? " (gray falls back to blue)" : "";
const html = `<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Widget, dynamic color</title>
<style>body{margin:0;background:var(--background,#FAF9F7);color:var(--foreground,#292524);font:16px/1.5 var(--font-sans,Inter,system-ui,sans-serif)}p{margin:0 0 8px;color:var(--muted-foreground,#635950)}h2,summary{font-size:20px;font-weight:500;margin:20px 0 0}h3{font-size:16px;font-weight:500;margin:14px 0 6px}summary{cursor:pointer;padding:6px 0}.pair{display:grid;grid-template-columns:1fr 1fr}.home{padding:18px 8px}.home:first-child{border-radius:16px 0 0 16px}.home:last-child{border-radius:0 16px 16px 0}.widget{display:block;width:100%;max-width:226px;height:auto;margin:auto;font-family:Inter,system-ui,sans-serif}</style>
<body><p>Light on the left, dark on the right. Each widget shows one key sending, one sent and one failed.</p>
${Object.keys(WALLPAPERS).map((w, i) => i === 0 ? `<h2>${w} wallpaper</h2>${set(w)}` : `<details><summary>${w} wallpaper${fog(w)}</summary>${set(w)}</details>`).join("\n")}
</body></html>`;
writeFileSync(out, html);
console.log(`${Math.round(html.length / 1024)} KB`);
