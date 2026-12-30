#!/usr/bin/env node
// Checks the Google Play listing kept in play/, or publishes it. Based on
// Travelmo's publish-play.mjs. No dependencies: the job that runs this holds
// the Play credential, so it runs nothing but this file.
//
//   node scripts/byteward/publish-play-listing.mjs --check
//   PLAY_SERVICE_ACCOUNT_JSON=... node scripts/byteward/publish-play-listing.mjs
//
// Publishing compares each language's texts and images with Play's, replaces
// only what differs, and commits once. On any failure the edit is deleted, so
// Play never sees half a listing.
import { createHash, createSign } from "node:crypto";
import { existsSync, readdirSync, readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

export const PACKAGE = "app.byteward";
export const PLAY_DIR = join(dirname(fileURLToPath(import.meta.url)), "..", "..", "play");
const API = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${PACKAGE}`;
const UPLOAD = `https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/${PACKAGE}`;

export const LIMITS = { title: 30, shortDescription: 80, fullDescription: 4000 };
const TEXTS = Object.keys(LIMITS);
const IMAGES = ["icon", "featureGraphic", "phoneScreenshots"];

/** Width and height from a PNG's header. */
export function pngSize(bytes, name) {
  const signature = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
  if (bytes.length < 24 || !bytes.subarray(0, 8).equals(signature)) throw new Error(`${name} is not a PNG`);
  return { width: bytes.readUInt32BE(16), height: bytes.readUInt32BE(20) };
}

/** Reads every language under play/listings. Each image type is a list. */
export function readListings(playDir = PLAY_DIR) {
  const text = (path) => (existsSync(path) ? readFileSync(path, "utf8").trim() : "");
  const images = (paths) =>
    paths.filter(existsSync).map((path) => {
      const bytes = readFileSync(path);
      const name = path.slice(playDir.length + 1);
      return { name, bytes, ...pngSize(bytes, name) };
    });
  return readdirSync(join(playDir, "listings")).map((language) => {
    const dir = join(playDir, "listings", language);
    const shots = join(dir, "phone-screenshots");
    return {
      language,
      title: text(join(dir, "title.txt")),
      shortDescription: text(join(dir, "short-description.txt")),
      fullDescription: text(join(dir, "full-description.txt")),
      icon: images([join(playDir, "icon-512.png")]),
      featureGraphic: images([join(dir, "feature-graphic.png")]),
      phoneScreenshots: images(existsSync(shots) ? readdirSync(shots).sort().map((f) => join(shots, f)) : []),
    };
  });
}

/** Everything Play would refuse, as sentences. Screenshots may be left out until there are some. */
export function problems(listing) {
  const out = [];
  const say = (message) => out.push(`${listing.language}: ${message}`);
  for (const key of TEXTS) {
    const length = [...listing[key]].length;
    if (length === 0) say(`${key} is missing`);
    if (length > LIMITS[key]) say(`${key} is ${length} characters; Play allows ${LIMITS[key]}`);
  }
  for (const [key, width, height] of [["icon", 512, 512], ["featureGraphic", 1024, 500]]) {
    const [image] = listing[key];
    if (!image) say(`${key} is missing`);
    else if (image.width !== width || image.height !== height) {
      say(`${key} is ${image.width}x${image.height}; Play wants ${width}x${height}`);
    }
  }
  const shots = listing.phoneScreenshots;
  if (shots.length === 1 || shots.length > 8) say(`${shots.length} phone screenshots; Play wants 2 to 8`);
  for (const { name, width, height } of shots) {
    const [short, long] = [Math.min(width, height), Math.max(width, height)];
    if (short < 320 || long > 3840 || long > 2 * short) {
      say(`${name} is ${width}x${height}; Play wants sides of 320 to 3840, the long one at most twice the short`);
    }
  }
  return out;
}

const sha256 = (bytes) => createHash("sha256").update(bytes).digest("hex");

/**
 * Makes Play's listings match, through `call(method, url, body, type)`, which
 * resolves to the parsed answer, or undefined for 404. Returns whether
 * anything changed.
 */
export async function publish(listings, call, log = console.log) {
  const { id } = await call("POST", `${API}/edits`, {});
  const edit = `${API}/edits/${id}`;
  try {
    const details = await call("GET", `${edit}/details`);
    const main = details?.defaultLanguage;
    if (main && !listings.some((l) => l.language === main)) {
      log(`::warning::Play's default language is ${main}, which play/listings doesn't have, so most people won't see this listing.`);
    }
    let changed = false;
    for (const listing of listings) {
      const url = `${edit}/listings/${listing.language}`;
      const updated = [];
      const theirs = await call("GET", url);
      if (!theirs || TEXTS.some((key) => (theirs[key] ?? "").trim() !== listing[key])) {
        const texts = Object.fromEntries(TEXTS.map((key) => [key, listing[key]]));
        // PATCH, so that a promo video set in Play Console survives.
        await call(theirs ? "PATCH" : "PUT", url, { language: listing.language, ...texts });
        updated.push("texts");
      }
      for (const type of IMAGES) {
        // Nothing here means nothing to say about it: keep what Play has.
        if (listing[type].length === 0) continue;
        const onPlay = ((await call("GET", `${url}/${type}`))?.images ?? []).map((i) => i.sha256);
        if (onPlay.join() === listing[type].map((i) => sha256(i.bytes)).join()) continue;
        await call("DELETE", `${url}/${type}`);
        for (const image of listing[type]) {
          await call("POST", `${UPLOAD}/edits/${id}/listings/${listing.language}/${type}?uploadType=media`, image.bytes, "image/png");
        }
        updated.push(type);
      }
      log(`${listing.language}: ${updated.length ? `updated ${updated.join(", ")}` : "already matches Play"}`);
      changed ||= updated.length > 0;
    }
    if (changed) await call("POST", `${edit}:commit`);
    else await call("DELETE", edit);
    log(changed ? "Committed" : "Nothing to commit");
    return changed;
  } catch (error) {
    log(`Publishing failed; deleting edit ${id}`);
    await call("DELETE", edit).catch((cleanup) => log(`Couldn't delete edit ${id}: ${cleanup.message}`));
    throw error;
  }
}

/** A `call` for publish() that signs in as the service account. */
async function signIn(key) {
  const now = Math.floor(Date.now() / 1000);
  const encode = (value) => Buffer.from(JSON.stringify(value)).toString("base64url");
  const scope = "https://www.googleapis.com/auth/androidpublisher";
  const claims = { iss: key.client_email, scope, aud: key.token_uri, iat: now, exp: now + 3600 };
  const unsigned = `${encode({ alg: "RS256", typ: "JWT" })}.${encode(claims)}`;
  const signature = createSign("RSA-SHA256").update(unsigned).sign(key.private_key).toString("base64url");
  const response = await fetch(key.token_uri, {
    method: "POST",
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: `${unsigned}.${signature}`,
    }),
  });
  if (!response.ok) throw new Error(`Google refused the service account's key: ${response.status}`);
  const { access_token: token } = await response.json();
  return async (method, url, body, type = "application/json") => {
    const answer = await fetch(url, {
      method,
      headers: { authorization: `Bearer ${token}`, ...(body && { "content-type": type }) },
      body: type === "application/json" ? body && JSON.stringify(body) : body,
    });
    if (answer.status === 404 && method === "GET") return undefined;
    const text = await answer.text();
    if (!answer.ok) {
      const hint = answer.status === 403 ? " (does the service account have \"Manage store presence\" in Play Console?)" : "";
      throw new Error(`${method} ${url.replace(/^.*\/applications\//, "")}: ${answer.status}${hint} ${text}`);
    }
    return text ? JSON.parse(text) : {};
  };
}

async function main() {
  const listings = readListings();
  const found = listings.flatMap(problems);
  for (const problem of found) console.error(`::error::${problem}`);
  if (found.length > 0) throw new Error(`${found.length} problem(s) with the listing`);
  console.log(`${listings.map((l) => l.language).join(", ")}: ready for Play`);
  if (process.argv.includes("--check")) return;
  if (!process.env.PLAY_SERVICE_ACCOUNT_JSON) {
    console.log("::warning::Not published: the production environment has no PLAY_SERVICE_ACCOUNT_JSON secret. See docs/byteward-releases.md.");
    return;
  }
  await publish(listings, await signIn(JSON.parse(process.env.PLAY_SERVICE_ACCOUNT_JSON)));
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  main().catch((error) => {
    console.error(`::error::${error.message}`);
    process.exitCode = 1;
  });
}
