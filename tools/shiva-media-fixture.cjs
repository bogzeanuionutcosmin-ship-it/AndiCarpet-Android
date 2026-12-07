'use strict';

const {createServer} = require('node:https');
const {readFileSync, appendFileSync} = require('node:fs');
const {join} = require('node:path');
const [directory, events] = process.argv.slice(2);
const clientTag = '"shiva-authorized-mp4"';
const media = new Map([
    ['/fixture.mp4', 'video/mp4'],
    ['/restart.mp4', 'video/mp4'],
    ['/pause.mp4', 'video/mp4'],
    ['/fixture.m3u8', 'application/vnd.apple.mpegurl'],
    ['/init.mp4', 'video/mp4'],
    ['/segment0.m4s', 'video/iso.segment'],
    ['/segment1.m4s', 'video/iso.segment'],
]);
const started = new Set();

createServer({cert: readFileSync(join(directory, 'leaf.pem')), key: readFileSync(join(directory, 'key.pem'))}, (req, res) => {
    const route = req.url;
    if (req.method !== 'GET' || !media.has(route)) {
        res.writeHead(404).end();
        return;
    }
    if (!req.headers.cookie?.split(/;\s*/).includes('shiva_media=authorized')) {
        res.writeHead(403).end();
        return;
    }
    const payload = readFileSync(join(directory, route === '/pause.mp4' ? 'restart.mp4' : route.slice(1)));
    const headers = {'Content-Type': media.get(route), 'Content-Length': payload.length};
    if (media.get(route) !== 'video/mp4') {
        appendFileSync(events, route + '\n');
        res.writeHead(200, headers).end(payload);
        return;
    }
    const held = route !== '/fixture.mp4';
    const prefix = held ? route.slice(1, -4) : 'mp4';
    headers.ETag = clientTag;
    const range = /^bytes=(\d+)-$/.exec(req.headers.range || '');
    if (range && req.headers['if-range'] === clientTag) {
        const offset = Number(range[1]);
        if (offset <= 0 || offset >= payload.length) {
            res.writeHead(416).end();
            return;
        }
        appendFileSync(events, prefix + '-resumed\n');
        res.writeHead(206, {...headers, 'Content-Length': payload.length - offset,
            'Content-Range': `bytes ${offset}-${payload.length - 1}/${payload.length}`}).end(payload.subarray(offset));
    } else if (!started.has(route)) {
        started.add(route);
        appendFileSync(events, prefix + (held ? '-partial\n' : '-cut\n'));
        res.writeHead(200, headers);
        res.write(payload.subarray(0, Math.floor(payload.length / 2)), () => {
            if (!held) setTimeout(() => res.destroy(), 100);
        });
    } else {
        res.writeHead(409).end();
    }
}).listen(18082, '127.0.0.1', () => process.stdout.write('SHIVA media TLS fixture ready\n'));
