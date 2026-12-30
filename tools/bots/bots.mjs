import { createBot } from "mineflayer";

const allowedHosts = new Set(["127.0.0.1", "localhost", "::1"]);
const args = parseArgs(process.argv.slice(2));

if (args.help) {
  printUsage();
  process.exit(0);
}

if (!allowedHosts.has(args.host)) {
  console.error("Test bots may connect only to localhost; refusing remote host.");
  process.exit(2);
}
if (!Number.isInteger(args.count) || args.count < 2 || args.count > 8) {
  console.error("--count must be an integer from 2 to 8.");
  process.exit(2);
}
if (!Number.isInteger(args.port) || args.port < 1 || args.port > 65535) {
  console.error("--port must be an integer from 1 to 65535.");
  process.exit(2);
}
if (!Number.isInteger(args.duration) || args.duration < 1 || args.duration > 3600) {
  console.error("--duration-seconds must be an integer from 1 to 3600.");
  process.exit(2);
}
if (!/^[A-Za-z0-9]{1,10}$/.test(args.prefix)) {
  console.error("--prefix must contain 1-10 ASCII letters or digits.");
  process.exit(2);
}

const bots = [];
let stopping = false;
let durationTimer;

function stop(exitCode = 0) {
  if (stopping) return;
  stopping = true;
  process.exitCode = exitCode;
  clearTimeout(durationTimer);
  for (const bot of bots) {
    if (bot.player) bot.quit("ZoneWars test run finished");
  }
}

process.on("SIGINT", () => stop());
process.on("SIGTERM", () => stop());

try {
  for (let index = 1; index <= args.count; index++) {
    const username = `${args.prefix}${String(index).padStart(2, "0")}`;
    const bot = createBot({
      host: args.host,
      port: args.port,
      username,
      auth: "offline",
    });
    bots.push(bot);
    bot.on("message", (message) => console.log(`[${username}] ${message.toString()}`));
    bot.on("error", (error) => console.error(`[${username}] ${error.message}`));
    bot.on("end", () => console.log(`[${username}] disconnected`));
  }

  await Promise.all(bots.map((bot, index) => waitForSpawn(bot, `${args.prefix}${String(index + 1).padStart(2, "0")}`)));
  console.log(`${bots.length} passive player clients connected; no movement or combat AI is enabled.`);
  console.log(`They will stay online for up to ${args.duration} seconds or until interrupted.`);
  durationTimer = setTimeout(() => stop(), args.duration * 1000);
} catch (error) {
  console.error(`Test bot startup failed: ${error.message}`);
  stop(1);
}

function waitForSpawn(bot, username) {
  return new Promise((resolve, reject) => {
    const timeout = setTimeout(() => reject(new Error(`${username} did not spawn within 30 seconds.`)), 30000);
    bot.once("error", (error) => {
      clearTimeout(timeout);
      reject(error);
    });
    bot.once("spawn", () => {
      clearTimeout(timeout);
      setTimeout(() => {
        if (bot.player) bot.chat("/queue");
      }, 500);
      console.log(`[${username}] spawned and queued`);
      resolve();
    });
    bot.once("kicked", (reason) => {
      clearTimeout(timeout);
      reject(new Error(`${username} was kicked: ${String(reason)}`));
    });
    bot.once("end", () => {
      clearTimeout(timeout);
      if (!bot.player) reject(new Error(`${username} disconnected before spawning.`));
    });
  });
}

function parseArgs(argv) {
  const parsed = {
    host: "127.0.0.1",
    port: 25585,
    count: 2,
    prefix: "StormTest",
    duration: 900,
    help: false,
  };
  for (let index = 0; index < argv.length; index++) {
    const value = argv[index];
    if (value === "--help" || value === "-h") parsed.help = true;
    else if (value === "--host") parsed.host = argv[++index];
    else if (value === "--port") parsed.port = Number(argv[++index]);
    else if (value === "--count") parsed.count = Number(argv[++index]);
    else if (value === "--prefix") parsed.prefix = argv[++index];
    else if (value === "--duration-seconds") parsed.duration = Number(argv[++index]);
    else throw new Error(`Unknown option: ${value}`);
  }
  return parsed;
}

function printUsage() {
  console.log("Usage: npm start -- [--host 127.0.0.1] [--port 25585] [--count 2-8]");
  console.log("       [--prefix StormTest] [--duration-seconds 900]");
  console.log("Connects passive offline-protocol clients to localhost only; each issues /queue once.");
}
