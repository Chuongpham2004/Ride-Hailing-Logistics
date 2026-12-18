// Starts the three apps side by side: customer :5173, driver :5174, staff :5175 (vite.config.ts).
// Ctrl+C stops all of them; if one exits (say its port is taken), the others are stopped too.
import { spawn } from 'node:child_process';
import { createRequire } from 'node:module';
import path from 'node:path';

// Vite's own entry run with this Node, without a shell in between, so kill() reaches the server
// itself on Windows too.
// vite/bin is not in the package's exports: find the package root, then the bin it declares.
const viteRoot = path.dirname(createRequire(import.meta.url).resolve('vite/package.json'));
const vite = path.join(viteRoot, 'bin', 'vite.js');
const apps = ['customer', 'driver', 'admin'];
const children = apps.map((mode) => spawn(process.execPath, [vite, '--mode', mode], { stdio: 'inherit' }));

let stopping = false;
function stopAll(code) {
  if (stopping) return;
  stopping = true;
  for (const child of children) if (child.exitCode === null) child.kill();
  process.exitCode = code;
}

for (const child of children) child.on('exit', (code) => stopAll(code ?? 0));
process.on('SIGINT', () => stopAll(0));
process.on('SIGTERM', () => stopAll(0));
