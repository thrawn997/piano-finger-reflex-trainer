#!/usr/bin/env node
// Pictures, or a video, of a film of the room as seen from the player's seat. See docs/development.md.
//
//   node tools/glasses_view/shoot.mjs FILM OUT FRAMES [view settings] [--video FPS]
//
// FRAMES is "all", "10-60" or "0,12,-1". Settings are those view.js reads, such as "look=.16,.93,-1&fov=60".
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import http from 'node:http';
import { createRequire } from 'node:module';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const [film, out, which, settings = '', ...rest] = process.argv.slice(2);
if (!which) { console.error('usage: shoot.mjs FILM OUT FRAMES [view settings] [--video FPS]'); process.exit(2); }
const here = path.dirname(fileURLToPath(import.meta.url));
const assets = path.join(here, '../../app/src/main/assets');
// Neither library is part of the app: they are taken from NODE_LIBS, a folder where npm has installed them, or from npm's own.
const libs = [process.env.NODE_LIBS, path.join(path.dirname(process.execPath), '../lib')].filter(Boolean).map(dir => path.join(dir, 'node_modules'));
const lib = name => libs.map(dir => path.join(dir, name)).find(fs.existsSync) ?? (console.error(`${name} is missing: npm install ${name}, and set NODE_LIBS to the folder it is in`), process.exit(2));
const { chromium } = createRequire(import.meta.url)(lib('playwright'));

const types = { '.html': 'text/html', '.js': 'text/javascript', '.json': 'application/json', '.png': 'image/png', '.glb': 'model/gltf-binary' };
const roots = { three: lib('three'), film: path.resolve(film), studio: path.join(assets, 'studio'), stage: path.join(assets, 'stage') };
const server = http.createServer((request, response) => {
  const url = decodeURIComponent(new URL(request.url, 'http://x').pathname);
  const [, root, ...under] = url.split('/');
  const file = roots[root] ? path.join(roots[root], ...under) : path.join(here, url === '/' ? 'index.html' : url);
  fs.readFile(file, (error, data) => {
    response.writeHead(error ? 404 : 200, { 'content-type': types[path.extname(file)] ?? 'application/octet-stream' });
    response.end(data);
  });
});
await new Promise(done => server.listen(0, '127.0.0.1', done));

const view = new URLSearchParams(settings);
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] });
const page = await browser.newPage({ viewport: { width: +(view.get('w') ?? 1600), height: +(view.get('h') ?? 900) } });
page.on('pageerror', error => { console.error(error.message); process.exitCode = 1; });
page.on('console', message => { if (message.type() === 'error') console.error(message.text()); });
await page.goto(`http://127.0.0.1:${server.address().port}/?${settings}`);
await page.waitForFunction('window.ready', null, { timeout: 60_000 });
const count = await page.evaluate('window.frames_');
const range = which.match(/^(\d+)-(\d+)$/);
const list = which === 'all' ? [...Array(count).keys()]
  : range ? [...Array(count).keys()].filter(i => i >= range[1] && i <= range[2])
  : which.split(',').map(i => +i < 0 ? count + +i : +i);

const fps = rest[0] === '--video' ? rest[1] ?? '30' : null;
const video = fps && spawn('ffmpeg', ['-y', '-loglevel', 'error', '-f', 'image2pipe', '-framerate', fps, '-c:v', 'mjpeg', '-i', '-',
  '-c:v', 'libx264', '-pix_fmt', 'yuv420p', '-crf', '18', '-movflags', '+faststart', `${out}.mp4`], { stdio: ['pipe', 'inherit', 'inherit'] });
for (const index of list) {
  const picture = await page.evaluate(async ([i, type]) => { await window.draw(i); return document.querySelector('canvas').toDataURL(type, .95); }, [index, fps ? 'image/jpeg' : 'image/png']);
  const data = Buffer.from(picture.split(',')[1], 'base64');
  if (!video) fs.writeFileSync(`${out}-${String(index).padStart(4, '0')}.png`, data);
  else if (!video.stdin.write(data)) await new Promise(done => video.stdin.once('drain', done));
}
if (video) { video.stdin.end(); await new Promise(done => video.on('close', done)); }
console.log(`${list.length} of ${count} frames: ${out}${video ? '.mp4' : '-*.png'}`);
await browser.close();
server.close();
