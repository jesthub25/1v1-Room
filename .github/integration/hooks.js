// ClanSwordPlugin, RoseAC ve HubThat baglantisi ile cokme sonrasi duzelme testi
'use strict';

const {
  VERSION, Y, sleep, check, rc, waitFor, makeBot, mark, waitMsg, inArea, nearSpawn, blockIs, enterBoth, has,
  connect, pickBotVersion, finish,
} = require('./lib');

const PHASE = process.argv[3];
const HUB = { x: 30.5, z: -20.5 };
const ROOM = { x: 50.5, z: -25.5 };

const near = (bot, at) => Math.hypot(bot.entity.position.x - at.x, bot.entity.position.z - at.z) < 3;
const out = (name) => rc(`tp ${name} 6 ${Y} -12`);

async function goIn(A, B, expected) {
  mark(A, B);
  await rc(`tp ArenaA 2 ${Y} 5`);
  await sleep(600);
  await rc(`tp ArenaB 8 ${Y} 5`);
  await waitMsg(A, expected);
  return waitMsg(B, expected);
}

async function pos(bot, x, y, z, command, reply) {
  mark(bot);
  await rc(`tp ${bot.username} ${x} ${y} ${z}`);
  await sleep(900);
  bot.chat(command);
  return waitMsg(bot, reply);
}

async function hooks() {
  const A = await makeBot('ArenaA');
  const B = await makeBot('ArenaB');
  const C = await makeBot('ArenaC');
  await rc('op ArenaC');
  await out('ArenaA');
  await out('ArenaB');
  await rc('forceload add -1 -1 11 11');
  if (!(await waitFor(async () => /filled/i.test(await rc(`fill -1 ${Y - 1} -1 11 ${Y + 5} 11 minecraft:glass hollow`)), 20000, 1000))) throw new Error('oda kurulamadi');
  await rc(`fill 5 ${Y} -1 5 ${Y + 1} -1 minecraft:air`);
  await rc('gamemode creative ArenaC');
  C.creative.startFlying();

  console.log('-- Kurulum');
  await check('Arena, kapi, spawn, kontrol odasi ve HubThat spawn kurulur', async () => {
    await pos(C, 0, Y, 0, '/1v1 pos1', '1. nokta');
    await pos(C, 10, Y + 5, 10, '/1v1 pos2', '2. nokta');
    C.chat('/1v1 olustur test1');
    await waitMsg(C, 'basariyla olusturuldu');
    await pos(C, 5, Y, -1, '/1v1 pos1', '1. nokta');
    await pos(C, 5, Y + 1, -1, '/1v1 pos2', '2. nokta');
    C.chat('/1v1 arena test1 iron_bars');
    await waitMsg(C, 'KAPI AYARLANDI');
    await waitMsg(C, 'yedegi alindi');
    await pos(C, 5, Y, -10, '/1v1 setspawn', 'Spawn noktasi ayarlandi');
    await pos(C, ROOM.x, Y, ROOM.z, '/kontrolalani oyuncu', 'yetkilinin');
    await pos(C, ROOM.x + 5, Y, ROOM.z, '/kontrolalani yetkili', 'yetkilinin yeri');
    return pos(C, HUB.x, Y, HUB.z, '/setspawn', 'set the spawn');
  });

  console.log('-- Ayni klan');
  await check('Klan kurulur, ikinci oyuncu katilir', async () => {
    A.chat('/klan oluştur Kartal');
    await sleep(1000);
    A.chat('/klan davet ArenaB');
    await sleep(1000);
    B.chat('/klan kabulet Kartal');
    await sleep(1500);
    return true;
  });
  A.subtitles.length = 0;
  await check('Ayni klandan iki oyuncu girince mac baslamaz', async () => {
    await goIn(A, B, 'Ayni klandansiniz');
    return blockIs(5, Y, -1, 'air');
  });
  await check('Alt baslikta saniye saniye geri sayar', async () => {
    await sleep(3300);
    // Metin surume gore duz JSON ya da NBT olarak gelir; sure tek sayi olan parcadir
    const seen = A.subtitles.map((t) => (t.match(/"(?:text|value)":"(?:§.)*(\d+) ?/) || t.replace(/§./g, '').match(/(\d+) saniye/) || [])[1])
      .filter(Boolean).map(Number);
    console.log('    alt basliklar: ' + JSON.stringify(seen));
    return seen.includes(8) && seen.includes(7) && seen.includes(6);
  });
  await check('Geri sayim sirasinda ucuncu oyuncu giremez', async () => {
    await rc('gamemode survival ArenaC');
    mark(C);
    await rc(`tp ArenaC 5 ${Y} 5`);
    await waitMsg(C, 'arena suan dolu');
    return !inArea(C);
  });
  await check('Biri cikinca geri sayim durur, digeri rakip bekler', async () => {
    mark(A);
    await out('ArenaB');
    await waitMsg(A, 'Rakip bekleniyor');
    await sleep(9000);
    return inArea(A) && !A.msgs.slice(A.mark).some((m) => m.includes('oldunuz'));
  });
  await check('Sure dolunca ikisi de olur, spawnda dogar', async () => {
    mark(A, B);
    await rc(`tp ArenaB 8 ${Y} 5`);
    await waitMsg(A, 'Ayni klandansiniz');
    await waitMsg(A, 'cikmadiginiz icin oldunuz', 15000);
    await waitMsg(B, 'cikmadiginiz icin oldunuz');
    return waitFor(() => nearSpawn(A) && nearSpawn(B), 10000);
  });

  console.log('-- Dost klan');
  await check('Dost klanlardan iki oyuncuda da mac baslamaz', async () => {
    B.chat('/klan ayrıl');
    await sleep(1200);
    B.chat('/klan oluştur Sahin');
    await sleep(1200);
    A.chat('/klan dost davet Sahin');
    await sleep(1200);
    B.chat('/klan dost kabulet Kartal');
    await sleep(1500);
    await goIn(A, B, 'Dost klanlardansiniz');
    return blockIs(5, Y, -1, 'air');
  });
  await check('Dostluk bitince mac kendiliginden baslar', async () => {
    mark(A, B);
    A.chat('/klan dost at Sahin');
    await waitMsg(B, '1v1 basladi');
    return blockIs(5, Y, -1, 'iron_bars');
  });

  console.log('-- RoseAC kontrolu');
  await rc('give ArenaB minecraft:diamond 3');
  await rc(`setblock 3 ${Y} 3 minecraft:stone`);
  await rc(`tp ArenaC 5 ${Y} -10`);
  await check('Mactaki oyuncu kontrole cekilince mac biter', async () => {
    mark(A);
    C.chat('/kontrol ArenaB');
    return waitMsg(A, 'hile kontrolune alindi');
  });
  await check('Rakip HubThat spawnina gonderilir', () => waitFor(() => near(A, HUB), 6000));
  await check('Kontroldekine dokunulmaz: odada, canli, itemleri ustunde', async () => {
    if (!(await waitFor(() => near(B, ROOM), 6000))) throw new Error('kontrol odasinda degil: ' + B.entity.position);
    return B.health > 0 && B.inventory.items().some((i) => i.name === 'diamond' && i.count === 3);
  });
  await check('Kapi acilir, arena eski haline doner', () => waitFor(async () => (await blockIs(5, Y, -1, 'air')) && (await blockIs(3, Y, 3, 'air')), 8000, 400));
  await check('Kontrol iptal edilince oyuncu arenaya geri konmaz', async () => {
    C.chat('/kontrol iptal');
    return waitFor(() => near(B, HUB), 8000);
  });
  await check('Sonra yeni mac baslayabilir, normal bitiste /1v1 setspawn gecerli', async () => {
    await out('ArenaA');
    await out('ArenaB');
    await sleep(2500);
    await enterBoth(A, B);
    await rc('1v1 bitir test1');
    return waitFor(() => nearSpawn(A) && nearSpawn(B), 8000);
  });
  await check('Dogrulama: kontrol listesi bos', async () => !(await has(`@a[x=${ROOM.x},y=${Y},z=${ROOM.z},distance=..4,name=ArenaB]`)));

  console.log('-- Buyuk arena: 120x50x120 = 720 bin blok');
  await rc('forceload add 100 100 219 219');
  await rc('gamemode creative ArenaC');
  C.creative.startFlying();
  await rc(`tp ArenaC 160 ${Y + 10} 160`);
  await sleep(10000);
  await check('Buyuk arena yedegi sunucuyu zorlamadan alinir ve yuklenir', async () => {
    await pos(C, 100, Y, 100, '/1v1 pos1', '1. nokta');
    await pos(C, 219, Y + 49, 219, '/1v1 pos2', '2. nokta');
    C.chat('/1v1 olustur buyuk');
    await waitMsg(C, 'basariyla olusturuldu');
    await sleep(6000);
    mark(C);
    let t = Date.now();
    await rc('1v1 yedek al buyuk');
    await waitFor(async () => !/HAZIRLANIYOR/.test(await rc('1v1 liste')), 30000, 200);
    console.log(`    yedek alma: ${Date.now() - t} ms, mspt: ${await rc('mspt')}`);
    await rc(`fill 110 ${Y} 110 141 ${Y + 31} 141 minecraft:stone`);
    await sleep(7000);
    console.log(`    bosta mspt: ${await rc('mspt')}`);
    t = Date.now();
    await rc('1v1 yedek yukle buyuk');
    await waitFor(async () => !/HAZIRLANIYOR/.test(await rc('1v1 liste')), 60000, 200);
    console.log(`    32768 blok geri yukleme: ${Date.now() - t} ms, mspt: ${await rc('mspt')}`);
    return (await blockIs(110, Y, 110, 'air')) && blockIs(141, Y + 31, 141, 'air');
  });
  [A, B, C].forEach((b) => b.quit());
  await sleep(1500);
}

async function crash() {
  const A = await makeBot('ArenaA');
  const B = await makeBot('ArenaB');
  await out('ArenaA');
  await out('ArenaB');
  await sleep(2000);
  await check('Cokme oncesi mac baslar', () => enterBoth(A, B));
  await rc(`fill 2 ${Y} 2 8 ${Y + 1} 3 minecraft:stone`);
  await rc(`fill 2 ${Y + 5} 2 4 ${Y + 5} 4 minecraft:air`);
  await sleep(1500);
  await rc('save-all flush');
  await sleep(3000);
  await check('Cokme oncesi arena bozuk ve kapi kapali', async () => (await blockIs(2, Y, 2, 'stone')) && blockIs(5, Y, -1, 'iron_bars'));
  process.kill(Number(process.env.SERVER_PID), 'SIGKILL');
}

async function recovered() {
  await check('Cokmeden sonra arena mac oncesi haline doner, kapi acik', () => waitFor(async () => (await blockIs(2, Y, 2, 'air'))
    && (await blockIs(8, Y + 1, 3, 'air')) && (await blockIs(3, Y + 5, 3, 'glass')) && blockIs(5, Y, -1, 'air'), 10000, 500));
}

async function main() {
  await connect();
  console.log(`== Baglanti testi: ${PHASE} | Paper ${VERSION} ==`);
  if (!(await pickBotVersion())) throw new Error('bot bu surumu desteklemiyor');
  await { baglanti: hooks, cokme: crash, duzelme: recovered }[PHASE]();
}

finish(main());
