// 1v1Arena gercek sunucu entegrasyon testi (mineflayer botlari + RCON)
'use strict';

const {
  VERSION, Y, Vec3, sleep, check, rc, waitFor, makeBot, mark, waitMsg, inArea, nearSpawn, blockIs, itemsInArena, enterBoth,
  connect, pickBotVersion, finish,
} = require('./lib');

const HAS_WE = process.argv[3] === '1';

async function smokeOnly() {
  console.log(`mineflayer ${VERSION} surumunu desteklemiyor: sadece konsol testi yapiliyor.`);
  await check('Konsol: /1v1 liste', async () => /Arena Listesi/.test(await rc('1v1 liste')));
  await check('Konsol: /1v1 reload', async () => /yenilendi/.test(await rc('1v1 reload')));
  await check('Konsol: /1v1 olustur oyuncu gerektirir', async () => /sadece oyuncular/.test(await rc('1v1 olustur x')));
}

async function main() {
  await connect();
  console.log(`== 1v1Arena entegrasyon testi | Paper ${VERSION} | WorldEdit: ${HAS_WE ? 'var' : 'yok'} ==`);

  await check('Plugin yuklu ve konsol komutu calisiyor', async () => /Arena Listesi/.test(await rc('1v1 liste')));

  if (!(await pickBotVersion())) {
    await smokeOnly();
    return;
  }

  let A = await makeBot('ArenaA');
  let B = await makeBot('ArenaB');
  await rc('op ArenaA');
  await rc(`tp ArenaA 5 ${Y} -10`);
  await rc(`tp ArenaB 6 ${Y} -12`);
  if (!(await waitFor(async () => /filled/i.test(await rc(`fill -1 ${Y - 1} -1 11 ${Y + 5} 11 minecraft:glass hollow`)), 20000, 1000))) throw new Error('oda kurulamadi');
  await rc(`fill 5 ${Y} -1 5 ${Y + 1} -1 minecraft:air`);
  await rc('gamemode creative ArenaA');
  await sleep(1000);
  A.creative.startFlying();

  // ---------------------------------------------------------------- kurulum
  console.log('-- Kurulum');
  await check('Secim yokken olustur reddedilir', async () => {
    mark(A);
    A.chat('/1v1 olustur test1');
    return waitMsg(A, 'Once alan sec');
  });
  await check('Gecersiz arena ismi reddedilir', async () => {
    mark(A);
    A.chat('/1v1 olustur a.b');
    return waitMsg(A, 'Arena ismi sadece');
  });
  await check('pos1/pos2 ile arena olusturma', async () => {
    mark(A);
    await rc(`tp ArenaA 0 ${Y} 0`);
    await sleep(800);
    A.chat('/1v1 pos1');
    await waitMsg(A, '1. nokta ayarlandi');
    await rc(`tp ArenaA 10 ${Y + 6} 10`);
    await sleep(800);
    A.chat('/1v1 pos2');
    await waitMsg(A, '2. nokta ayarlandi');
    A.chat('/1v1 olustur test1');
    return waitMsg(A, 'test1 isimli arena basariyla olusturuldu');
  });
  await check('Ayni isimde arena reddedilir (buyuk/kucuk harf)', async () => {
    mark(A);
    A.chat('/1v1 olustur TEST1');
    return waitMsg(A, 'zaten mevcut');
  });
  await check('Uygunsuz kapi blogu (SAND) reddedilir', async () => {
    mark(A);
    A.chat('/1v1 arena test1 sand');
    return waitMsg(A, 'kapi icin uygun degil');
  });
  await check('Kapi ayarlama (kucuk harfli blok ismi)', async () => {
    mark(A);
    await rc(`tp ArenaA 5 ${Y} -1`);
    await sleep(800);
    A.chat('/1v1 pos1');
    await waitMsg(A, '1. nokta ayarlandi');
    await rc(`tp ArenaA 5 ${Y + 1} -1`);
    await sleep(800);
    A.chat('/1v1 pos2');
    await waitMsg(A, '2. nokta ayarlandi');
    A.chat('/1v1 arena test1 iron_bars');
    return waitMsg(A, 'KAPI AYARLANDI');
  });
  await check('Spawn ayarlama', async () => {
    mark(A);
    await rc(`tp ArenaA 5 ${Y} -10`);
    await sleep(800);
    A.chat('/1v1 setspawn');
    return waitMsg(A, 'Spawn noktasi ayarlandi');
  });
  A.creative.stopFlying();
  await rc('gamemode survival ArenaA');
  await sleep(1500);

  // ---------------------------------------------------------------- tur 1: olum
  console.log('-- Tur 1: olumle biten mac');
  await check('Ilk oyuncu lobiye katilir', async () => {
    mark(A);
    await rc(`tp ArenaA 2 ${Y} 5`);
    await waitMsg(A, 'arenasina katildin');
    return waitMsg(A, 'Rakip bekleniyor');
  });
  await check('Ikinci oyuncu gelince mac baslar', async () => {
    mark(A, B);
    await rc(`tp ArenaB 8 ${Y} 5`);
    await waitMsg(A, '1v1 basladi');
    return waitMsg(B, '1v1 basladi');
  });
  await check('Kapi kapandi (IRON_BARS)', async () => (await blockIs(5, Y, -1, 'iron_bars')) && (await blockIs(5, Y + 1, -1, 'iron_bars')));
  await check('Mac sirasinda komut engellenir', async () => {
    mark(B);
    B.chat('/me merhaba');
    return waitMsg(B, 'komut kullanamazsin');
  });
  await check('Mac sirasinda /1v1 komutuna izin var', async () => {
    mark(B);
    B.chat('/1v1 liste');
    return waitMsg(B, 'Arena Listesi');
  });
  await check('Mac sirasinda arenadan isinlanarak kacilamaz', async () => {
    await rc(`tp ArenaB 5 ${Y} -10`);
    await sleep(1500);
    return inArea(B);
  });
  await check('Mac sirasinda kapi kirilamaz', async () => {
    await rc('give ArenaB minecraft:diamond_pickaxe 1');
    await rc(`tp ArenaB 5 ${Y} 0`);
    await sleep(1500);
    const pick = B.inventory.items().find((i) => i.name === 'diamond_pickaxe');
    if (pick) await B.equip(pick, 'hand');
    mark(B);
    const blk = B.blockAt(new Vec3(5, Y, -1));
    if (!blk) throw new Error('kapi blogu gorunmuyor');
    try {
      await Promise.race([B.dig(blk, true), sleep(6000)]);
    } catch (_) { /* iptal edilen kazma */ }
    await sleep(1000);
    if (!(await blockIs(5, Y, -1, 'iron_bars'))) throw new Error('kapi blogu kirildi');
    return waitMsg(B, 'kapi kirilamaz', 3000);
  });
  await check('Mac sirasinda binek kullanilamaz', async () => {
    const summoned = await rc(`summon minecraft:oak_boat 6 ${Y} 2`);
    if (!/summoned/i.test(summoned)) await rc(`summon minecraft:boat 6 ${Y} 2`);
    await sleep(1000);
    const boat = Object.values(B.entities).find((e) => e.name && /boat/i.test(e.name) && e.position.distanceTo(B.entity.position) < 6);
    if (!boat) throw new Error('tekne bulunamadi');
    B.mount(boat);
    await sleep(1500);
    const mounted = !!B.vehicle;
    await rc('kill @e[type=!player,type=!item]');
    return !mounted;
  });
  await rc('give ArenaB minecraft:diamond 3');
  await sleep(500);
  mark(A, B);
  await rc('kill ArenaB');
  await check('Rakip olunce kazanan bildirilir', () => waitMsg(A, 'KAZANDIN'));
  await check('Olen oyuncu spawn noktasinda dogar', () => waitFor(() => nearSpawn(B), 10000));
  await check('Olen oyuncunun itemleri arenaya duser', () => itemsInArena());
  await check('Kazanan item toplarken kapi kapali kalir', () => blockIs(5, Y, -1, 'iron_bars'));
  await check('Kazanan item toplarken komut engellenir', async () => {
    mark(A);
    A.chat('/me test');
    return waitMsg(A, 'komut kullanamazsin');
  });
  await check('Olen oyuncunun komutlari serbest', async () => {
    mark(B);
    B.chat('/me serbest');
    await sleep(1500);
    return !B.msgs.slice(B.mark).some((m) => m.includes('komut kullanamazsin'));
  });
  await check('Bekleme sonunda kazanan spawn noktasina gider', () => waitFor(() => nearSpawn(A), 15000));
  await check('Mac bitince kapi acilir', () => blockIs(5, Y, -1, 'air'));
  await rc('kill @e[type=item]');

  // ---------------------------------------------------------------- tur 2: sure doldu
  console.log('-- Tur 2: sure dolunca berabere');
  await sleep(1500);
  await rc(`setblock 1 ${Y} 9 minecraft:dirt`);
  await check('Mac yokken yetkisiz oyuncu arena blogunu kiramaz', async () => {
    mark(B);
    await rc(`tp ArenaB 2 ${Y} 9`);
    await sleep(1200);
    try {
      await Promise.race([B.dig(B.blockAt(new Vec3(1, Y, 9)), true), sleep(4000)]);
    } catch (_) { /* iptal edilen kazma */ }
    await sleep(500);
    if (!(await blockIs(1, Y, 9, 'dirt'))) throw new Error('blok kirildi');
    await waitMsg(B, 'Arenanin bloklarina dokunamazsin');
    await rc(`tp ArenaB 6 ${Y} -12`);
    await sleep(800);
    return true;
  });
  await rc('clear ArenaB');
  await rc('give ArenaB minecraft:shulker_box 1');
  await rc('give ArenaB minecraft:chest 1');
  await sleep(800);
  await check('Ikinci mac baslar', () => enterBoth(A, B));
  await check('Arenanin blogu macta kirilabilir ama item vermez', async () => {
    await rc(`tp ArenaA 2 ${Y} 9`);
    await sleep(1000);
    await Promise.race([A.dig(A.blockAt(new Vec3(1, Y, 9)), true), sleep(4000)]);
    await sleep(500);
    if (!(await blockIs(1, Y, 9, 'air'))) throw new Error('blok kirilamadi');
    return !(await itemsInArena());
  });
  await check('Macta sandik ve shulker konabilir', async () => {
    const put = async (item, x, z) => {
      await B.equip(B.inventory.items().find((i) => i.name === item), 'hand');
      await B.placeBlock(B.blockAt(new Vec3(x, Y - 1, z)), new Vec3(0, 1, 0)).catch(() => {});
      await sleep(400);
      return blockIs(x, Y, z, item);
    };
    if (!(await put('shulker_box', 7, 3))) throw new Error('shulker konamadi');
    if (!(await put('chest', 9, 3))) throw new Error('sandik konamadi');
    await rc(`data merge block 7 ${Y} 3 {Items:[{Slot:0b,id:"minecraft:emerald",Count:5b,count:5}]}`);
    await rc(`data merge block 9 ${Y} 3 {Items:[{Slot:0b,id:"minecraft:gold_ingot",Count:7b,count:7}]}`);
    return true;
  });
  await rc(`fill 2 ${Y + 5} 2 4 ${Y + 5} 4 minecraft:air`);
  await rc(`setblock 3 ${Y} 7 minecraft:stone`);
  await rc(`setblock 6 ${Y} 8 minecraft:water`);
  await check('Sure dolunca berabere mesaji', () => waitMsg(A, 'Sure doldu', 25000));
  await check('Berabere sonrasi iki oyuncu da spawn noktasinda', () => waitFor(() => nearSpawn(A) && nearSpawn(B), 8000));
  await check('Berabere sonrasi kapi acik', () => blockIs(5, Y, -1, 'air'));
  await check('Arena mac oncesi haline dondu', async () => {
    const back = async () => (await blockIs(3, Y, 7, 'air')) && (await blockIs(6, Y, 8, 'air')) && (await blockIs(7, Y, 8, 'air'))
      && (await blockIs(3, Y + 5, 3, 'glass')) && (await blockIs(1, Y, 9, 'dirt')) && (await blockIs(7, Y, 3, 'air')) && (await blockIs(9, Y, 3, 'air'));
    return waitFor(back, 8000, 500);
  });
  await check('Konulan sandik ve shulker icindekilerle sahibine dondu', async () => {
    await sleep(500);
    const names = B.inventory.items().map((i) => `${i.name}x${i.count}`).sort().join(',');
    if (names !== 'chestx1,gold_ingotx7,shulker_boxx1') throw new Error(names);
    const box = 'data get entity ArenaB Inventory[{id:"minecraft:shulker_box"}]';
    const inv = (await rc(`${box}.components."minecraft:container"[0].item`)) + (await rc(`${box}.tag.BlockEntityTag.Items[0]`));
    return /emerald/.test(inv);
  });
  await rc(`setblock 1 ${Y} 9 minecraft:air`);
  await rc('clear ArenaB');
  await check('Kalici yedek alinir ve geri yuklenir', async () => {
    await rc('gamemode creative ArenaA');
    mark(A);
    A.chat('/1v1 yedek al test1');
    await waitMsg(A, 'yedegi alindi');
    await rc(`fill 2 ${Y} 2 8 ${Y + 2} 8 minecraft:stone`);
    mark(A);
    A.chat('/1v1 yedek yukle test1');
    await waitMsg(A, 'Degisen blok: 147');
    await rc('gamemode survival ArenaA');
    return blockIs(5, Y + 1, 5, 'air');
  });

  // ---------------------------------------------------------------- tur 3: oyundan cikma
  console.log('-- Tur 3: mac sirasinda oyundan cikma');
  await sleep(1500);
  await rc('give ArenaB minecraft:diamond 2');
  await check('Ucuncu mac baslar', () => enterBoth(A, B));
  mark(A);
  B.quit();
  await check('Cikan oyuncu icin rakibe bildirim', () => waitMsg(A, 'oyundan cikti'));
  await check('Cikan oyuncuya karsi kazanma', () => waitMsg(A, 'KAZANDIN'));
  await check('Cikan oyuncunun itemleri arenaya duser', () => itemsInArena());
  await sleep(1000);
  B = await makeBot('ArenaB');
  await check('Cikan oyuncu geri girince spawn noktasinda', () => waitFor(() => nearSpawn(B), 15000));
  await check('Kazanan bekleme sonunda spawn noktasinda', () => waitFor(() => nearSpawn(A), 15000));
  await rc('kill @e[type=item]');

  // ---------------------------------------------------------------- tur 4: lobi, mesgul arena, bitir
  console.log('-- Tur 4: lobi ayrilma, dolu arena, /1v1 bitir');
  await sleep(1500);
  await check('Lobiden yuruyerek/isinlanarak ayrilma', async () => {
    mark(A);
    await rc(`tp ArenaA 2 ${Y} 5`);
    await waitMsg(A, 'arenasina katildin');
    await sleep(500);
    await rc(`tp ArenaA 5 ${Y} -10`);
    return waitMsg(A, 'Arenadan ayrildin');
  });
  await check('Lobi bosalinca arena BOS gorunur', async () => {
    mark(A);
    A.chat('/1v1 liste');
    return waitMsg(A, '[BOS]');
  });
  const C = await makeBot('ArenaC');
  await rc(`tp ArenaC 4 ${Y} -12`);
  await sleep(1000);
  await check('Dorduncu mac baslar', () => enterBoth(A, B));
  await check('Mac varken ucuncu oyuncu arenaya giremez', async () => {
    mark(C);
    await rc(`tp ArenaC 4 ${Y} 4`);
    await sleep(1500);
    await waitMsg(C, 'su an mac var');
    return !inArea(C);
  });
  await check('/1v1 bitir maci bitirir', async () => {
    mark(A);
    A.chat('/1v1 bitir test1');
    await waitMsg(A, 'tarafindan bitirildi');
    return waitFor(() => nearSpawn(A) && nearSpawn(B), 8000);
  });
  await check('/1v1 bitir sonrasi kapi acik', () => blockIs(5, Y, -1, 'air'));
  C.quit();

  // ---------------------------------------------------------------- tur 5: WorldEdit
  if (HAS_WE) {
    console.log('-- Tur 5: WorldEdit secimi');
    await rc('gamemode creative ArenaA');
    await sleep(1000);
    A.creative.startFlying();
    await rc(`tp ArenaA 20 ${Y} 0`);
    await sleep(800);
    mark(A);
    A.chat('//pos1');
    await sleep(1500);
    const weBroken = A.msgs.slice(A.mark).some((m) => m.includes('Unknown or incomplete command'));
    if (weBroken) {
      console.log('  [SKIP] WorldEdit bu sunucu surumunde calismiyor (komutlari kayitli degil); WorldEdit testi atlandi');
    }
    if (!weBroken) await check('WorldEdit secimiyle arena olusturma', async () => {
      await rc(`tp ArenaA 25 ${Y + 3} 5`);
      await sleep(800);
      A.chat('//pos2');
      await sleep(800);
      mark(A);
      A.chat('/1v1 olustur wetest');
      return waitMsg(A, 'wetest isimli arena basariyla olusturuldu');
    });
    if (!weBroken) await check('WorldEdit arenasini silme', async () => {
      mark(A);
      A.chat('/1v1 sil wetest');
      return waitMsg(A, 'basariyla silindi');
    });
    A.creative.stopFlying();
    await rc('gamemode survival ArenaA');
  }

  // ---------------------------------------------------------------- tur 6: yonetim
  console.log('-- Tur 6: reload / sil');
  await check('/1v1 reload', async () => {
    mark(A);
    A.chat('/1v1 reload');
    return waitMsg(A, 'Config dosyalari yenilendi');
  });
  await check('Reload sonrasi arena duruyor', async () => {
    mark(A);
    A.chat('/1v1 liste');
    return waitMsg(A, 'test1');
  });
  await check('Reload sonrasi mac yine calisir', () => enterBoth(A, B));
  await check('Mac varken arena silinince oyuncular cikarilir', async () => {
    mark(A);
    A.chat('/1v1 sil test1');
    await waitMsg(A, 'basariyla silindi');
    return waitFor(() => nearSpawn(A) && nearSpawn(B), 8000);
  });
  await check('Silinen arena kapisi acik', () => blockIs(5, Y, -1, 'air'));

  A.quit();
  B.quit();
  await sleep(1000);
}

finish(main());
