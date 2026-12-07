/**
 * Generate the built-in block art with "node tools/VillageFurniture.mjs" (Node 22+).
 * Units are sixteenths of a block. Village Square coordinates have their origin
 * on the ground, +Z toward the viewer. The export rotates the fronts north,
 * except for seats whose FACING points to the backrest.
 */
import { mkdirSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, resolve } from "node:path";
import { deflateSync, crc32 } from "node:zlib";

const assets = resolve(dirname(fileURLToPath(import.meta.url)), "../src/main/resources/assets/townsfolk");
const write = (file, data) => {
  const path = resolve(assets, file);
  mkdirSync(dirname(path), { recursive: true });
  writeFileSync(path, data);
};
const json = (file, data) => write(file + ".json", JSON.stringify(data, null, 2) + "\n");
const { abs, min, max, sin, cos, floor, round, PI } = Math;
const clay = 0xc55d39,
  berry = 0xaf3431,
  rose = 0xe87279,
  oak = 0xae703b,
  pine = 0x774527,
  walnut = 0x4c2b21,
  bark = 0x352125,
  honey = 0xd79c54,
  wheat = 0xf2bd4b,
  brass = 0xcb8630,
  gold = 0xffd66b,
  bone = 0xffe6af,
  linen = 0xfff0cc,
  jade = 0x116c69,
  teal = 0x218d88,
  sea = 0x45b2a1,
  iron = 0x41404a,
  stone = 0x908679,
  slate = 0x525663,
  cream = 0xd9c699,
  sage = 0x67863b,
  leaf = 0x395932,
  mint = 0x94b94e,
  ink = 0x243546,
  glow = 0xffca51;
let boxes = [],
  origin = [0, 0, 0];
function at(x, y, z, draw) {
  let old = origin;
  origin = [old[0] + x, old[1] + y, old[2] + z];
  draw();
  origin = old;
}
function b(x, y, z, w, h, d, c, t = 0) {
  boxes.push([x + origin[0], y + origin[1], z + origin[2], w, h, d, c, t]);
}
const wood = (x, y, z, w, h, d, c = oak) => b(x, y, z, w, h, d, c, h > max(w, d) ? 2 : 1);
function hash(x, y, z) {
  let a = (Math.imul(x, 119283) + Math.imul(y, 206369) + Math.imul(z, 4217)) | 0;
  a = Math.imul(a ^ (a >>> 11), 1739451013);
  return ((a ^ (a >>> 15)) & 255) / 255;
}
const icons = {
  wheat: ["......1", ".1...31", ".31.13.", "..313..", "1..2.31", "31.231.", ".3121..", "...2..."],
  loaf: ["..111..", ".12121.", "1212121", "1222221", ".33333."],
  bell: ["...2...", "..111..", ".12131.", ".12131.", ".11131.", "2222222", "...3..."],
  star: ["...1...", "..121..", "1112111", ".12221.", "..212..", ".21.12.", "11...11"],
  flower: ["..11...", ".11441.", "331441.", "3111133", ".13443.", "..22...", "..2.22.", "..222..", "..2...."],
  mug: ["..1.1..", ".1.1...", "..1.1..", "22222..", "3121333", "31213.3", "3121333", ".333..."],
  apple: ["....22.", "...32..", ".11.11.", "1411111", "1111111", "1111131", ".11331.", "..1.1.."],
  bag: ["..222..", "...3...", "..111..", ".11212.", "1121211", "1112111", ".33333."],
  candle: ["...1...", "..121..", "...1...", "..444..", "..424..", "..444..", "..444..", ".33333."],
  egg: ["...1...", "..111..", ".12221.", ".44144.", "1122211", "1224221", "1144411", ".11111."],
  tree: ["...1...", "..212..", ".22222.", "..222..", ".24212.", "2222222", "...3..."],
};
function badge(type, x, y, z, sz = 1, cl = [wheat, gold, brass, linen]) {
  const lines = icons[type];
  for (let j = 0; j < lines.length; j++)
    for (let i = 0; i < lines[j].length; i++) {
      const n = +lines[j][i];
      if (!n) continue;
      let start = i;
      while (lines[j][i + 1] === lines[j][i]) i++;
      b(
        x + (start - lines[j].length / 2) * sz,
        y + (lines.length - 1 - j) * sz,
        z,
        sz * (i - start + 1),
        sz,
        0.28,
        cl[n - 1],
      );
    }
}
function lamp(x, y, z, small = 1) {
  at(x, y, z, () => {
    const s = small;
    const sq = (w, h, Y, c, t = 0) => b((-w * s) / 2, s * Y, (-w * s) / 2, w * s, h * s, w * s, c, t);
    sq(5, 1, 0, iron);
    sq(4, 4, 1, glow, 5);
    sq(5, 1, 5, iron);
    sq(3, 1, 6, brass);
    sq(1, 2, 7, iron);
    for (let i of [-2, 1.35]) for (let j of [-2, 1.35]) b(i * s, 1 * s, j * s, 0.65 * s, 4 * s, 0.65 * s, iron);
    sq(4.05, 1, 1, 0xf38b28, 5);
  });
}
function book(x, y, z) {
  at(x, y, z, () => {
    b(-3, 0, -2.5, 6, 0.45, 5, 0x762f21);
    for (let side of [-2.7, 0.15]) {
      b(side, 0.45, -2.3, 2.55, 0.55, 4.6, cream);
      b(side, 1, -2.3, 2.55, 0.18, 4.6, linen);
      for (let j = 0; j < 3; j++) b(side + 0.4, 1.2, -1.5 + j * 0.88, j === 2 ? 1 : 1.75, 0.08, 0.28, 0x846040);
    }
    b(-0.25, 0.95, 0.8, 0.42, 0.3, 2.1, berry);
  });
}
function apple(x, y, z, k = 0) {
  at(x, y, z, () => {
    const c = [0xc52c24, 0xe3432f, 0x9ab933, 0xc41f24][k % 4];
    b(-1.5, 0, -1.5, 3, 2.6, 3, c);
    b(-1, 2.6, -1, 2, 0.48, 2, c);
    b(-1, 1.35, 1.5, 0.7, 0.8, 0.1, k === 2 ? 0xe1e975 : 0xff9a73);
    b(-0.24, 2.9, -0.3, 0.52, 1, 0.6, pine);
    b(0.21, 3.2, -0.25, 1.25, 0.52, 0.9, leaf);
  });
}
function bread(x, y, z, ratio = 1) {
  at(x, y, z, () => {
    let s = ratio;
    b(-3 * s, 0, -1.5 * s, 6 * s, 1.65 * s, 3 * s, 0xb85b24);
    b(-2.6 * s, 1.65 * s, -1.25 * s, 5.2 * s, 0.79 * s, 2.5 * s, 0xe79c3c);
    for (let i of [-2, -0.2, 1.6]) b(i * s, 2.4 * s, -0.85 * s, 0.6 * s, 0.18 * s, 1.9 * s, bone);
  });
}
function bottle(x, y, z, c) {
  at(x, y, z, () => {
    b(-1.16, 0, -1.16, 2.32, 3.6, 2.32, c);
    b(-0.63, 3.6, -0.63, 1.26, 1.8, 1.26, c);
    b(-0.7, 5.4, -0.7, 1.4, 0.69, 1.4, honey);
    b(-1.17, 0.85, -1.17, 2.34, 1.8, 2.34, bone);
    b(-0.4, 1.25, 1.17, 0.8, 0.86, 0.12, clay);
    b(-0.9, 2.8, 1.16, 0.46, 0.74, 0.1, 0x80ae92);
  });
}
function goods(kind, y, z) {
  if (kind === 0) {
    for (let i = -1; i <= 1; i++) apple(i * 3.47, y, z, i + 1);
    apple(0.8, y + 1.6, z - 1.6, 3);
  } else if (kind === 1) {
    bread(-2.7, y, z, 1);
    bread(2.9, y, z, 0.82);
    bread(1, y + 1.4, z - 1.7, 0.85);
  } else if (kind === 2) {
    [-3.6, 0, 3.6].forEach((x, i) => bottle(x, y, z, [0x315d4b, 0x7d2c30, 0x315746][i]));
  }
}
function counter() {
  wood(-7, 1, -6.8, 14, 4.5, 13.6, pine);
  wood(-7, 5, -6.8, 14.01, 8, 2.1, walnut);
  b(-6, 5, -5.7, 12, 6.45, 7.6, bark);
  for (let x of [-7.5, 5.5]) {
    wood(x, 0, -7, 2, 13, 14, pine);
    for (let z of [-7.5, 5.5]) {
      wood(x - 0.1, 0, z, 2.2, 13, 2, walnut);
      b(x - 0.14, 1, z - 0.06, 2.28, 1, 2.12, brass);
      b(x + 0.58, 11, z + 2, 0.63, 0.63, 0.11, gold);
    }
    for (let j = 0; j < 3; j++) wood(x + 0.12, 2 + 3.45 * j, -5, 1.77, 3.2, 10, oak);
    for (let j = 0; j < 3; j++)
      wood(x < 0 ? -7.64 : 6.52, 2.2 + j * 3.3, -4.8, 1.12, 3, 9.6, j === 1 ? pine : oak);
  }
  wood(-6, 1, 6, 12, 4, 1.2, bark);
  for (let x of [-5.45, 0.1]) {
    wood(x, 1.5, 7.15, 5.35, 3.3, 0.35, oak);
    b(x + 1.6, 2.4, 7.5, 2.25, 1.2, 0.3, walnut);
    b(x + 1.88, 2.72, 7.8, 1.7, 0.64, 0.2, gold);
  }
  wood(-7.3, 5, -7.3, 14.6, 1, 14.6, honey);
  wood(-7, 11.45, -7, 14, 0.7, 14, walnut);
  wood(-8, 12, -8, 16, 0.68, 16, walnut);
  for (let i = 0; i < 4; i++) wood(-8, 12.68, -8 + 4 * i, 16, 1.32, 3.97, i === 2 ? 0xbd7d43 : oak);
  b(-0.4, 14, -8, 6.35, 0.2, 16, jade, 4);
  b(-0.4, 11.2, 7.98, 6.35, 3, 0.18, jade, 4);
  b(-0.4, 11.45, 8.16, 6.35, 0.46, 0.11, wheat);
  for (let x of [-0.04, 5.15]) b(x, 14.21, -8, 0.42, 0.05, 16, sea);
  book(-4, 14, -0.3);
  for (let [x, z, n] of [
    [1, -2, 3],
    [3.25, -1, 2],
    [2, 1.8, 1],
  ])
    for (let j = 0; j < n; j++) {
      b(x - 0.7, 14.18 + 0.45 * j, z - 0.7, 1.5, 0.4, 1.4, j === n - 1 ? gold : brass);
    }
}
const products = ["produce", "bread", "drinks", "empty", "goods"];
const themes = [
  "",
  "market",
  "spring_fair",
  "harvest",
  "midsummer",
  "all_souls",
  "christmas",
  "new_year",
  "easter",
];
function merchandise(kind, y, z) {
  if (kind === 4) {
    for (let i of [-3.35, 0, 3.35]) {
      b(i - 1.42, y, z - 1.52, 2.84, 3.8, 3.04, i === 0 ? teal : clay, 4);
      b(i - 1.54, y + 2.3, z - 1.59, 3.08, 0.56, 3.18, bone);
      b(i - 0.31, y, z - 1.6, 0.62, 3.9, 3.2, wheat);
    }
  } else goods(kind, y, z);
}
function shelf(kind) {
  if (kind !== 3) {
    merchandise(kind, 6, 4.6);
    if (kind !== 2) {
      wood(-5.4, 6, 6.46, 10.8, 1.26, 0.78, pine);
      wood(-5.4, 7.27, 6.46, 10.8, 0.4, 0.78, honey);
    }
  } else {
    b(-2, 6, 6.45, 4, 3, 0.7, pine);
    b(-1.3, 7, 7.15, 2.6, 0.65, 0.1, cream);
  }
}
const days = [
  null,
  [berry, linen, gold, "apple"],
  [0xca505d, linen, 0x7baf5a, "flower"],
  [0xc05b26, bone, wheat, "wheat"],
  [0xd95926, gold, berry, "star"],
  [0x675985, 0xa598ba, 0xbec6d6, "candle"],
  [0x952f32, linen, 0x245841, "tree"],
  [0x578da5, linen, wheat, "star"],
  [0x7ba660, linen, rose, "egg"],
];
function iconColor(ico) {
  return (
    {
      flower: [rose, leaf, 0xe24656, gold],
      tree: [gold, sage, pine, berry],
      egg: [linen, teal, berry, rose],
      apple: [0xe6412e, mint, pine, bone],
      candle: [0xff9a25, gold, brass, linen],
      mug: [linen, bone, brass, honey],
    }[ico] || [wheat, linen, brass, bone]
  );
}
// The tent frame, canopy, goods and small plaques are independent multipart layers.
function booth() {
  for (let x of [-7.5, 5.5]) {
    for (let z of [-6.4, 4.4]) {
      wood(x, 0, z, 2, 12, 2, pine);
      b(x - 0.03, 1, z - 0.05, 2.06, 1, 2.1, walnut);
    }
    for (let i = 0; i < 3; i++) wood(x + 0.21, 2.4 + i * 3, -4.5, 1.58, 2.75, 9, i % 2 ? oak : honey);
    wood(x, 10, -6, 2, 19, 2, pine);
    wood(x, 11, 3.6, 2, 15, 2, oak);
    for (let yy of [16, 24.5]) b(x - 0.09, yy, 3.52, 2.18, 1, 2.16, brass);
    wood(x, 25, -6, 2, 1.5, 12, pine);
  }
  for (let z of [-6.5, 5.2]) {
    for (let i = 0; i < 3; i++) wood(-5.5, 2.3 + i * 3, z, 11, 2.85, 1.32, i === 0 ? pine : oak);
  }
  wood(-8, 10.9, -7.3, 16, 1.1, 14.6, walnut);
  wood(-8, 12, -7.3, 16, 1.15, 14.6, honey);
  b(-3.65, 5.4, 7.12, 7.3, 7.3, 0.52, walnut);
  b(-3.19, 5.8, 7.67, 6.38, 6.4, 0.2, 0x593321);
  for (let x of [-7.4, 5.4]) b(x, 6.3, 6.5, 2, 0.95, 0.3, honey);
  for (let i = 0; i < 3; i++) wood(-5.5, 13.24 + i * 0.55, -4 + i * 2.7, 11, 1.1, 3.15, pine);
  wood(-5.75, 13.25, 5.55, 11.5, 2.14, 1, oak);
  wood(-5.75, 15.39, 5.55, 11.5, 0.57, 1, honey);
  for (let x of [-4.7, 4.2]) b(x, 14.2, 6.54, 0.6, 0.6, 0.18, walnut);
  wood(-8, 25, -6, 16, 1.5, 2, walnut);
  wood(-8, 25, 4, 16, 1, 2, walnut);
  lamp(-5.85, 18.3, 5.9, 0.68);
}
function awning(day) {
  const [stripe, base, trim] = days[day];
  b(-5, 5.5, 6.55, 10, 7.6, 0.48, stripe, 4);
  b(-5, 13.1, -3, 10, 0.16, 10.1, stripe, 4);
  for (let x of [-5, 4.5]) b(x, 5.8, 7.04, 0.5, 7.24, 0.14, base);
  for (let x of [-4, -2, 0, 2]) b(x, 4.3 + abs(x + 1) * 0.27, 6.54, 2, 2, 0.51, stripe);
  for (let i = 0; i < 5; i++) {
    const c = i % 2 ? base : stripe,
      x = -8 + 3.2 * i;
    for (let j = 0; j < 6; j++) {
      b(x, 30 - j, -8 + j * 2.65, 3.2, 2, 2.65, c, 4);
    }
    b(x, 23.5, 7.15, 3.2, 2.1, 0.85, c);
    b(x + 0.38, 22.7, 7.14, 2.44, 1, 0.86, c);
    b(x + 0.38, 22.6, 7.99, 2.44, 0.55, 0.09, trim);
  }
}
function tentGoods(kind) {
  merchandise(kind, 15.4, 3.85);
  if (kind < 3) {
    if (kind === 0) {
      apple(-3.7, 15.3, 0.7, 2);
      apple(-0.4, 15.1, 0.55);
      apple(3.1, 15, 0.55, 1);
    }
    if (kind === 1) bread(-1.6, 15, 0);
    if (kind === 2) bottle(-1.8, 14.5, 0.35, 0x6f2524);
  }
}
function blooms(x, y, z, c = rose, rich = false) {
  at(x, y, z, () => {
    for (let j = 0; j < 5; j++) {
      let X = (hash(j, 8, 5) - 0.5) * 6,
        Z = (hash(6, j, 4) - 0.5) * 5,
        H = 1 + hash(j, 12, 7) * 2;
      b(X - 1.5, 0, Z - 1.5, 3, H, 3, j % 2 ? leaf : sage, 3);
      if (j % 2 || rich) {
        b(X - 0.45, H - 0.1, Z - 0.45, 0.9, 1.13, 0.9, mint);
        b(X - 1, H + 1, Z - 1, 2, 1.35, 2, j === 3 ? bone : c);
      }
    }
  });
}
function paper(x, y, z, w, h, body, seal) {
  b(x, y, z, w, h, 0.28, body, 4);
  b(x + 0.5, y + h - 1.6, z + 0.28, w - 1, 0.64, 0.17, seal);
  for (let i = 0; i < 3; i++)
    b(x + 1, y + h - 3 - i * 1.25, z + 0.28, (w - 2) * (i === 2 ? 0.54 : 1), 0.43, 0.1, pine);
  b(x + w - 2.2, y + 0.46, z + 0.28, 1.52, 1.42, 0.25, seal);
}
function board() {
  for (let x of [-10.5, 7.5]) {
    wood(x, 0, -1.5, 3, 24, 3, pine);
    b(x - 0.2, 0, -1.68, 3.4, 2, 3.36, iron);
    b(x - 0.1, 2, -1.6, 3.2, 0.7, 3.2, brass);
    b(x - 0.2, 20, -1.7, 3.4, 1, 3.4, brass);
  }
  for (let j = 0; j < 4; j++) wood(-8, 6 + j * 3.75, -1.2, 16, 3.69, 2.38, j % 2 ? pine : 0x92532a);
  for (let Y of [5.15, 20.36]) wood(-11, Y, -1.75, 22, 1.52, 3.7, oak);
  wood(-11, 5.25, 0.84, 22, 0.86, 2.5, honey);
  for (let i of [-1, 1])
    for (let j = 0; j < 3; j++) {
      b(-12.2, 23.5 - j * 0.82, i < 0 ? -2 * (j + 1) : j * 2, 24.4, 1.4, 2, 0x23575a);
      b(-12.2, 23.6 - j * 0.82, i < 0 ? -2 * (j + 1) : j * 2, 24.4, 0.48, 2.1, j === 2 ? 0x2d8380 : teal);
    }
  wood(-12.45, 24.56, -0.92, 24.9, 1.13, 1.84, walnut);
  b(-7.3, 8.48, 1.25, 8.97, 10.55, 0.24, bone, 4);
  b(-7.3, 17.4, 1.5, 8.97, 1.56, 0.18, jade);
  for (let i = 0; i < 7; i++)
    for (let j = 0; j < 4; j++) {
      b(
        -6.66 + i * 1.12,
        15.48 - j * 1.84,
        1.51,
        0.94,
        1.32,
        0.19,
        i === 2 && j === 1 ? berry : i === 6 ? 0xb99465 : 0xcfa777,
      );
    }
  for (let x of [-6.25, 0.15]) b(x, 18.3, 1.7, 0.76, 1.66, 0.47, walnut);
  paper(2.15, 13, 1.26, 5, 6.65, cream, berry);
  paper(2.5, 7.12, 1.81, 4.59, 6.65, linen, teal);
  for (let x of [-9.42, 8.43]) for (let y of [6.8, 18.43]) b(x, y, 1.5, 0.9, 0.9, 0.32, brass);
}
function drum(x, y, z, planter = false) {
  at(x, y, z, () => {
    for (let i = -1; i <= 1; i++) wood(-5 + abs(i), 0, i * 3 - 1.5, 10 - 2 * abs(i), 11, 3, i === 0 ? pine : oak);
    for (let j = 0; j < 4; j++) wood(-3.92 + j * 2, 0, 4.5, 1.84, 11, 0.27, j % 2 ? 0x90502c : oak);
    for (let yy of [1.25, 8.5]) {
      b(-5.23, yy, -1.75, 10.46, 1.2, 3.5, iron);
      b(-4.22, yy, -4.88, 8.44, 1.2, 9.76, iron);
      b(-0.56, yy + 0.15, 4.88, 1, 0.82, 0.22, brass);
    }
    if (planter) blooms(0, 11, 0, rose, true);
  });
}
function shirt(x, y, z, c) {
  at(x, y, z, () => {
    b(-4, -10, 0, 8, 9.75, 0.7, c, 4);
    for (let i = 0; i < 2; i++) {
      let a = i ? -6 : 4;
      b(a, -4, 0, 2, 3.25, 0.72, c);
      b(a, -4, 0, 2, 0.6, 0.75, cream);
    }
    b(-1.5, -1.25, 0.7, 3, 1, 0.2, honey);
    b(-0.45, -8, 0.7, 1, 6, 0.13, cream);
    b(-4, -10, 0.7, 8, 0.9, 0.12, bone);
    for (let j of [-3.5, 2.5]) wood(j, -1, 0.91, 1, 2, 1, honey);
  });
}
function chair() {
  for (let x of [-5, 3]) for (let z of [-5, 3]) wood(x, 0, z, 2, z < 0 ? 16 : 7, 2, pine);
  wood(-5, 10, -4.95, 10, 1.4, 1.7, oak);
  wood(-5, 14, -4.95, 10, 2, 1.7, walnut);
  for (let x of [-4, 3]) b(x, 14.52, -3.25, 0.8, 0.82, 0.3, brass);
  for (let z of [-5.4, 3.8]) wood(-5.5, 5, z, 11, 1.4, 2, walnut);
  wood(-5.5, 6.4, -5.5, 11, 1.3, 11, oak);
  b(-4.75, 7.7, -3.13, 9.5, 1, 8.18, jade);
  b(-4, 8.7, -2.36, 8, 0.21, 6.5, teal, 4);
}
function desk() {
  for (let x of [-7, 5]) for (let z of [-6, 4]) wood(x, 0, z, 2, 11, 2, pine);
  wood(-6, 2, -6, 12, 1.6, 1.75);
  wood(-7.5, 8, -6, 15, 2.6, 12, walnut);
  for (let j = 0; j < 4; j++) wood(-8, 10.6, -7.2 + j * 3.6, 16, 1.65, 3.55, j === 1 ? honey : oak);
  wood(-8, 12.2, -7.2, 16, 0.91, 1.45, pine);
  b(-5, 11.9, -4.2, 2, 1.2, 2, ink);
  book(0.3, 12.29, 0.35);
  b(4, 12.26, -2, 0.49, 0.5, 5.5, wheat);
}
function pew() {
  for (let x of [-11, 8]) {
    wood(x, 0, -5.5, 3, 2, 11, walnut);
    wood(x + 0.25, 2, -5, 2.5, 8, 10, pine);
    wood(x, 9.5, -5.5, 3, 1.4, 11, honey);
    wood(x, 9.8, -5.5, 3, 4, 2.5, pine);
    b(x + 0.5, 6.4, 4.94, 1.8, 1.6, 0.3, brass);
  }
  for (let j = 0; j < 3; j++) wood(-8, 6, -5.3 + j * 3.5, 16, 1.5, 3.44, oak);
  wood(-8, 7.5, -5.4, 16, 5.5, 1.75, pine);
  wood(-11, 13, -5.65, 22, 1.35, 2.3, honey);
  wood(-8, 2, -2, 16, 2, 2, walnut);
}
function mill() {
  for (let x of [-7, 4.5]) for (let z of [-6, 3.5]) wood(x, 0, z, 2.5, 8, 2.5, pine);
  wood(-8, 4, -7, 16, 3, 14, oak);
  b(-2, 4.5, 7, 4, 1.65, 1.2, walnut);
  for (let j = 0; j < 2; j++)
    for (let k = -3; k <= 3; k++) {
      let w = [7, 7, 6, 4][abs(k)];
      b(-w, 7.05 + 2.75 * j, k * 2 - 1, w * 2, 2.52, 2, j ? 0xb8a990 : 0x7d7a71, 3);
    }
  b(-1, 12, -1, 2, 2, 2, iron);
  wood(-0.5, 13.6, -0.75, 6, 1, 1.5);
  wood(4.5, 14, -0.75, 1, 2, 1.5, pine);
}
function candle(x, z) {
  b(x - 1.6, 0, z - 1.6, 3.2, 0.8, 3.2, iron);
  b(x - 1, 1, z - 1, 2, 3, 2, linen);
  b(x - 0.5, 4, z - 0.5, 1, 1.8, 1, glow, 5);
}
function stack(x, z, c) {
  at(x, 0, z, () => {
    for (let j = 0; j < 4; j++) wood(-6, 0.4 + j * 1.52, -5, 12, 1.38, 10, j % 2 ? oak : pine);
    for (let k of [-6, 4]) wood(k, 0, 4.9, 2, 6.5, 0.71, honey);
    for (let i = 0; i < 3; i++)
      for (let j of [-3, 0, 3]) {
        b(-5 + i * 3.5, 6, j - 1, 3, 2 + hash(i, j, 7) * 2, 2.8, i === 2 ? wheat : c);
      }
  });
}
function spruce(x, y, z, scale) {
  at(x, y, z, () => {
    const s = scale;
    wood(-2 * s, 0, -2 * s, 4 * s, 18 * s, 4 * s, pine);
    for (let i = 0; i < 4; i++) {
      let a = 12 - i * 2.5,
        h = 7 + 6 * i;
      for (let j = 0; j < 3; j++) {
        let w = a - j * 1.25;
        for (let k = 0; k < 2; k++) {
          let X = (k ? w : w * 0.63) * s,
            Z = (k ? w * 0.63 : w) * s;
          b(-X, (h + j * 2) * s, -Z, X * 2, 2.25 * s, Z * 2, [0x1c493d, 0x265647, 0x326b52][j], 3);
          if (j === 2) b(-X, (h + j * 2 + 2.2) * s, -Z, X * 2, 0.68 * s, Z * 2, linen);
        }
      }
      for (let j = 0; j < 7; j++) {
        let t = (j * 2 * PI) / 7 + i;
        b(
          (sin(t) * a - 0.9) * s,
          (h + 0.9) * s,
          (cos(t) * a - 0.9) * s,
          1.8 * s,
          1.8 * s,
          1.8 * s,
          j % 2 ? berry : gold,
          j % 2 ? 0 : 5,
        );
      }
    }
    badge("star", 0, 31 * s, 0, 1.08 * s);
  });
}
// Raised pictograms are legible at a distance and remain language-neutral.
Object.assign(icons, {
  anvil: ["1111111", "2111112", "..121..", "..222..", ".22222.", "1111111"],
  ham: ["..111..", ".13331.", "1334331", "1333331", ".13331.", "..1144.", ".....44"],
  book: ["111.111", "1213121", "1113111", "1213121", "1113111", "2223222", "...2..."],
  flask: ["..222..", "..1.1..", "..1.1..", ".14..1.", "1444441", "1444441", ".11111."],
  fish: ["..22...", "11111.1", "1311111", "1111111", "..22..1"],
  shoe: ["11...11", "12...21", "11...11", "12...21", "11...11", ".12121.", "..111.."],
  wool: ["..111..", ".12121.", "1121121", "1221211", "1112111", ".11111."],
  tracks: [".1...1.", "1..1..1", "...1...", "..111..", ".11111.", ".11.11."],
  face: [".33333.", "3333333", "3131313", ".11111.", "..222..", ".33333.", "3333333"],
  key: [".1111..", ".1..1..", ".1111..", "..1....", "..111..", "..1....", "..111.."],
});
function emblem(icon, x, center, z, size) {
  let colors = iconColor(icon);
  if (icon === "ham") colors = [rose, gold, berry, bone];
  if (icon === "book") colors = [linen, brass, berry, teal];
  if (icon === "flask") colors = [linen, brass, iron, sea];
  if (icon === "fish" || icon === "anvil" || icon === "wool") colors = [linen, cream, ink, bone];
  if (icon === "face") colors = [bone, rose, 0xc55833, linen];
  badge(icon, x, center - (icons[icon].length * size) / 2, z, size, colors);
}
function placard(icon, col) {
  wood(-8, 0, -0.8, 16, 19, 1.6, pine);
  for (let i = 0; i < 5; i++) wood(-7.8, 1 + i * 3.47, 0.78, 15.6, 3.34, 0.32, i % 2 ? oak : 0xa06339);
  for (let yy of [0, 18]) wood(-8.5, yy, -1.22, 17, 1.37, 2.66, walnut);
  b(-6.5, 2, 1.15, 13, 14.86, 0.31, linen, 4);
  b(-6.5, 15, 1.46, 13, 1.85, 0.21, col);
  b(-5.1, 6.42, 1.47, 10.2, 8.34, 0.12, col === jade ? 0x1d5152 : 0x41494b);
  emblem(icon, 0, 10.6, 1.6, 0.79);
  b(-5, 5, 1.47, 8, 0.52, 0.1, walnut);
  b(-5, 3.5, 1.47, 6, 0.52, 0.1, pine);
  b(3.43, 2.68, 1.47, 2, 2, 0.4, berry);
  b(3.86, 3.2, 1.89, 1, 0.95, 0.1, gold);
  for (let x of [-6, 5]) b(x, 15.6, 1.56, 1, 1, 0.5, brass);
}
function sign(icon) {
  wood(-9, 18, -1, 18, 2, 2, walnut);
  for (let x of [-5.5, 4.5]) {
    b(x, 13, -0.55, 1, 5, 1.1, iron);
    for (let y of [14.5, 17]) b(x - 0.4, y, -0.92, 1.8, 0.7, 1.84, brass);
  }
  wood(-7.5, 1.5, -1.1, 15, 12, 2.2, pine);
  b(-6.75, 2.23, 1.16, 13.5, 10.5, 0.4, jade);
  wood(-8, 1, -1.2, 16, 1.2, 2.65, honey);
  wood(-8, 13, -1.2, 16, 1.2, 2.65, honey);
  for (let x of [-6.22, 5.5]) for (let y of [3, 11.23]) b(x, y, 1.6, 0.72, 0.72, 0.23, gold);
  emblem(icon, 0, 7.56, 1.57, icon === "loaf" ? 1.27 : 1.04);
}
function laundry(kind, span) {
  // Matching rope ends allow any number of sections to be joined.
  if (span) {
    for (let x of [-8, 5]) b(x, 13.38, 0, 3, 0.57, 0.7, walnut);
    b(-5, 13.04, 0, 10, 0.57, 0.7, walnut);
  } else {
    b(-8, 13.2, 0, 16, 0.57, 0.7, walnut);
    for (let x of [-7.8, 6.6]) {
      wood(x, 11.8, -0.4, 1.2, 3.6, 1.2, pine);
      b(x - 0.1, 13, 0.67, 1.4, 1, 0.45, brass);
    }
  }
  if (kind === 1 || kind === 2) shirt(0, 13.3, 0.32, kind === 1 ? linen : berry);
  if (kind === 3) {
    b(-5, 2, 0.48, 10, 11.25, 0.78, teal, 4);
    for (let i of [2.8, 4.5]) b(-5, i, 1.26, 10, 0.66, 0.2, linen);
    for (let x of [-4.3, 3.3]) wood(x, 12.25, 1.18, 1, 2, 1, honey);
  }
  if (kind === 4)
    for (let x of [-4, 1]) {
      b(x, 6.8, 0.46, 2, 6.2, 0.8, 0xf2cc88);
      b(x, 6.8, 0.45, 3, 2, 0.83, berry);
      b(x, 11.5, 0.4, 2, 1, 0.91, berry);
      wood(x + 0.5, 12, 1.2, 1, 2, 1, honey);
    }
}
function gravestone() {
  b(-5, 0, -2, 10, 1.8, 4, 0x67636a, 3);
  b(-4.75, 1.8, -1.82, 9.5, 0.8, 3.64, stone, 3);
  b(-4.25, 2.6, -1.37, 8.5, 8, 2.74, 0x999591, 3);
  b(-3.55, 10.6, -1.37, 7.1, 1.5, 2.74, 0x999591, 3);
  b(-2.44, 12.1, -1.37, 4.88, 0.9, 2.74, 0xa9a098, 3);
  b(-3.4, 3.44, 1.37, 6.8, 6.35, 0.17, slate, 3);
  for (let y of [5, 6.1]) b(-2.34, y, 1.54, y === 5 ? 3.5 : 4.7, 0.48, 0.14, cream);
  b(-0.61, 7.3, 1.54, 1.22, 1.25, 0.1, brass);
  b(-0.32, 7.6, 1.64, 0.64, 0.65, 0.1, wheat);
  for (let x of [-1.6, 0.8]) b(x, 7.7, 1.54, 0.8, 0.42, 0.1, bone);
}
function door(top, left) {
  // Local X is the door's width, local Z its thickness, matching vanilla hinges.
  for (let x of [-8, 6]) b(x, 0, -1.45, 2, 16, 2.9, iron, 3);
  for (let x of [-4.8, -2.1, 0.6, 3.3]) b(x, 0, -0.8, 1.5, 16, 1.6, slate, 3);
  for (let y of top ? [0, 12.8] : [0, 12.9]) {
    b(-6, y, -1.45, 12, 3, 2.9, iron, 3);
    for (let side of [-1, 1]) {
      b(-7.3, y + 0.55, side * 1.45 - 0.05, 14.6, 0.55, 0.1, slate);
      for (let x of [-7.36, 6.56]) b(x, y + 1.36, side * 1.45 - 0.05, 0.8, 0.8, 0.1, brass);
    }
  }
  if (!top)
    for (let side of [-1, 1]) {
      let x = left ? 4.7 : -4.7;
      if (side < 0) b(x - 1.45, 11.3, -1.46, 2.9, 4.25, 2.92, walnut);
      b(x - 1.2, 11.6, side * 1.6 - 0.13, 2.4, 3.6, 0.26, brass);
      b(x - 0.53, 13.45, side * 1.8 - 0.1, 1.06, 1.05, 0.2, bark);
      b(x - 0.28, 12.28, side * 1.8 - 0.1, 0.56, 1.17, 0.2, bark);
    }
}

function garland(day) {
  const [main, base, trim] = days[day];
  for (let side of [-1, 1]) {
    b(side < 0 ? -8 : 4, 13, -0.32, 4, 0.63, 0.64, walnut);
    b(side < 0 ? -4.3 : 3.74, 12.4, -0.32, 0.56, 1.05, 0.64, walnut);
    const x = side * 5.5;
    const c = side < 0 ? main : base;
    if (day === 6 || day === 7) {
      b(x - 0.31, 11.8, -0.25, 0.62, 1.2, 0.5, brass);
      b(x - 1.75, 8.2, -1.75, 3.5, 3.6, 3.5, c, 4);
      b(x - 0.95, 7.53, -0.95, 1.9, 0.67, 1.9, brass);
      b(x - 1.18, 10.26, 1.75, 0.71, 0.72, 0.11, gold);
    } else {
      for (let j = 0; j < 3; j++)
        b(x - 2.25 + j * 0.64, 13 - 1.66 * (j + 1), -0.29, 4.5 - 1.28 * j, 1.66, 0.58, c, 4);
      b(x - 2.25, 12.56, 0.29, 4.5, 0.44, 0.17, trim);
      if (day === 2) b(x - 0.59, 10.15, 0.29, 1.18, 1.4, 0.33, linen);
    }
  }
  b(-4, 12.26, -0.32, 8, 0.63, 0.64, walnut);
  lamp(0, 5.95, 0, 0.74);
}
function post() {
  wood(-1, 0, -1, 2, 16, 2, pine);
  b(-1.6, 0, -1.7, 3.2, 5, 3.4, slate, 3);
  b(-1.48, 5, -1.48, 2.96, 0.79, 2.96, brass);
}
function finial() {
  wood(-1, 0, -1, 2, 13.8, 2, pine);
  b(-8, 13, -0.32, 8, 0.63, 0.64, walnut);
  b(-1.4, 12.04, -1.45, 2.8, 1.96, 2.9, brass);
  wood(-1.4, 13.82, -1.1, 6.1, 1.1, 2.2, walnut);
  lamp(3.21, 7.5, 0, 0.72);
}
function banner(day) {
  let [main, base, , ic] = days[day];
  wood(-1, 0, -1, 2, 16, 2, pine);
  wood(-5.4, 14, 0.8, 10.8, 1.09, 1, pine);
  b(-4.3, 1.58, 1.64, 8.6, 12.51, 0.49, main, 4);
  b(-4.3, 1.1, 1.62, 8.6, 0.89, 0.55, base);
  for (let x of [-3.6, 2.73]) b(x, 13.2, 1.8, 0.87, 1.9, 0.39, brass);
  emblem(ic, 0, 7.9, 2.13, 0.91);
}
function prop(day) {
  switch (day) {
    case 1:
      stack(0, 0, berry);
      apple(1, 9, 0);
      apple(-2, 8.5, 2, 2);
      break;
    case 2:
      drum(0, 0, 0, true);
      break;
    case 3:
      stack(0, 0, clay);
      for (let i of [-4, 0, 4]) {
        b(i - 1.55, 7, -4, 3.1, 7 + hash(i, 6, 3), 3.7, wheat, 3);
        b(i - 1.71, 10, -4.15, 3.42, 1.04, 4, clay);
      }
      break;
    case 4:
      drum(0, 0, 0);
      wood(-5.5, 11, -5.5, 11, 1, 11, oak);
      lamp(-2, 12, -2, 0.67);
      bottle(2.4, 12, 1.4, leaf);
      break;
    case 5:
      for (let [x, z] of [
        [-3, 1],
        [0, -2],
        [3, 1],
      ])
        candle(x, z);
      blooms(-3, 0, -4, 0x9874c4);
      break;
    case 6:
      spruce(0, 0, 0, 0.5);
      break;
    case 7:
      spruce(0, 0, 0, 0.61);
      for (let [x, z, c] of [
        [-6.8, 1.7, berry],
        [-1.95, 3.8, teal],
        [2.7, 2.22, 0x578da5],
      ]) {
        b(x, 0, z, 4, 4, 4, c, 4);
        b(x + 1.6, 0, z - 0.1, 0.8, 4.12, 4.2, wheat);
        b(x - 0.1, 3.36, z - 0.1, 4.2, 0.42, 4.2, bone);
      }
      break;
    case 8:
      drum(0, 0, 0, true);
      for (let x of [-3.1, 0, 3.1]) {
        const c = x < 0 ? rose : x === 0 ? teal : wheat;
        b(x - 1.25, 11, 1.65, 2.5, 2.8, 2.5, c);
        b(x - 0.81, 13.8, 2.1, 1.62, 0.92, 1.6, c);
        b(x - 1.36, 12, 1.55, 2.72, 0.59, 2.7, bone);
      }
      break;
  }
}

// Every atlas cell is 16 × 16, aligned through mip level 4. Separate joinery
// textures let the parent models (including UVs) be reused by all three woods.
const timbers = {
  oak: [oak, pine, walnut, honey, bark, 0xbd7d43],
  spruce: [0x865834, 0x603e2a, 0x402b25, 0xb5824a, 0x302124, 0x92603b],
  dark_oak: [0x614034, 0x402726, 0x301c21, 0x94613a, 0x1e171c, 0x6a483a],
};
const swatches = [];
function tile(color, kind) {
  const idx = timbers.oak.indexOf(color);
  if (idx >= 0 && (kind === 1 || kind === 2)) return ["joinery", idx * 2 + kind - 1, 4];
  let slot = swatches.findIndex(([c, k]) => color === c && kind === k);
  if (slot === -1) slot = swatches.push([color, kind]) - 1;
  if (slot >= 256) throw Error("Material atlas exhausted");
  return ["paint", slot, 16];
}
function pngChunk(id, payload) {
  const size = Buffer.alloc(4),
    crc = Buffer.alloc(4);
  size.writeUInt32BE(payload.length);
  const bytes = Buffer.concat([Buffer.from(id), payload]);
  crc.writeUInt32BE(crc32(bytes));
  return Buffer.concat([size, bytes, crc]);
}
function atlas(name, side, cells) {
  const n = side * 16;
  const header = Buffer.alloc(13);
  header.writeUInt32BE(n, 0);
  header.writeUInt32BE(n, 4);
  header[8] = 8;
  header[9] = 2;
  const pixels = Buffer.alloc((3 * n + 1) * n);
  cells.forEach(([color, kind], i) => {
    for (let v = 0; v < 16; v++)
      for (let u = 0; u < 16; u++) {
        const [x, y] = kind === 2 ? [v, u] : [u, v];
        const h = hash(x, y, i) - 0.5;
        let l = h * 0.085;
        if (kind === 1 || kind === 2) {
          l += 0.14 * (hash(floor((x + (y % 3)) / 5), y, i + 4) - 0.5) + 0.07 * (hash(0, y, i) - 0.5);
          if (hash(floor(x / 3), y, i) < 0.07) l -= 0.085;
        }
        if (kind === 3) l = h * 0.16 + 0.055 * (hash(floor(x / 3), floor(y / 3), i) - 0.5);
        if (kind === 4) l += (((x + y) % 3) - 1) * 0.025;
        const pos = (floor(i / side) * 16 + v) * (3 * n + 1) + ((i % side) * 16 + u) * 3 + 1;
        for (let j = 0; j < 3; j++) pixels[pos + j] = min(255, round(((color >> (16 - j * 8)) & 255) * (1 + l)));
      }
  });
  write(
    "textures/block/furniture/" + name + ".png",
    Buffer.concat([
      Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]),
      pngChunk("IHDR", header),
      pngChunk("IDAT", deflateSync(pixels, { level: 9 })),
      pngChunk("IEND", Buffer.alloc(0)),
    ]),
  );
}

const rounded = (x) => round(x * 10000) / 10000;
function coordinates([x, y, z, w, h, d, c, t], options) {
  const { size: [sx, sy, sz] = [1, 1, 1], seat = false, depth = 8, half, hinge } = options;
  let p = seat ? 1 : -1;
  let u = [8 + p * x * sx, y * sy, depth + p * z * sz];
  let v = [8 + p * (x + w) * sx, (y + h) * sy, depth + p * (z + d) * sz];
  if (hinge) {
    u = [1.5 + z, y, 8 + x];
    v = [1.5 + z + d, y + h, 8 + x + w];
  }
  if (half === "lower") {
    if (y >= 16) return null;
    v[1] = min(v[1], 16);
  }
  if (half === "upper") {
    if (y + h <= 16) return null;
    u[1] = max(0, u[1] - 16);
    v[1] -= 16;
  }
  const lo = u.map((a, i) => rounded(min(a, v[i]))),
    hi = u.map((a, i) => rounded(max(a, v[i])));
  if (lo.some((a, i) => a >= hi[i] || a < -16 || hi[i] > 32) || !Number.isInteger(c))
    throw Error("Invalid element " + JSON.stringify([lo, hi, c]));
  return { lo, hi, tile: tile(c, t), lit: t === 5 };
}

const sides = ["west", "east", "down", "up", "north", "south"];
function faceUV({ tile: [texture, index, n] }, lo, hi, side) {
  let [x, y, z] = lo,
    [X, Y, Z] = hi;
  const uv = [
    [z, 16 - Y, Z, 16 - y],
    [16 - Z, 16 - Y, 16 - z, 16 - y],
    [x, 16 - Z, X, 16 - z],
    [x, z, X, Z],
    [16 - X, 16 - Y, 16 - x, 16 - y],
    [x, 16 - Y, X, 16 - y],
  ][side];
  for (let i = 0; i < 2; i++) {
    const width = min(16, uv[i + 2] - uv[i]);
    uv[i] = min(16 - width, max(0, uv[i]));
    uv[i + 2] = uv[i] + width;
  }
  const rect = uv.map((v, i) => rounded(((i % 2 ? floor(index / n) : index % n) * 16 + v) / n));
  return { texture: "#" + texture, uv: rect };
}

// Suppress buried faces. Where two visible details share a plane, trim the
// underlying rectangle to keep the relief crisp even looking along the wall.
function elementFaces(parts, s) {
  const source = parts[s],
    { lo, hi, lit } = source;
  const extra = lit
    ? { shade: false, neoforge_data: { block_light: 15, sky_light: 15, ambient_occlusion: false } }
    : {};
  const faces = {},
    fragments = [];
  for (let side = 0; side < 6; side++) {
    const axis = floor(side / 2),
      other = [0, 1, 2].filter((i) => i !== axis);
    const pos = side % 2 !== 0,
      plane = pos ? hi[axis] : lo[axis];
    let rectangles = [[lo, hi]];
    for (let i = 0; i < parts.length; i++) {
      if (i === s) continue;
      const { lo: a, hi: b } = parts[i];
      if (a[axis] > plane || b[axis] < plane) continue;
      const coincident = (pos ? b[axis] : a[axis]) === plane;
      if (coincident && i < s) continue;
      if (other.some((j) => a[j] >= hi[j] || b[j] <= lo[j])) continue;
      if (other.every((j) => a[j] <= lo[j] && b[j] >= hi[j])) {
        rectangles = [];
        break;
      }
      if (!coincident) continue;
      rectangles = rectangles.flatMap(([l, r]) => {
        if (other.some((j) => a[j] >= r[j] || b[j] <= l[j])) return [[l, r]];
        const pieces = [];
        l = l.slice();
        r = r.slice();
        for (const j of other) {
          if (l[j] < a[j]) {
            pieces.push([l.slice(), r.with(j, a[j])]);
            l[j] = a[j];
          }
          if (r[j] > b[j]) {
            pieces.push([l.with(j, b[j]), r.slice()]);
            r[j] = b[j];
          }
        }
        return pieces;
      });
    }
    for (const [from, to] of rectangles) {
      const face = faceUV(source, from, to, side);
      if (from === lo && to === hi) faces[sides[side]] = face;
      else fragments.push({ from, to, faces: { [sides[side]]: face }, ...extra });
    }
  }
  if (Object.keys(faces).length) fragments.unshift({ from: lo, to: hi, faces, ...extra });
  return fragments;
}

const ref = (name) => "townsfolk:block/" + name;
const paint = ref("furniture/paint");
function textures(wood) {
  return { particle: "minecraft:block/" + wood + "_planks", joinery: ref("furniture/" + wood) };
}
const names = new Set();
function model(name, draw, options = {}) {
  if (names.has(name)) throw Error("Duplicate model " + name);
  names.add(name);
  boxes = [];
  draw();
  const parts = boxes.map((box) => coordinates(box, options)).filter(Boolean);
  const elements = parts.flatMap((_, i) => elementFaces(parts, i));
  if (!elements.length) throw Error("Empty model " + name);
  const out = { parent: "minecraft:block/block", textures: { ...textures("oak"), paint } };
  if (options.particle) out.textures.particle = "minecraft:block/" + options.particle;
  if (options.gui) {
    const scale = options.gui;
    out.display = {
      gui: { rotation: [23, options.seat ? -32 : 148, 0], translation: [0, 0, 0], scale: [scale, scale, scale] },
    };
  }
  const head = JSON.stringify(out, null, 2).slice(0, -2);
  write(
    "models/block/" + name + ".json",
    head + ',\n  "elements": [\n    ' + elements.map((el) => JSON.stringify(el)).join(",\n    ") + "\n  ]\n}\n",
  );
  return name;
}
function derived(name, parent, wood) {
  names.add(name);
  json("models/block/" + name, { parent: ref(parent), textures: textures(wood) });
}
const facings = ["north", "east", "south", "west"];
function directions(layers, when, name) {
  for (const [i, facing] of facings.entries()) {
    const candidates = [name].flat().map((m) => {
      if (!names.has(m)) throw Error("Unknown model " + m);
      return { model: ref(m), ...(i ? { y: 90 * i } : {}) };
    });
    layers.push({ when: { facing, ...when }, apply: candidates.length === 1 ? candidates[0] : candidates });
  }
}
function state(name, layers) {
  // One line per layer makes changes to an individual selector easy to inspect.
  write(
    "blockstates/" + name + ".json",
    '{\n  "multipart": [\n    ' + layers.map((l) => JSON.stringify(l)).join(",\n    ") + "\n  ]\n}\n",
  );
}

model("chair", chair, { seat: true, gui: 0.81 });
model("school_desk", desk, { gui: 0.68 });
model("pew", pew, { seat: true, size: [16 / 22, 1, 1], gui: 0.72 });
model("market_stall", counter, { gui: 0.63 });
model("mission_board", board, { size: [16 / 24.9, 16 / 25.69, 0.64], gui: 0.77 });
model("millstone", mill, { particle: "stone", gui: 0.68 });
model("gravestone", gravestone, { particle: "stone", gui: 0.86 });
const stock = products.map((name, i) => model("counter/" + name, () => shelf(i)));
for (const wood of Object.keys(timbers)) {
  const prefix = wood === "oak" ? "" : wood + "_";
  if (prefix) for (const key of ["chair", "pew", "school_desk", "market_stall"]) derived(prefix + key, key, wood);
  const layers = [];
  directions(layers, {}, prefix + "market_stall");
  products.forEach((display, i) => directions(layers, { display }, stock[i]));
  state(prefix + "market_stall", layers);
}

const tent = [],
  decorations = [];
for (const half of ["lower", "upper"]) {
  directions(tent, { half }, model("tent/frame_" + half, booth, { half }));
  for (let day = 1; day < themes.length; day++) {
    const theme = themes[day];
    directions(
      tent,
      { theme, half },
      model("tent/" + theme + "_" + half, () => awning(day), { half }),
    );
  }
}
products.forEach((display, i) => {
  if (display !== "empty")
    directions(
      tent,
      { display, half: "lower" },
      model("tent/" + display, () => tentGoods(i)),
    );
});
const badges = new Map();
function plaque(when, icon) {
  if (!badges.has(icon))
    badges.set(
      icon,
      model("tent/plaque_" + icon, () => emblem(icon, 0, 9.05, 7.88, 0.665)),
    );
  directions(tent, { ...when, half: "lower" }, badges.get(icon));
}
products.forEach((display, i) =>
  plaque({ theme: "market", display }, ["apple", "loaf", "mug", "bell", "bag"][i]),
);
directions(decorations, { kind: "post" }, model("festival/post", post));
directions(decorations, { kind: "finial" }, model("festival/finial", finial));
for (let day = 1; day < themes.length; day++) {
  const theme = themes[day];
  if (day !== 1) plaque({ theme }, days[day][3]);
  for (const draw of [garland, banner, prop]) {
    const kind = draw.name;
    directions(
      decorations,
      { kind, theme },
      model("festival/" + theme + "_" + kind, () => draw(day)),
    );
  }
}
state("market_tent", tent);
state("festival_decoration", decorations);

const trades = ["mug", "loaf", "anvil", "ham", "apple", "book", "flask", "bag", "fish", "shoe", "wool", "bell"];
trades.forEach((icon, i) =>
  model("trade_sign_" + i, () => sign(icon), { size: [16 / 18, 0.8, 0.82], depth: 15 }),
);
const posters = [
  [["flower", rose]],
  [["apple", berry]],
  [
    ["bell", teal],
    ["book", jade],
    ["wheat", honey],
  ],
  [["face", berry]],
  [["loaf", jade]],
  [
    ["tracks", clay],
    ["key", brass],
    ["bag", teal],
  ],
];
const paperLayers = [];
posters.forEach((choices, art) => {
  const frames = choices.map(([icon, col], i) =>
    model("poster_" + art + (i ? "_" + i : ""), () => placard(icon, col), {
      size: [16 / 17, 16 / 19.37, 0.64],
      depth: 15.2,
    }),
  );
  directions(paperLayers, { art: String(art) }, frames);
});
state("poster", paperLayers);
const line = [];
for (const span of [false, true]) {
  const name = span ? "washing_line_span" : "washing_line";
  const depth = span ? 8.35 : 15.55;
  directions(line, { span: String(span), hung: "false" }, model(name, () => laundry(0, span), { depth }));
  directions(
    line,
    { span: String(span), hung: "true" },
    ["", "_red", "_towel", "_socks"].map((suffix, i) =>
      model(name + "_hung" + suffix, () => laundry(i + 1, span), { depth }),
    ),
  );
}
state("washing_line", line);
for (const half of ["top", "bottom"])
  for (const hinge of ["left", "right"]) {
    const name = "jail_door_" + half + "_" + hinge;
    model(name, () => door(half === "top", hinge === "left"), { hinge, particle: "iron_block" });
    // Opening the door swaps the handle end in the rotated coordinate frame.
    const opposite = hinge === "left" ? "right" : "left";
    json("models/block/" + name + "_open", { parent: ref("jail_door_" + half + "_" + opposite) });
  }

for (const [wood, colors] of Object.entries(timbers))
  atlas(
    wood,
    4,
    colors.flatMap((c) => [
      [c, 1],
      [c, 2],
    ]),
  );
atlas("paint", 16, swatches);
console.log("Wrote", names.size, "block models and", swatches.length, "material swatches.");
