// npm run check: is the port faithful, and does the contrast hold for any wallpaper colour?
import { execFileSync } from "node:child_process";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { build } from "esbuild";

const here = dirname(fileURLToPath(import.meta.url));
// Bundled first: the colour library's files can't be imported by Node directly.
const load = async file => import("data:text/javascript;base64," + Buffer.from((await build({ entryPoints: [join(here, file)], bundle: true, format: "esm", write: false })).outputFiles[0].contents).toString("base64"));
const { widget, SCENES } = await load("src/widget.js");
const { WALLPAPERS, OPTIONS, CHECKS, seedOf, palette, difference, hexFromArgb, Hct } = await load("src/color.js");

// 1. Today's colours must draw the same shapes as gen_tiles.py (which writes a file when imported, so run it in a temp folder).
const temp = mkdtempSync(join(tmpdir(), "tiles-"));
const python = `import sys,json;sys.path.insert(0,${JSON.stringify(join(here, ".."))});sys.dont_write_bytecode=True
from gen_tiles import grid,L,D
print(json.dumps([grid(c,st=s) for c in (L,D) for s in json.loads(sys.argv[1])]))`;
const scenes = Object.values(SCENES);
const theirs = JSON.parse(execFileSync("python3", ["-c", python, JSON.stringify(scenes)], { cwd: temp, maxBuffer: 1e8 }));
rmSync(temp, { recursive: true });
const ours = [false, true].flatMap(dark => scenes.map(s => widget(palette(0, 0, dark), s)));
// gen_buttons.py also writes a blank label on icon keys, which draws nothing.
const shapes = svg => (svg.replace(/<text[^>]*> <\/text>/g, "").match(/<(rect|circle|path|text|stop|g)\b[^>]*>[^<]*/g) || []).map(tag => tag
  .replace(/url\(#\w+?([fs])\)/g, "url($1)").replace(/-?\d*\.?\d+(e-?\d+)?/g, n => String(+(+n).toFixed(3))).trim()).sort(); // sorted: the dot is drawn a step earlier there, away from everything else
ours.forEach((svg, i) => {
  const [a, b] = [shapes(svg), shapes(theirs[i])];
  const at = a.findIndex((v, j) => v !== b[j]);
  if (a.length !== b.length || at >= 0) { console.error(`Scene ${i} differs from gen_tiles.py\n  ours   ${a[at]}\n  theirs ${b[at]}`); process.exitCode = 1; }
});
if (!process.exitCode) console.log(`Port matches gen_tiles.py in ${ours.length} pictures.`);

// 2. Contrast: the five wallpapers, then every hue.
const rows = (seeds, option) => seeds.flatMap(seed => [false, true].map(dark => palette(option, seed, dark)));
const five = Object.keys(WALLPAPERS).map(name => { const s = seedOf(name); console.log(`${name.padEnd(7)} seed ${hexFromArgb(s)}`); return s; });
const hues = Array.from({ length: 360 }, (_, h) => Hct.from(h, 48, 50).toInt());
for (const [title, seeds] of [["Worst of the five wallpapers", five], ["Worst of 360 hues", hues]]) {
  console.log(`\n${title}`);
  console.table(Object.fromEntries(OPTIONS.map((name, o) => [name, Object.fromEntries([
    ...CHECKS.map(k => { const v = Math.min(...rows(seeds, o).map(k.of)); return [`${k.id} (${k.need})`, v.toFixed(2) + (v < k.need ? " LOW" : "")]; }),
    ["done vs idle ink", Math.min(...rows(seeds, o).map(c => difference(c.doneInk, c.ink))).toFixed(1)],
    ["done dot vs red key", Math.min(...rows(seeds, o).map(c => difference(c.dot, "#E90027"))).toFixed(1)],
    ["sending vs idle face", Math.min(...rows(seeds, o).map(c => difference(c.pressed, c.face[0]))).toFixed(1)],
  ])])));
}
