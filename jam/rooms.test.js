import test from 'node:test';
import assert from 'node:assert/strict';
import { Room } from './rooms.js';

test('retries and deliberate duplicates keep separate queue entries', () => {
  const room = new Room('Host');
  const friend = room.join('Friend');
  const cmd = { id: 'first', type: 'add', recording: 'abc', revision: room.revision };
  room.command(friend, cmd);
  room.command(friend, cmd);
  room.command(friend, { ...cmd, id: 'next', revision: room.revision });
  assert.equal(room.queue.length, 2);
  assert.notEqual(room.queue[0].id, room.queue[1].id);
  assert.throws(() => room.command(friend, { id: 'play', type: 'transport', revision: room.revision }), /Host control/);
  assert.ok(!JSON.stringify(room.snapshot()).includes(friend.key));
});

test('host reconnect grace, succession and empty-room expiry', () => {
  const room = new Room('Host', 0);
  const friend = room.join('Guest', 0);
  friend.disconnected = null;
  room.sweep(29999);
  assert.notEqual(room.host, friend.id);
  room.sweep(30000);
  assert.equal(room.host, friend.id);
  friend.disconnected = 31000;
  assert.equal(room.sweep(31000), false);
  assert.equal(room.sweep(631000), true);
});
