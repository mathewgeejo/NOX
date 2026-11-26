import test from 'node:test';
import assert from 'node:assert/strict';
import { fork } from 'node:child_process';
import { once } from 'node:events';
import { WebSocket } from 'ws';

test('two clients join, sync a queue and receive the same scheduled playback', { timeout: 15000 }, async t => {
  const server = fork(new URL('server.js', import.meta.url), { env: { ...process.env, PORT: '0', HOST: '127.0.0.1' } });
  t.after(() => server.kill());
  const [{ port }] = await once(server, 'message');
  async function post(path, body) {
    const result = await fetch('http://127.0.0.1:' + port + path, {
      method: 'POST', body: JSON.stringify(body), headers: { 'content-type': 'application/json' }
    });
    assert.equal(result.status, 200);
    return result.json();
  }
  async function open(member) {
    const ws = new WebSocket('ws://127.0.0.1:' + port + '/rooms/' + member.room, {
      headers: { Authorization: 'Bearer ' + member.token }
    });
    t.after(() => ws.terminate());
    const [first] = await once(ws, 'message');
    return [ws, JSON.parse(first)];
  }
  const host = await post('/rooms', { name: 'Host' });
  const guest = await post('/join', { name: 'Guest', code: host.code });
  const [a] = await open(host);
  const guestConnected = once(a, 'message');
  const [b, state] = await open(guest);
  await guestConnected;
  let messages = Promise.all([once(a, 'message'), once(b, 'message')]);
  b.send(JSON.stringify({ id: 'add', revision: state.revision, type: 'add', recording: 'example' }));
  const [first, second] = (await messages).map(([raw]) => JSON.parse(raw));
  assert.deepEqual(first.queue, second.queue);
  messages = Promise.all([once(a, 'message'), once(b, 'message')]);
  a.send(JSON.stringify({ id: 'play', revision: first.revision, type: 'transport',
    entry: first.queue[0].id, playing: true, positionMs: 3500 }));
  const [left, right] = (await messages).map(([raw]) => JSON.parse(raw));
  assert.deepEqual(left.transport, right.transport);
  assert.equal(left.transport.positionMs, 3500);
});
