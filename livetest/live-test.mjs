// Live test: starts a real Paper or Folia server, joins it with a real player
// and checks what the unit tests cannot (portals, teleports, world unloading).
//
//   node live-test.mjs <server folder> [--no-bot] [--mc <client version>] [--java <java>]
//
// The folder needs server.jar, an accepted eula.txt, online-mode=false and the
// VWorld jar in plugins/. Use a throwaway server: the test creates and deletes
// worlds named vt_*.
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';

const args = process.argv.slice(2);
const dir = path.resolve(args[0] ?? '.');
const withBot = !args.includes('--no-bot');
const java = args.includes('--java') ? args[args.indexOf('--java') + 1] : 'java';
const label = path.basename(dir);
const port = +/^server-port=(\d+)/m.exec(fs.readFileSync(path.join(dir, 'server.properties'), 'utf8'))[1];
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));

let output = '', child, failed = 0, passed = 0;
const say = (...parts) => console.log(`[${label}]`, ...parts);
function check(name, ok, detail = '') {
  ok ? passed++ : failed++;
  say(ok ? 'PASS' : 'FAIL', name, ok ? '' : detail);
}
async function until(test, ms, step = 50) {
  for (const end = Date.now() + ms; Date.now() < end; await sleep(step)) if (test()) return true;
  return !!test();
}
async function boot() {
  output = '';
  child = spawn(java, ['-Xms512M', '-Xmx1500M', '-jar', 'server.jar', 'nogui'], { cwd: dir });
  for (const stream of [child.stdout, child.stderr]) {
    stream.on('data', data => { output += data.toString().replace(/\x1b\[[0-9;]*m/g, ''); });
  }
  if (!await until(() => /Done \(/.test(output) || child.exitCode !== null, 240_000) || child.exitCode !== null) {
    say('server did not start\n' + output.slice(-3000));
    process.exit(2);
  }
}
/** Sends console commands and returns what the server printed until it matched. */
async function run(commands, expected, ms = 60_000) {
  const start = output.length;
  for (const command of [].concat(commands)) child.stdin.write(command + '\n');
  if (expected) await until(() => expected.test(output.slice(start)), ms);
  else await sleep(400);
  return output.slice(start);
}
async function expect(name, commands, expected, ms) {
  const reply = await run(commands, expected, ms);
  check(name, expected.test(reply), 'got: ' + reply.slice(-500));
  return reply;
}
async function stop() {
  child.stdin.write('stop\n');
  check('server stops cleanly', await until(() => child.exitCode !== null, 60_000) && child.exitCode === 0);
}
process.on('exit', () => { if (child?.exitCode === null) child.kill(); });

const folderOf = name => [path.join(dir, name), path.join(dir, 'world', 'dimensions', 'minecraft', name)]
  .find(candidate => fs.existsSync(candidate));

await boot();
const version = /(?:Folia|Paper) version ([^\n]*)/.exec(output)?.[1] ?? '';
const folia = /Folia/i.test(/This server is running (\S+)/.exec(output)?.[1] ?? label);
say('started', version, folia ? '(Folia)' : '(Paper)');

// ---- world types and seeds
const created = name => new RegExp(`World ${name} was created`);
await expect('create void', 'vworld create vt_void void', created('vt_void'));
await expect('create flat with seed', 'vworld create vt_flat flat 777', created('vt_flat'));
await expect('create normal with seed', 'vworld create vt_normal normal 777', created('vt_normal'), 60_000);
await expect('create nether', 'vworld create vt_nether nether', created('vt_nether'), 60_000);
await expect('create end', 'vworld create vt_end end', created('vt_end'), 60_000);
await expect('nether environment', 'vworld world vt_nether info', /Environment: NETHER/);
await expect('end environment', 'vworld world vt_end info', /Environment: THE_END/);
await expect('end spawn is on the platform', 'vworld world vt_end info', /Spawn: 100, 49, 8/);
await expect('void spawn is on the platform', 'vworld world vt_void info', /Spawn: 0, 60, 0\s/);
await expect('the seed is used', 'execute in minecraft:vt_normal run seed', /Seed: \[777\]/);
await expect('unknown type is refused', 'vworld create vt_x amplified', /Unknown world type/);

// ---- importing folders
await expect('unload before copying', 'vworld world vt_flat unload', /vt_flat was safely unloaded/);
const source = folderOf('vt_flat');
const copy = path.join(path.dirname(source), 'vt_copy');
const skipLock = file => path.basename(file) !== 'session.lock';
fs.cpSync(source, copy, { recursive: true, filter: skipLock });
await expect('load again', 'vworld world vt_flat load', /vt_flat loaded successfully/);
if (fs.existsSync(path.join(copy, 'uid.dat'))) {
  await expect('a copy with the same id is refused', 'vworld import vt_copy flat', /is a copy of/);
  fs.rmSync(path.join(copy, 'uid.dat'));
  await expect('wrong dimension is refused', 'vworld import world_nether end', /is not a END|holds another/);
} else {
  // 26.x keeps the id in the dimension's own data.
  fs.rmSync(path.join(copy, 'data', 'paper'), { recursive: true, force: true });
}
await expect('import a folder', 'vworld import vt_copy flat', /vt_copy is now managed/);
await expect('imported world is loaded', 'vworld world vt_copy info', /Loaded: Yes/);
await expect('missing folder is explained', 'vworld import vt_nowhere flat', /No loaded world or world folder/);

// ---- trash numbers
await run('vworld world vt_copy delete', /vt_copy was moved to the trash/);
await run('vworld create vt_old void', created('vt_old'));
await run('vworld world vt_old delete', /vt_old was moved to the trash/);
const entries = +/Trash \((\d+)\)/.exec(await run('vworld trash list', /Trash \(\d+\)[\s\S]*2\. /))?.[1];
await expect('purge number 1', 'vworld trash purge 1 confirm', /vt_old was permanently deleted/);
await expect('repeating it deletes nothing else', 'vworld trash purge 1 confirm', /is not in the trash any more/);
await expect('one entry was purged', 'vworld trash list', new RegExp(`Trash \\(${entries - 1}\\)`));
await expect('restore', 'vworld trash restore vt_copy', /vt_copy restored/);

if (withBot) {
  const { default: mineflayer } = await import('mineflayer');
  const chat = [];
  const join = async name => {
    const bot = mineflayer.createBot({ host: '127.0.0.1', port, username: name, auth: 'offline',
      version: args.includes('--mc') ? args[args.indexOf('--mc') + 1] : false });
    bot.on('message', message => chat.push(message.toString()));
    // The library only exposes the dimension type; the packets name the world.
    const track = packet => { bot.world_name = String(packet.worldState?.name ?? packet.worldName).replace('minecraft:', ''); };
    bot._client.on('login', track);
    bot._client.on('respawn', track);
    // Leaving the End for the first time shows the credits until the client respawns.
    bot._client.on('game_state_change', packet => {
      if (packet.reason === 4 || packet.reason === 'win_game') {
        bot._client.write('client_command', { actionId: 0 });
        bot._client.write('client_command', { payload: 0 });
      }
    });
    bot.on('error', error => say('bot error', error.message));
    bot.on('kicked', reason => say('kicked', JSON.stringify(reason).slice(0, 200)));
    return { bot, joined: await until(() => bot.entity?.position, 25_000) };
  };
  const { bot, joined } = await join('LiveBot');
  check('player joins', joined);
  const where = () => bot.world_name;
  const arrives = (world, ms = 8000) => until(() => where() === world, ms);
  const teleport = async world => {
    await run(`vworld world ${world} teleport LiveBot`, /Teleported LiveBot|Could not|is being/);
    return arrives(world === 'world' ? 'overworld' : world);
  };

  for (const world of ['vt_nether', 'vt_end', 'vt_flat', 'vt_void']) {
    check(`teleport to ${world}`, await teleport(world), where());
    // Ask the server, not the bot: its simulated physics can start falling
    // before the chunk has arrived.
    const [x, y, z] = /Spawn: (-?\d+), (-?\d+), (-?\d+)/.exec(
      await run(`vworld world ${world} info`, /Spawn: [^\n]*\n/)).slice(1).map(Number);
    // "keep" only places the block where there is air, and works on Folia too.
    const isAir = async height => {
      const at = `execute in minecraft:${world} run setblock ${x} ${height} ${z}`;
      const wasAir = /Changed the block/.test(await run(`${at} minecraft:light keep`, /Changed the block|Could not set/, 3000));
      if (wasAir) await run(`${at} minecraft:air`, /Changed the block/, 3000);
      return wasAir;
    };
    check(`spawn of ${world} is safe to stand on`,
      !await isAir(y - 1) && await isAir(y) && await isAir(y + 1), `at ${x}, ${y}, ${z}`);
  }

  // ---- deleting a world VWorld does not manage must not move anyone
  await run('execute in minecraft:the_nether run tp LiveBot 0 200 0');
  if (await arrives('the_nether')) {
    await expect('delete refuses an unmanaged world', 'vworld world world_nether delete', /not registered as a/);
    await sleep(500);
    check('its players stay where they are', where() === 'the_nether', where());
  } else check('player reaches the server nether', false, where());

  // ---- a teleport while the world is unloading must never freeze the player
  const responsive = async () => {
    let packets = 0;
    const count = () => packets++;
    bot._client.on('packet', count);
    await until(() => packets > 0, 20_000); // new terrain can take a while
    bot._client.off('packet', count);
    return packets > 0;
  };
  // Vanilla /tp waits for new terrain, on Paper even on the main thread. Make
  // that terrain first, without an unload, so the rounds measure VWorld only.
  for (const at of [500, 900]) {
    const begun = Date.now();
    await run(`execute in minecraft:vt_normal run tp LiveBot ${at} 150 ${at}`, /Teleported LiveBot to/, 60_000);
    await until(() => where() === 'vt_normal', 60_000);
    await responsive();
    say(`    control: plain vanilla tp to new terrain took ${Date.now() - begun} ms`);
    await sleep(2000);
    await teleport('vt_void');
  }
  const rounds = [
    ['unload, then VWorld teleport', ['vworld world vt_normal unload', 'vworld world vt_normal teleport LiveBot']],
    ['VWorld teleport, then unload', ['vworld world vt_normal teleport LiveBot', 'vworld world vt_normal unload']],
    ['unload, then vanilla tp', ['vworld world vt_normal unload', 'execute in minecraft:vt_normal run tp LiveBot 500 150 500']],
    ['vanilla tp, then unload', ['execute in minecraft:vt_normal run tp LiveBot 900 150 900', 'vworld world vt_normal unload']],
    ['teleport, then delete', ['vworld world vt_normal teleport LiveBot', 'vworld world vt_normal delete']],
  ];
  for (const [name, commands] of rounds) {
    await teleport('vt_void');
    const reply = await run(commands,
      /vt_normal (was safely unloaded|was moved to the trash|could not be unloaded)|Could not unload|Move all players out of vt_normal/, 15_000);
    await sleep(600);
    check(`${name}: player keeps receiving packets`, await responsive(), reply.slice(-400));
    check(`${name}: player can still be moved`, await teleport('vt_flat'), reply.slice(-400));
    say('   ', reply.match(/vt_normal[^\n]*|Move all[^\n]*/g)?.slice(-3).join(' | '));
    await run('vworld world vt_normal load', /loaded|not registered/);
  }

  // ---- logging in to a world while it unloads
  await run('vworld create vt_login void', created('vt_login'));
  for (const delay of [40, 120, 250, 450]) {
    const first = await join('LoginBot');
    await run('vworld world vt_login teleport LoginBot', /Teleported LoginBot|Could not/);
    await until(() => first.bot.world_name === 'vt_login', 5000);
    first.bot.quit();
    await run([], /LoginBot left the game/, 5000);
    await sleep(500);
    const rejoining = join('LoginBot');
    await sleep(delay);
    const reply = await run('vworld world vt_login unload', /vt_login was safely|Move all|Could not unload/, 15_000);
    const second = await rejoining;
    await run('vworld world vt_flat teleport LoginBot', /Teleported LoginBot|Could not/);
    check(`login ${delay} ms before an unload does not freeze the player`,
      second.joined && await until(() => second.bot.world_name === 'vt_flat', 5000),
      `joined ${second.joined}, in ${second.bot.world_name}; ${reply.slice(-200)}`);
    say('   ', /safely/.test(reply) ? 'unloaded' : 'refused');
    second.bot.quit();
    await sleep(500);
    await run('vworld world vt_login load', /loaded/);
  }

  // ---- a second login of the same player replaces the first one
  for (const delay of [100, 400]) {
    const first = await join('LoginBot');
    await run('vworld world vt_login teleport LoginBot', /Teleported LoginBot|Could not/);
    await until(() => first.bot.world_name === 'vt_login', 5000);
    const rejoining = join('LoginBot');
    await sleep(delay);
    const reply = await run('vworld world vt_login unload', /vt_login was safely|Move all|Could not unload/, 15_000);
    const second = await rejoining;
    await run('vworld world vt_flat teleport LoginBot', /Teleported LoginBot|Could not/);
    check(`replacing a login ${delay} ms before an unload does not freeze the player`,
      second.joined && await until(() => second.bot.world_name === 'vt_flat', 5000),
      `joined ${second.joined}, in ${second.bot.world_name}; ${reply.slice(-200)}`);
    second.bot.quit();
    await sleep(500);
    await run('vworld world vt_login load', /loaded/);
  }
  await expect('no login keeps the world open afterwards', 'vworld world vt_login unload', /vt_login was safely/, 15_000);

  // ---- portal gate
  const portal = async (block, stay) => {
    await run('op LiveBot');
    await teleport('world');
    await run('gamemode creative LiveBot');
    await run('deop LiveBot');
    // Stand in the middle of the block: a Nether portal is thinner than a
    // block, and the world spawn is on a block corner.
    const p = bot.entity.position.floored();
    await run(`execute in minecraft:overworld run tp LiveBot ${p.x}.5 ${p.y} ${p.z}.5`.replace(/(-\d+)\.5/g, (_, n) => +n + 0.5), /Teleported/);
    await sleep(700);
    chat.length = 0;
    await run(`execute in minecraft:overworld run setblock ${p.x} ${p.y} ${p.z} ${block}`);
    await sleep(stay);
    await run(`execute in minecraft:overworld run setblock ${p.x} ${p.y} ${p.z} air`);
  };
  await run('vworld portal both close', /portals are now closed/);
  await portal('nether_portal', 3000);
  check('closed Nether keeps the player out', where() === 'overworld', where());
  check('and says so once per few seconds', [1, 2].includes(chat.filter(line => /Nether is closed/.test(line)).length), chat.join(' | '));
  await portal('end_portal', 2000);
  check('closed End keeps the player out', where() === 'overworld', where());
  check('and says so', chat.some(line => /End is closed/.test(line)), chat.join(' | '));
  await run('op LiveBot');
  await teleport('world');
  await run('deop LiveBot');
  await run('execute at LiveBot run summon minecraft:pig ~ ~ ~ {Tags:["vt_mount"],NoAI:1b}');
  if (/riding/.test(await run('ride LiveBot mount @e[type=minecraft:pig,tag=vt_mount,limit=1]', /riding|Unknown|No entity/, 3000))) {
    const p = bot.entity.position.floored();
    await run(`execute in minecraft:overworld run setblock ${p.x} ${p.y} ${p.z} end_portal`);
    await sleep(2000);
    await run(`execute in minecraft:overworld run setblock ${p.x} ${p.y} ${p.z} air`);
    check('closed End keeps a riding player out', where() === 'overworld', where());
    await run('ride LiveBot dismount');
  } else say('SKIP riding through a portal: /ride is not available here');
  await run('kill @e[tag=vt_mount]');
  // A pearl in a portal changes dimension and pulls its thrower after it.
  const pearl = async () => {
    await run('op LiveBot');
    await teleport('world');
    await run('deop LiveBot');
    const p = bot.entity.position.floored();
    const id = bot._client.uuid.replaceAll('-', '').match(/.{8}/g).map(part => parseInt(part, 16) | 0);
    const at = `execute in minecraft:overworld run setblock ${p.x + 3} ${p.y + 8} ${p.z}`;
    await run(`${at} end_portal`);
    const reply = await run('execute in minecraft:overworld run summon ender_pearl '
      + `${p.x + 3.5} ${p.y + 9.5} ${p.z + 0.5} {Owner:[I;${id}]}`, /Summoned/, 3000);
    if (!/Summoned/.test(reply)) return false;
    await sleep(2500);
    await run(`${at} air`);
    return true;
  };
  if (await pearl()) check('closed End keeps a pearl thrower out', where() === 'overworld', where());
  else say('SKIP pearl through a portal: /summon failed');
  await run('vworld portal both open', /portals are now open/);
  await portal('nether_portal', 3000);
  check('open Nether lets the player through', await arrives('the_nether', 20_000), where());
  await portal('end_portal', 2500);
  check('open End lets the player through', await arrives('the_end'), where());
  await run('vworld portal both close', /portals are now closed/);
  await run('execute in minecraft:the_end run tp LiveBot 100 50 0');
  await sleep(1500);
  await run('execute at LiveBot run setblock ~ ~ ~ end_portal');
  check('closed End still lets players out', await arrives('overworld', 16_000), where());
  await run('vworld portal both open', /portals are now open/);
  if (await pearl()) say('    control: a pearl through an open End portal leaves the thrower in', where());

  bot.quit();
  await sleep(1500);
  await expect('no ghost player is left', 'minecraft:list', /There are 0 of/);
  const again = await join('LiveBot');
  check('the same player can rejoin', again.joined);
  again.bot.quit();
  await sleep(500);
}

const errors = () => output.split('\n').filter(line => /(?:ERROR|SEVERE)\]|Exception/.test(line)
  // Slow terrain generation on a busy machine makes the watchdog dump threads.
  // Mojang's key server being out of reach is no plugin error either.
  && !/yggdrasil|minecraftservices|Minecraft Services|authlib|SocketTimeoutException/.test(line)
  && !/Watchdog|\[\d\d:\d\d:\d\d ERROR\]: (?:-{3}|\s|The server has not responded|Global region has not|Region #|Server thread dump|Current Thread|\[ChunkTaskScheduler\] Chunk)/.test(line));
check('no errors in the first run', errors().length === 0, '\n' + errors().slice(0, 12).join('\n'));
await stop();

// ---- restart: every managed world comes back with its type
await boot();
await until(() => /Auto-loaded managed world 'vt_end'/.test(output), 20_000);
for (const world of ['vt_void', 'vt_flat', 'vt_nether', 'vt_end', 'vt_copy']) {
  await expect(`${world} is loaded after a restart`, `vworld world ${world} info`, /Loaded: Yes/, 10_000);
}
await expect('delete after a restart', 'vworld world vt_flat delete', /vt_flat was moved to the trash/);
check('no errors in the second run', errors().length === 0, '\n' + errors().slice(0, 12).join('\n'));
await stop();
say(`${passed} passed, ${failed} failed`);
process.exit(failed ? 1 : 0);
