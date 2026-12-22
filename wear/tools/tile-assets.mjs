// Renders the raster assets of the Wear tile (RobbieTileService) into res/drawable-nodpi.
//
//   PLAYWRIGHT_CORE=/path/to/playwright-core/index.mjs ROBOTO=/path/to/Roboto-Regular.ttf \
//     node wear/tools/tile-assets.mjs
//
// ROBOTO is optional and only affects the text in the picker preview. tileGeometry() and
// statusLines() mirror TileGeometry.kt: change both together.
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const CYAN = '#16C7D9';
const RED = '#E5484D';
const NAVY = '#0B1638';

// The mic and smartphone paths are Lucide (ISC).
const MIC = `<path d="M12 2a3 3 0 0 0-3 3v7a3 3 0 0 0 6 0V5a3 3 0 0 0-3-3Z"/>
  <path d="M19 10v2a7 7 0 0 1-14 0v-2"/><path d="M12 19v3"/>`;
const PHONE = `<rect width="14" height="20" x="5" y="2" rx="2" ry="2"/><path d="M12 18h.01"/>`;

const lucide = (body, color, x, y, size, width) =>
  `<g transform="translate(${x} ${y}) scale(${size / 24})" fill="none" stroke="${color}"
     stroke-width="${width}" stroke-linecap="round" stroke-linejoin="round">${body}</g>`;

/** The disc, its orbit and the three kind nodes, on a 112x112 canvas (112 = nominal dp). */
export function orbitSvg(recording) {
  const accent = recording ? RED : CYAN;
  const halo = recording ? 'halo-recording' : 'halo-idle'; // unique when both are on one page
  const at = (deg) => [56 + 50 * Math.cos((deg * Math.PI) / 180), 56 + 50 * Math.sin((deg * Math.PI) / 180)];
  const [hx, hy] = at(-38);
  const [cx, cy] = at(82);
  const [ex, ey] = at(202);
  const hexagon = [-90, -30, 30, 90, 150, 210]
    .map((a) => `${hx + 6.4 * Math.cos((a * Math.PI) / 180)},${hy + 6.4 * Math.sin((a * Math.PI) / 180)}`)
    .join(' ');
  const glyph = recording
    ? '<rect x="43" y="43" width="26" height="26" rx="5" fill="#FFFFFF"/>'
    : lucide(MIC, NAVY, 35, 35, 42, 2.3);
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 112 112" width="100%" height="100%">
  <defs><radialGradient id="${halo}" cx="56" cy="56" r="56" gradientUnits="userSpaceOnUse">
    <stop offset="0.72" stop-color="${recording ? '#66182A' : '#163A66'}"/>
    <stop offset="1" stop-color="${recording ? '#3A0D18' : NAVY}" stop-opacity="0"/>
  </radialGradient></defs>
  <circle cx="56" cy="56" r="56" fill="url(#${halo})"/>
  <circle cx="56" cy="56" r="50" fill="none" stroke="${accent}" stroke-width="1.6"
    stroke-opacity="${recording ? 0.95 : 0.65}"/>
  <circle cx="56" cy="56" r="41" fill="${accent}"/>
  ${glyph}
  <g stroke="#000000" stroke-width="3.2" stroke-linejoin="round" paint-order="stroke">
    <polygon points="${hexagon}" fill="#4FB35A"/>
    <rect x="${cx - 5.4}" y="${cy - 5.4}" width="10.8" height="10.8" rx="2.8" fill="#3D9BE0"/>
    <circle cx="${ex}" cy="${ey}" r="5.8" fill="#D474A8"/>
  </g>
</svg>`;
}

export function tileGeometry(screen, fontScale) {
  const scale = Math.min(Math.max(fontScale, 0.8), 1.3);
  const large = scale > 1.1;
  const ring = Math.min(Math.max(screen * (large ? 0.53 : 0.585), 110), 134);
  const ringTop = screen * (large ? 0.45 : 0.465) - ring / 2;
  const titleHeight = 14 * 1.25 * scale;
  return {
    scale,
    large,
    ring,
    ringTop,
    titleTop: ringTop - titleHeight,
    titleHeight,
    statusTop: ringTop + ring + (large ? 0 : 2),
    statusSp: screen < 210 ? 12 : 13,
  };
}

/** One tile as HTML, at 1 CSS px per dp. */
export function tileHtml({ screen, fontScale = 1, recording = false, pending = 0 }) {
  const g = tileGeometry(screen, fontScale);
  let status = recording ? 'Recording…\ntap to stop' : 'Tap to record';
  if (!recording && pending > 0) status = `${pending} waiting${g.large ? '\n' : ' '}for phone`;
  const icon = !recording && pending > 0
    ? `<svg width="13" height="13" viewBox="0 0 13 13" style="flex:none;margin-right:3px">${lucide(PHONE, CYAN, 0, 0, 13, 2.2)}</svg>`
    : '';
  const box = 'position:absolute;left:0;right:0;display:flex;justify-content:center;text-align:center;';
  const sp = g.statusSp * g.scale;
  return `<div style="position:relative;width:${screen}px;height:${screen}px;border-radius:50%;background:#000;
    overflow:hidden;font-family:Roboto,sans-serif">
  <div style="${box}top:${g.titleTop}px;font-size:${14 * g.scale}px;line-height:${g.titleHeight}px;
    font-weight:700;color:#F7FAFC">Robbie</div>
  <div style="position:absolute;left:${(screen - g.ring) / 2}px;top:${g.ringTop}px;width:${g.ring}px;
    height:${g.ring}px">${orbitSvg(recording)}</div>
  <div style="${box}top:${g.statusTop}px;align-items:center;font-size:${sp}px;line-height:${sp * 1.25}px;
    font-weight:500;color:${recording ? '#FFFFFF' : '#C3CEE3'}">${icon}<span style="white-space:pre">${status}</span></div>
</div>`;
}

export async function renderPng(browser, html, size, scale, out) {
  const font = process.env.ROBOTO
    ? `@font-face{font-family:Roboto;src:url(data:font/ttf;base64,${readFileSync(process.env.ROBOTO, 'base64')})}`
    : '';
  const page = await browser.newPage({ viewport: { width: size, height: size }, deviceScaleFactor: scale });
  await page.setContent(`<style>${font}html,body{margin:0;background:transparent}svg{display:block}</style>${html}`);
  await page.evaluate(() => document.fonts.ready);
  writeFileSync(out, await page.screenshot({ omitBackground: true }));
  await page.close();
}

async function main() {
  if (!process.env.PLAYWRIGHT_CORE) throw new Error('Set PLAYWRIGHT_CORE to playwright-core/index.mjs');
  const { chromium } = await import(pathToFileURL(process.env.PLAYWRIGHT_CORE).href);
  const res = join(dirname(fileURLToPath(import.meta.url)), '../src/main/res/drawable-nodpi');
  mkdirSync(res, { recursive: true });
  const browser = await chromium.launch();
  const square = (size, body) => `<div style="width:${size}px;height:${size}px">${body}</div>`;
  await renderPng(browser, square(320, orbitSvg(false)), 320, 1, join(res, 'tile_orbit_idle.png'));
  await renderPng(browser, square(320, orbitSvg(true)), 320, 1, join(res, 'tile_orbit_recording.png'));
  const phone = `<svg width="48" height="48" viewBox="0 0 48 48">${lucide(PHONE, CYAN, 0, 0, 48, 2.2)}</svg>`;
  await renderPng(browser, square(48, phone), 48, 1, join(res, 'tile_phone.png'));
  // The picker preview is the idle tile on a 225 dp screen at 2x: 450 px.
  await renderPng(browser, tileHtml({ screen: 225 }), 225, 2, join(res, 'tile_preview.png'));
  await browser.close();
}

if (process.argv[1] === fileURLToPath(import.meta.url)) await main();
