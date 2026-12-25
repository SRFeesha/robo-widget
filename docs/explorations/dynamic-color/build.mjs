// npm run build: one HTML file that opens without a server.
import { readFileSync, writeFileSync } from "node:fs";
import { build } from "esbuild";

process.chdir(import.meta.dirname);
const bundle = async entry => (await build({ entryPoints: [entry], bundle: true, minify: true, format: "iife", write: false, legalComments: "eof", outdir: "out" })).outputFiles[0].text;
const [js, css] = await Promise.all([bundle("src/page.js"), bundle("src/page.css")]);
const html = readFileSync("src/page.html", "utf8")
  .replace("/*css*/", () => css.replaceAll("</style", "<\\/style"))
  .replace("/*js*/", () => js.replaceAll("</script", "<\\/script"));
writeFileSync("../widget-dynamic-color.html", html);
console.log(`widget-dynamic-color.html, ${Math.round(html.length / 1024)} KB`);
