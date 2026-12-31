'use strict';

const http = require('http');
const crypto = require('crypto');
const { WebSocketServer, WebSocket } = require('ws');

const PORT = Number(process.env.PORT || 8080);
const RELAY_SECRET = process.env.RELAY_SECRET || '';
const MAX_PAIRS = Number(process.env.MAX_PAIRS || 100);
const IDLE_TIMEOUT_MS = 10 * 60 * 1000;

/** @type {Map<string, { tokenHash: string, provider?: WebSocket, receiver?: WebSocket, lastActive: number }>} */
const pairs = new Map();

function sha256Hex(value) {
  return crypto.createHash('sha256').update(value).digest('hex');
}

function safeEqual(a, b) {
  const bufA = Buffer.from(a);
  const bufB = Buffer.from(b);
  if (bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

/**
 * Optional signed token mode when RELAY_SECRET is configured:
 * token format: "<nonce>.<hmacSha256Hex(sessionId + ':' + nonce)>"
 */
function verifyTokenFormat(sessionId, token) {
  if (!token || token.length < 24 || token.length > 256) return false;
  if (!RELAY_SECRET) return true;
  const parts = token.split('.');
  if (parts.length !== 2) return false;
  const [nonce, sig] = parts;
  if (!nonce || !sig) return false;
  const expected = crypto
    .createHmac('sha256', RELAY_SECRET)
    .update(`${sessionId}:${nonce}`)
    .digest('hex');
  return safeEqual(sig, expected);
}

const server = http.createServer((req, res) => {
  if (req.url === '/health' || req.url === '/') {
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(
      JSON.stringify({
        status: 'ok',
        service: 'jic-relay-only',
        activeSessions: pairs.size
      })
    );
    return;
  }
  res.writeHead(404, { 'Content-Type': 'application/json' });
  res.end(JSON.stringify({ error: 'Not found' }));
});

const wss = new WebSocketServer({
  noServer: true,
  maxPayload: 128 * 1024
});

server.on('upgrade', (request, socket, head) => {
  const url = new URL(request.url || '/', 'http://localhost');
  if (url.pathname !== '/ws/relay') {
    socket.destroy();
    return;
  }
  wss.handleUpgrade(request, socket, head, ws => {
    wss.emit('connection', ws, request);
  });
});

wss.on('connection', (ws, req) => {
  const url = new URL(req.url || '/', 'http://localhost');
  const sessionId = (url.searchParams.get('sessionId') || '').trim();
  const role = (url.searchParams.get('role') || '').trim();
  const token = (url.searchParams.get('token') || '').trim();

  if (!sessionId || sessionId.length > 128 || (role !== 'provider' && role !== 'receiver')) {
    ws.close(1008, 'Invalid session or role');
    return;
  }
  if (!verifyTokenFormat(sessionId, token)) {
    ws.close(1008, 'Invalid relay token');
    return;
  }

  const incomingHash = sha256Hex(token);
  let pair = pairs.get(sessionId);
  if (!pair) {
    if (pairs.size >= MAX_PAIRS) {
      ws.close(1013, 'Relay busy');
      return;
    }
    pair = { tokenHash: incomingHash, lastActive: Date.now() };
    pairs.set(sessionId, pair);
  } else if (!safeEqual(pair.tokenHash, incomingHash)) {
    ws.close(1008, 'Token mismatch');
    return;
  }

  if (role === 'provider') {
    if (pair.provider && pair.provider.readyState === WebSocket.OPEN) {
      pair.provider.close(1000, 'Replaced');
    }
    pair.provider = ws;
  } else {
    if (pair.receiver && pair.receiver.readyState === WebSocket.OPEN) {
      pair.receiver.close(1000, 'Replaced');
    }
    pair.receiver = ws;
  }
  pair.lastActive = Date.now();

  ws.on('message', (data, isBinary) => {
    if (!isBinary) return;
    const current = pairs.get(sessionId);
    if (!current) return;
    current.lastActive = Date.now();
    const peer = role === 'provider' ? current.receiver : current.provider;
    if (peer && peer.readyState === WebSocket.OPEN) {
      peer.send(data, { binary: true });
    }
  });

  ws.on('close', () => {
    const current = pairs.get(sessionId);
    if (!current) return;
    if (role === 'provider' && current.provider === ws) current.provider = undefined;
    if (role === 'receiver' && current.receiver === ws) current.receiver = undefined;
    const peer = role === 'provider' ? current.receiver : current.provider;
    if (peer && peer.readyState === WebSocket.OPEN) {
      peer.close(1000, 'Peer disconnected');
    }
    if (!current.provider && !current.receiver) {
      pairs.delete(sessionId);
    }
  });
});

// Clean up stale idle pairs automatically
setInterval(() => {
  const now = Date.now();
  for (const [id, pair] of pairs.entries()) {
    if (now - pair.lastActive > IDLE_TIMEOUT_MS) {
      if (pair.provider && pair.provider.readyState === WebSocket.OPEN) pair.provider.close(1001, 'Idle timeout');
      if (pair.receiver && pair.receiver.readyState === WebSocket.OPEN) pair.receiver.close(1001, 'Idle timeout');
      pairs.delete(id);
    }
  }
}, 60 * 1000).unref();

server.listen(PORT, () => {
  console.log(`[JIC Relay] Listening on port ${PORT} (database-free mode)`);
});
