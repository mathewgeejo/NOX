import http from 'node:http';
import { WebSocketServer, WebSocket } from 'ws';
import { Room } from './rooms.js';

const rooms = new Map();
const attempts = new Map();
const sockets = new Map();
function broadcast(room) {
  const state = JSON.stringify(room.ended ? { ended: true } : room.snapshot());
  for (const m of room.members.values()) {
    const ws = sockets.get(m.id);
    if (ws?.readyState === WebSocket.OPEN) ws.send(state);
  }
}
function closeRoom(room) {
  for (const m of room.members.values()) sockets.get(m.id)?.close(1000);
  rooms.delete(room.id);
}
const server = http.createServer(async (req, res) => {
  res.setHeader('Content-Type', 'application/json');
  res.setHeader('Cache-Control', 'no-store');
  if (req.method === 'GET' && req.url === '/health') return res.end('{"ok":true}');
  try {
    if (req.method !== 'POST' || !['/rooms', '/join'].includes(req.url)) { res.writeHead(404); return res.end(); }
    const ip = req.socket.remoteAddress;
    const now = Date.now();
    let limit = attempts.get(ip);
    if (!limit || now >= limit.until) { limit = { count: 0, until: now + 60000 }; attempts.set(ip, limit); }
    if (++limit.count > 30) { res.writeHead(429); return res.end(); }
    let raw = '';
    for await (const chunk of req) {
      if (raw.length + chunk.length > 2048) throw Error('Request too large');
      raw += chunk.toString();
    }
    const input = JSON.parse(raw);
    let room, member;
    if (req.url === '/rooms') {
      if (rooms.size >= 1000) throw Error('Service at capacity');
      room = new Room(input.name);
      if ([...rooms.values()].some(r => r.code === room.code)) throw Error('Retry room creation');
      rooms.set(room.id, room);
      member = room.members.get(room.host);
    } else {
      room = [...rooms.values()].find(r => input.invite === r.invite || input.code === r.code);
      if (!room || room.ended) throw Error('Invite unavailable');
      member = room.join(input.name);
    }
    broadcast(room);
    res.end(JSON.stringify({ room: room.id, member: member.id, token: member.key, code: room.code, invite: room.invite }));
  } catch (error) {
    res.writeHead(400);
    res.end(JSON.stringify({ error: error instanceof SyntaxError ? 'Invalid JSON' : error.message }));
  }
});
const wss = new WebSocketServer({ noServer: true, maxPayload: 4096 });
server.on('upgrade', (req, socket, head) => {
  const room = rooms.get(req.url?.match(/^\/rooms\/([a-f0-9-]+)$/)?.[1]);
  const member = room && [...room.members.values()].find(m => req.headers.authorization === 'Bearer ' + m.key);
  if (!member) return socket.destroy();
  wss.handleUpgrade(req, socket, head, ws => {
    sockets.get(member.id)?.close();
    sockets.set(member.id, ws);
    member.disconnected = null;
    member.readiness = 'buffering';
    room.revision++;
    broadcast(room);
    let window = 0, count = 0;
    ws.on('error', () => ws.terminate());
    ws.alive = true;
    ws.on('pong', () => { ws.alive = true; });
    ws.on('message', data => {
      if (sockets.get(member.id) !== ws) return;
      const second = Math.floor(Date.now()/1000);
      if (second !== window) { window = second; count = 0; }
      if (++count > 20) return ws.close(1008);
      try {
        const cmd = JSON.parse(data);
        if (cmd.type === 'ping') return ws.send(JSON.stringify({ pong: true, serverTime: Date.now() }));
        room.command(member, cmd);
        broadcast(room);
        if (room.ended) closeRoom(room);
      } catch (error) { ws.send(JSON.stringify({ error: error.message, state: room.snapshot() })); }
    });
    ws.on('close', () => {
      if (sockets.get(member.id) !== ws) return;
      sockets.delete(member.id);
      member.disconnected = Date.now();
      member.readiness = 'disconnected';
      room.revision++;
      broadcast(room);
    });
  });
});
setInterval(() => {
  const now = Date.now();
  for (const room of rooms.values()) {
    const before = room.revision;
    if (room.sweep(now)) closeRoom(room);
    else if (before !== room.revision) broadcast(room);
  }
  for (const [ip, limit] of attempts) if (limit.until <= now) attempts.delete(ip);
}, 5000).unref();
setInterval(() => {
  for (const ws of sockets.values()) {
    if (!ws.alive) ws.terminate();
    else { ws.alive = false; ws.ping(); }
  }
}, 15000).unref();
server.listen(Number(process.env.PORT ?? 8080), process.env.HOST ?? '127.0.0.1', () => {
  process.send?.({ port: server.address().port });
});
