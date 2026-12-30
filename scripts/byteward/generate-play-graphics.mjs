#!/usr/bin/env node
// Renders the Google Play icon and feature graphic into play/, from the same
// mark and wordmark as the app's own icons. The PNGs are committed; rerun this
// when marks.mjs or wordmark.json changes (from the repository root):
//
//   node scripts/byteward/generate-play-graphics.mjs
//
// Needs Playwright (require("playwright")) and its Chromium.

import { mkdirSync, readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

import { colors, portcullis } from "./marks.mjs";

const { chromium } = createRequire(import.meta.url)("playwright");
const here = dirname(fileURLToPath(import.meta.url));
const play = join(here, "..", "..", "play");
const wordmark = JSON.parse(readFileSync(join(here, "wordmark.json"), "utf8"));

const mark = (size) => {
  const [x, y, w, h] = portcullis.box;
  return `<svg viewBox="${x} ${y} ${w} ${h}" width="${size}" height="${size}"><path fill="${colors.accent}" d="${portcullis.path}"/></svg>`;
};
const word = (width) => {
  const [, , w, h] = wordmark.viewBox;
  return `<svg viewBox="${wordmark.viewBox.join(" ")}" width="${width}" height="${(width * h) / w}"><path fill="${colors.accent}" d="${wordmark.d}"/></svg>`;
};

// Play rounds the icon's corners itself. The mark takes the same share of the
// square as it does of the launcher icon: 52 of the 72 dp a launcher shows.
const GRAPHICS = [
  { path: "icon-512.png", width: 512, height: 512, body: mark(Math.round((512 * 52) / 72)) },
  { path: "listings/en-US/feature-graphic.png", width: 1024, height: 500, body: mark(220) + word(520) },
];

const browser = await chromium.launch();
try {
  for (const { path, width, height, body } of GRAPHICS) {
    const page = await browser.newPage({ viewport: { width, height }, deviceScaleFactor: 1 });
    await page.setContent(
      `<body style="margin:0;height:100vh;display:flex;align-items:center;justify-content:center;gap:56px;background:${colors.ink}">${body}</body>`,
    );
    mkdirSync(dirname(join(play, path)), { recursive: true });
    await page.screenshot({ path: join(play, path) });
    await page.close();
    console.log(`wrote play/${path} (${width}x${height})`);
  }
} finally {
  await browser.close();
}
