// Run with Node's built-in SQLite. The child exits without closing its database.
const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { DatabaseSync } = require('node:sqlite');
const dao = fs.readFileSync(path.join(__dirname, '../../android/app/src/main/java/com/tunemind/app/data/local/EventQueueDao.kt'), 'utf8');
const queries = new Map([...dao.matchAll(/@Query\("([^"]+)"\)\s+suspend fun (\w+)/g)].map(match => [match[2], match[1]]));

if (process.argv[2] === 'capture') {
  const db = new DatabaseSync(process.argv[3]);
  db.exec('PRAGMA journal_mode=WAL; CREATE TABLE event_queue(sequence_number INTEGER PRIMARY KEY, event_id TEXT UNIQUE, synced INTEGER DEFAULT 0, sync_rejected INTEGER DEFAULT 0)');
  const append = db.prepare('INSERT INTO event_queue(event_id) VALUES (?)');
  db.exec('BEGIN');
  for (let i = 0; i < 3002; i++) append.run('event-' + i);
  db.exec('COMMIT');
  db.prepare(queries.get('pruneToLimit')).run({ keepCount: 3000 });
  process.exit(0);
}

const directory = fs.mkdtempSync(path.join(os.tmpdir(), 'tunemind-queue-'));
const file = path.join(directory, 'queue.db');
try {
  const child = spawnSync(process.execPath, [__filename, 'capture', file], { stdio: 'inherit' });
  assert.equal(child.status, 0);
  const db = new DatabaseSync(file);
  try {
    const count = () => db.prepare(queries.get('unsyncedCount')).get()['COUNT(*)'];
    assert.equal(count(), 3002);
    db.prepare(queries.get('markSynced')).run({ ids: 'event-0' });
    db.prepare(queries.get('markRejected')).run({ ids: 'event-1' });
    db.prepare(queries.get('pruneToLimit')).run({ keepCount: 3000 });
    assert.equal(count(), 3000);
    assert.equal(db.prepare('SELECT COUNT(*) AS n FROM event_queue').get().n, 3000);
    assert.equal(db.prepare(queries.get('getUnsynced')).get({ limit: 1 }).event_id, 'event-2');
    console.log('All 3,002 pending observations survived restart. Only completed rows were pruned.');
  } finally {
    db.close();
  }
} finally {
  for (const suffix of ['', '-wal', '-shm']) fs.rmSync(file + suffix, { force: true });
  fs.rmdirSync(directory);
}
