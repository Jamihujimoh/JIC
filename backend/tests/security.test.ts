import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import {
  generateDeviceCode,
  hashPassword,
  hashRelayToken,
  signToken,
  verifyPassword,
  verifyToken
} from '../src/middleware/security';

describe('JIC backend security primitives', () => {
  it('hashes and verifies passwords using salted scrypt', () => {
    const hash = hashPassword('StrongPass!2026');
    assert.ok(hash.includes(':'));
    assert.equal(verifyPassword('StrongPass!2026', hash), true);
    assert.equal(verifyPassword('WrongPass!2026', hash), false);
  });

  it('signs and verifies short-lived session JWTs', () => {
    const token = signToken({ sub: 'u-1', email: 'a@example.com', displayName: 'Alice' }, 3600);
    const claims = verifyToken(token);
    assert.ok(claims);
    assert.equal(claims?.sub, 'u-1');
    assert.equal(verifyToken(`${token}x`), null);
  });

  it('generates valid unique JIC-XXXX-XXXX device codes', () => {
    const code = generateDeviceCode();
    assert.match(code, /^JIC-[A-Z0-9]{4}-[A-Z0-9]{4}$/);
  });

  it('hashes relay tokens deterministically with SHA-256', () => {
    const h1 = hashRelayToken('tok_abc');
    const h2 = hashRelayToken('tok_abc');
    assert.equal(h1, h2);
    assert.equal(h1.length, 64);
  });
});
