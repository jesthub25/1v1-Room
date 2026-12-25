'use strict';

// Entegrasyon testlerinin ortak kismi: RCON, botlar, denetimler

const path = require('path');
const mineflayer = require(path.join(__dirname, 'node_modules', 'mineflayer'));
const { Rcon } = require(path.join(__dirname, 'node_modules', 'rcon-client'));
const { Vec3 } = require(path.join(__dirname, 'node_modules', 'vec3'));
const mcData = require(path.join(__dirname, 'node_modules', 'minecraft-data'));
const mcProtocol = require(path.join(__dirname, 'node_modules', 'minecraft-protocol'));
const supported = mcData.supportedVersions.pc;

const VERSION = process.argv[2];

// 1.18+ dunyalari y=-64'ten baslar (superflat zemin -61); 1.16-1.17'de zemin y=3
const NEW_WORLD = (() => {
  const p = (process.argv[2] || '').split('.').map((x) => parseInt(x, 10) || 0);
  return p[0] > 1 || p[1] >= 18;
})();
const Y = NEW_WORLD ? -60 : 4;
const SPAWN = { x: 5.5, y: Y, z: -9.5 };
const AREA = { minX: 0, maxX: 10, minZ: 0, maxZ: 10 };

const failures = [];
const state = { passed: 0, rcon: null, botVersion: VERSION };

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function ok(name) {
  state.passed++;
  console.log(`  [OK]   ${name}`);
}

function fail(name, detail) {
  failures.push(name);
  console.log(`  [FAIL] ${name}${detail ? ' -> ' + detail : ''}`);
}

async function check(name, fn) {
  try {
    const res = await fn();
    if (res === false) fail(name);
    else ok(name);
  } catch (e) {
    fail(name, e && e.message ? e.message : String(e));
  }
}

async function rc(cmd) {
  const res = await state.rcon.send(cmd);
  console.log(`  rcon> ${cmd}${res ? ' => ' + res.replace(/§./g, '').trim() : ''}`);
  return res.replace(/§./g, '');
}

async function waitFor(pred, timeout = 8000, step = 100) {
  const end = Date.now() + timeout;
  while (Date.now() < end) {
    try {
      if (await pred()) return true;
    } catch (_) { /* tekrar dene */ }
    await sleep(step);
  }
  return false;
}

function makeBot(name) {
  return new Promise((resolve, reject) => {
    const bot = mineflayer.createBot({
      host: '127.0.0.1',
      port: 25565,
      username: name,
      version: state.botVersion,
      auth: 'offline',
      checkTimeoutInterval: 120000,
    });
    bot.msgs = [];
    bot.mark = 0;
    bot.on('messagestr', (m, position) => {
      if (position === 'game_info') return; // action bar
      bot.msgs.push(m);
      console.log(`    [${name}] ${m}`);
    });
    // Ekrandaki alt basliklar; ekrana yazilinca sure sayaci buradan okunur
    bot.subtitles = [];
    bot.on('title', (t, type) => {
      if (type === 'subtitle') bot.subtitles.push(typeof t === 'string' ? t : JSON.stringify(t));
    });
    bot.on('error', (e) => console.log(`    [${name}] error: ${e.message}`));
    bot.on('kicked', (r) => console.log(`    [${name}] kicked: ${JSON.stringify(r)}`));
    const t = setTimeout(() => reject(new Error(`${name} spawn zaman asimi`)), 90000);
    bot.once('spawn', () => {
      clearTimeout(t);
      resolve(bot);
    });
  });
}

function mark(...bots) {
  for (const b of bots) b.mark = b.msgs.length;
}

async function waitMsg(bot, text, timeout = 8000) {
  const found = await waitFor(() => bot.msgs.slice(bot.mark).some((m) => m.includes(text)), timeout);
  if (!found) throw new Error(`"${text}" mesaji gelmedi (${bot.username})`);
  return true;
}

function inArea(bot) {
  const p = bot.entity.position;
  return p.x >= AREA.minX && p.x < AREA.maxX + 1 && p.z >= AREA.minZ && p.z < AREA.maxZ + 1;
}

function nearSpawn(bot) {
  const p = bot.entity.position;
  return Math.hypot(p.x - SPAWN.x, p.z - SPAWN.z) < 3 && Math.abs(p.y - SPAWN.y) < 3;
}

async function blockIs(x, y, z, id) {
  const r = await rc(`execute if block ${x} ${y} ${z} minecraft:${id}`);
  return /passed/i.test(r);
}

async function itemsInArena() {
  const r = await rc(`execute if entity @e[type=item,x=0,y=${Y - 1},z=0,dx=10,dy=10,dz=10]`);
  return /passed/i.test(r);
}

async function enterBoth(A, B) {
  mark(A, B);
  await rc(`tp ArenaA 2 ${Y} 5`);
  await sleep(600);
  await rc(`tp ArenaB 8 ${Y} 5`);
  await waitMsg(A, '1v1 basladi');
  await waitMsg(B, '1v1 basladi');
}

async function has(selector) {
  return /passed/i.test(await rc(`execute if entity ${selector}`));
}

/** RCON'a baglanir. */
async function connect() {
  state.rcon = await Rcon.connect({ host: '127.0.0.1', port: 25575, password: 'test' });
}

/** Botlarin bu sunucuya baglanabilecegi surumu secer. @return bulunamadiysa false */
async function pickBotVersion() {
  if (supported.includes(VERSION)) return true;
  let alt = null;
  try {
    const ping = await mcProtocol.ping({ host: '127.0.0.1', port: 25565 });
    const proto = ping && ping.version ? ping.version.protocol : null;
    const same = (mcData.postNettyVersionsByProtocolVersion.pc[proto] || []).map((v) => v.minecraftVersion);
    alt = same.find((v) => supported.includes(v)) || null;
    console.log(`Sunucu protokolu ${proto}; ayni protokollu desteklenen surum: ${alt || 'yok'}`);
  } catch (e) {
    console.log('Ping basarisiz: ' + e.message);
  }
  if (alt) state.botVersion = alt;
  return alt !== null;
}

function finish(promise) {
  promise
    .catch((e) => fail('Beklenmeyen test hatasi', e && e.stack ? e.stack : String(e)))
    .finally(async () => {
      try { if (state.rcon) await state.rcon.end(); } catch (_) { /* yok say */ }
      console.log(`\nSonuc: ${state.passed} basarili, ${failures.length} basarisiz`);
      if (failures.length) console.log('Basarisiz: ' + failures.join(' | '));
      process.exit(failures.length ? 1 : 0);
    });
}

module.exports = {
  VERSION, Y, SPAWN, AREA, Vec3, sleep, check, rc, waitFor, makeBot, mark, waitMsg, inArea, nearSpawn, blockIs,
  itemsInArena, enterBoth, has, connect, pickBotVersion, finish,
};
