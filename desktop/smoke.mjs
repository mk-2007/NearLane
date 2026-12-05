import { spawn } from 'node:child_process';
import { mkdtemp, writeFile, readFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { randomBytes } from 'node:crypto';
import assert from 'node:assert/strict';

const folder = await mkdtemp(join(tmpdir(), 'instant-test-'));
const payload = randomBytes(8 * 1024 * 1024 + 17);
const children = [];
function launch(code, env) {
    const child = spawn('pwsh', ['-NoProfile', '-Command', "$ErrorActionPreference='Stop'; Add-Type -Path $env:INSTANT_SOURCE; " + code], {
        env: { ...process.env, INSTANT_SOURCE: resolve('desktop/Transfer.cs'), ...env }
    });
    children.push(child);
    child.stderr.pipe(process.stderr);
    return child;
}
function completed(child) {
    return new Promise((ok, fail) => {
        child.on('error', fail);
        child.on('exit', code => code === 0 ? ok() : fail(new Error('Exit ' + code)));
    });
}
const timer = setTimeout(() => children.forEach(c => c.kill()), 35000);
try {
    const src = join(folder, 'source.bin'), dst = join(folder, 'received.bin');
    await writeFile(src, payload);
    const rx = launch("[InstantTransfer]::Receive([ipaddress]'127.0.0.1',$env:DEST)", { DEST: dst });
    const received = completed(rx);
    let output = '', sent;
    rx.stdout.on('data', chunk => {
        output += chunk;
        const match = output.match(/instant1\/127\.0\.0\.1\/\d+\/[A-F0-9]{64}\/[A-F0-9]{64}/);
        if (match && !sent) {
            const tx = launch('[InstantTransfer]::Send($env:SRC,$env:INV)', { SRC: src, INV: match[0] });
            sent = completed(tx);
            sent.catch(() => {});
            tx.stdin.end('YES\n');
            rx.stdin.end('YES\n');
        }
    });
    await received;
    await sent;
    assert.deepEqual(await readFile(dst), payload);
    console.log('PASS: separate sender and receiver processes delivered identical bytes over loopback TLS.');
} finally {
    clearTimeout(timer);
    children.forEach(c => c.kill());
    await rm(folder, {recursive:true, force:true});
}
