// node --test scripts/byteward/publish-play-listing.test.mjs
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { test } from "node:test";

import { pngSize, problems, publish } from "./publish-play-listing.mjs";

const image = (name, width, height) => ({ name, width, height, bytes: Buffer.from(name) });
const listing = (changes) => ({
  language: "en-US",
  title: "Byteward",
  shortDescription: "Short",
  fullDescription: "Full",
  icon: [image("icon", 512, 512)],
  featureGraphic: [image("feature", 1024, 500)],
  phoneScreenshots: [],
  ...changes,
});
const hash = (name) => ({ sha256: createHash("sha256").update(name).digest("hex") });

/** Stands in for Play: answers GETs from `state` and records everything else. */
function play(state, failOn) {
  const calls = [];
  const call = async (method, url, body) => {
    const path = url.replace(/^.*\/applications\/app\.byteward\//, "").replace(/\?.*/, "");
    if (method === "GET") return state[path];
    calls.push(`${method} ${path}`);
    if (`${method} ${path}` === failOn) throw new Error("refused");
    return path === "edits" ? { id: "1" } : (body ?? {});
  };
  return { call, calls };
}
const matching = {
  "edits/1/details": { defaultLanguage: "en-US" },
  "edits/1/listings/en-US": { title: "Byteward", shortDescription: "Short", fullDescription: "Full" },
  "edits/1/listings/en-US/icon": { images: [hash("icon")] },
  "edits/1/listings/en-US/featureGraphic": { images: [hash("feature")] },
  "edits/1/listings/en-US/phoneScreenshots": { images: [hash("added by hand")] },
};
const quiet = () => {};

test("reads a PNG's size and refuses anything else", () => {
  const png = Buffer.alloc(24);
  Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]).copy(png);
  png.writeUInt32BE(512, 16);
  png.writeUInt32BE(500, 20);
  assert.deepEqual(pngSize(png, "x.png"), { width: 512, height: 500 });
  assert.throws(() => pngSize(Buffer.alloc(24), "x.png"), /x.png is not a PNG/);
});

test("accepts a listing within Play's limits, with or without screenshots", () => {
  assert.deepEqual(problems(listing()), []);
  const phoneScreenshots = [image("1", 1080, 2160), image("2", 1080, 1920)];
  assert.deepEqual(problems(listing({ phoneScreenshots })), []);
});

test("names everything Play would refuse", () => {
  const bad = listing({
    title: "é".repeat(31),
    shortDescription: "",
    icon: [image("icon", 256, 256)],
    featureGraphic: [],
    phoneScreenshots: [image("tall", 1080, 2400)],
  });
  assert.equal(problems(bad).length, 6);
});

test("fills in an empty listing and commits", async () => {
  const { call, calls } = play({});
  assert.equal(await publish([listing()], call, quiet), true);
  assert.ok(calls.includes("PUT edits/1/listings/en-US"));
  assert.ok(calls.includes("POST edits/1/listings/en-US/icon"));
  assert.ok(calls.includes("POST edits/1/listings/en-US/featureGraphic"));
  assert.equal(calls.at(-1), "POST edits/1:commit");
});

test("commits nothing when Play already matches, and keeps screenshots added by hand", async () => {
  const { call, calls } = play(matching);
  assert.equal(await publish([listing()], call, quiet), false);
  assert.deepEqual(calls, ["POST edits", "DELETE edits/1"]);
});

test("replaces only what changed", async () => {
  const { call, calls } = play(matching);
  await publish([listing({ icon: [image("new icon", 512, 512)] })], call, quiet);
  assert.deepEqual(calls, [
    "POST edits",
    "DELETE edits/1/listings/en-US/icon",
    "POST edits/1/listings/en-US/icon",
    "POST edits/1:commit",
  ]);
});

test("deletes the edit when Play refuses something", async () => {
  const { call, calls } = play({}, "POST edits/1/listings/en-US/icon");
  await assert.rejects(publish([listing()], call, quiet), /refused/);
  assert.equal(calls.at(-1), "DELETE edits/1");
  assert.ok(!calls.includes("POST edits/1:commit"));
});

test("warns when Play shows a language this doesn't have", async () => {
  const lines = [];
  const { call } = play({ ...matching, "edits/1/details": { defaultLanguage: "en-GB" } });
  await publish([listing()], call, (line) => lines.push(line));
  assert.match(lines[0], /default language is en-GB/);
});
