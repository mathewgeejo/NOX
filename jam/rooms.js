import { randomBytes, randomInt, randomUUID } from 'node:crypto';

const token = () => randomBytes(32).toString('base64url');
const validRecording = id => typeof id === 'string' && /^[A-Za-z0-9_-]{1,128}$/.test(id);

export class Room {
  constructor(name, now = Date.now()) {
    this.id = randomUUID();
    this.invite = token();
    this.code = String(randomInt(10000000, 100000000));
    this.members = new Map();
    this.queue = [];
    this.revision = 0;
    this.transport = { entry: null, playing: false, positionMs: 0, at: now };
    this.guestAdds = true;
    this.emptySince = now;
    this.host = this.join(name, now).id;
  }

  join(name, now = Date.now()) {
    if (this.members.size >= 10) throw Error('Room full');
    if (typeof name !== 'string' || !name.trim() || name.length > 60) throw Error('Invalid name');
    const member = { id: randomUUID(), name: name.trim(), key: token(), joined: now,
      seen: new Set(), disconnected: now, readiness: 'connecting' };
    this.members.set(member.id, member);
    this.revision++;
    return member;
  }

  snapshot(now = Date.now()) {
    return { room: this.id, host: this.host, revision: this.revision, serverTime: now,
      members: [...this.members.values()].map(m => ({ id: m.id, name: m.name, readiness: m.readiness })),
      guestAdds: this.guestAdds, queue: this.queue, transport: this.transport };
  }

  command(member, cmd, now = Date.now()) {
    if (!cmd || typeof cmd.id !== 'string' || cmd.id.length > 80 || !cmd.id) throw Error('Invalid command');
    if (member.seen.has(cmd.id)) return;
    if (cmd.revision !== this.revision) throw Error('Refresh room state');
    if (!['add', 'ready'].includes(cmd.type) && member.id !== this.host) throw Error('Host control');
    const index = this.queue.findIndex(e => e.id === cmd.entry);
    switch (cmd.type) {
      case 'add':
        if ((!this.guestAdds && member.id !== this.host) || !validRecording(cmd.recording) || this.queue.length >= 500)
          throw Error('Cannot add track');
        this.queue.push({ id: randomUUID(), recording: cmd.recording });
        break;
      case 'ready':
        if (!['ready', 'buffering', 'unavailable'].includes(cmd.state)) throw Error('Invalid readiness');
        member.readiness = cmd.state;
        break;
      case 'transport':
        if (index < 0 || !Number.isSafeInteger(cmd.positionMs) || cmd.positionMs < 0 || typeof cmd.playing !== 'boolean')
          throw Error('Invalid transport');
        this.transport = { entry: cmd.entry, positionMs: cmd.positionMs, playing: cmd.playing, at: now + (cmd.playing ? 750 : 0) };
        break;
      case 'remove':
        if (index < 0) throw Error('Unknown entry');
        this.queue.splice(index, 1);
        if (this.transport.entry === cmd.entry) this.transport = { entry: null, positionMs: 0, playing: false, at: now };
        break;
      case 'move':
        if (index < 0 || !Number.isInteger(cmd.to) || cmd.to < 0 || cmd.to >= this.queue.length) throw Error('Invalid move');
        this.queue.splice(cmd.to, 0, ...this.queue.splice(index, 1));
        break;
      case 'guestAdds':
        if (typeof cmd.enabled !== 'boolean') throw Error('Invalid permission');
        this.guestAdds = cmd.enabled;
        break;
      case 'end': this.ended = true; break;
      default: throw Error('Unknown command');
    }
    member.seen.add(cmd.id);
    if (member.seen.size > 1024) member.seen.delete(member.seen.values().next().value);
    this.revision++;
  }

  sweep(now = Date.now()) {
    const active = [...this.members.values()].filter(m => m.disconnected === null);
    if (active.length) {
      this.emptySince = null;
      const host = this.members.get(this.host);
      if (!host || (host.disconnected !== null && now - host.disconnected >= 30000)) {
        this.host = active[0].id;
        this.revision++;
      }
    } else this.emptySince ??= now;
    for (const m of this.members.values()) {
      if (m.disconnected !== null && now - m.disconnected >= 600000) {
        this.members.delete(m.id);
        this.revision++;
      }
    }
    return this.ended || (this.emptySince !== null && now - this.emptySince >= 600000);
  }
}
