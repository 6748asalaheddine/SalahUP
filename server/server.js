'use strict';

/**
 * Salamat messenger server
 * Accounts, people search, direct conversations, realtime chat, pictures.
 *
 * Storage: JSON files in ./data, pictures in ./uploads.
 */

const fs = require('fs');
const os = require('os');
const path = require('path');
const crypto = require('crypto');
const http = require('http');
const express = require('express');
const cors = require('cors');
const bcrypt = require('bcryptjs');
const jwt = require('jsonwebtoken');
const multer = require('multer');
const { WebSocketServer } = require('ws');

// Wispbyte / Pterodactyl Node hosts expose the allocated public port as
// SERVER_PORT; honor PORT first, then SERVER_PORT, then default 3000.
const PORT = Number(process.env.PORT || process.env.SERVER_PORT || 3000);
const DATA_DIR = path.join(__dirname, 'data');
const UPLOAD_DIR = path.join(__dirname, 'uploads');
const USERS_FILE = path.join(DATA_DIR, 'users.json');
const CONVERSATIONS_FILE = path.join(DATA_DIR, 'conversations.json');
const MESSAGES_FILE = path.join(DATA_DIR, 'messages.json');
const SECRET_FILE = path.join(DATA_DIR, 'secret.txt');

fs.mkdirSync(DATA_DIR, { recursive: true });
fs.mkdirSync(UPLOAD_DIR, { recursive: true });

/* ------------------------------------------------------------------ */
/* Persistence                                                         */
/* ------------------------------------------------------------------ */

function readJson(file, fallback) {
  try {
    if (!fs.existsSync(file)) return fallback;
    const raw = fs.readFileSync(file, 'utf8');
    if (!raw.trim()) return fallback;
    return JSON.parse(raw);
  } catch (error) {
    console.error(`[data] Could not read ${path.basename(file)}:`, error.message);
    return fallback;
  }
}

function writeJson(file, value) {
  const tmp = `${file}.tmp`;
  fs.writeFileSync(tmp, JSON.stringify(value, null, 2));
  fs.renameSync(tmp, file);
}

function loadSecret() {
  try {
    if (fs.existsSync(SECRET_FILE)) return fs.readFileSync(SECRET_FILE, 'utf8').trim();
  } catch (error) {
    console.error('[secret] read failed:', error.message);
  }
  const secret = crypto.randomBytes(48).toString('hex');
  fs.writeFileSync(SECRET_FILE, secret, { mode: 0o600 });
  return secret;
}

const JWT_SECRET = process.env.JWT_SECRET || loadSecret();

let users = readJson(USERS_FILE, []);
let conversations = readJson(CONVERSATIONS_FILE, []);
let messages = readJson(MESSAGES_FILE, []);

const saveUsers = () => writeJson(USERS_FILE, users);
const saveConversations = () => writeJson(CONVERSATIONS_FILE, conversations);
const saveMessages = () => writeJson(MESSAGES_FILE, messages);

/* ------------------------------------------------------------------ */
/* Helpers                                                             */
/* ------------------------------------------------------------------ */

const USERNAME_RE = /^[A-Za-z0-9_]{3,20}$/;
const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;

const nowIso = () => new Date().toISOString();
const newId = () => crypto.randomUUID();

function publicUser(user, viewerId) {
  if (!user) return null;
  const online = (connections.get(user.id) || 0) > 0;
  return {
    id: user.id,
    name: user.name,
    username: user.username,
    avatar: user.avatar || null,
    online,
    lastSeenMs: user.lastSeenMs || 0,
    ...(viewerId && viewerId === user.id ? { email: user.email } : {}),
  };
}

function findUserById(id) {
  return users.find((user) => user.id === id) || null;
}

function findUserByIdentifier(identifier) {
  const value = String(identifier || '').trim().toLowerCase();
  if (!value) return null;
  return (
    users.find((user) => user.username.toLowerCase() === value) ||
    users.find((user) => user.email.toLowerCase() === value) ||
    null
  );
}

function conversationMessages(conversationId, viewerId) {
  return messages.filter((message) => {
    if (message.conversationId !== conversationId) return false;
    if (viewerId && Array.isArray(message.hiddenFor) && message.hiddenFor.includes(viewerId)) return false;
    return true;
  });
}

function messageView(message) {
  const deleted = Boolean(message.deleted);
  return {
    id: message.id,
    conversationId: message.conversationId,
    senderId: message.senderId,
    text: deleted ? '' : (message.text || ''),
    image: deleted ? null : (message.image || null),
    createdAt: message.createdAt,
    createdAtMs: message.createdAtMs,
    readAtMs: message.readAtMs || 0,
    editedAtMs: message.editedAtMs || 0,
    edited: Boolean(message.editedAtMs),
    deleted,
    deletedAtMs: message.deletedAtMs || 0,
  };
}

function otherParticipant(conversation, userId) {
  return conversation.participants.find((id) => id !== userId) || null;
}

function conversationView(conversation, userId) {
  const other = findUserById(otherParticipant(conversation, userId));
  const list = conversationMessages(conversation.id, userId);
  const last = list.length ? list[list.length - 1] : null;
  const unread = list.filter((message) => message.senderId !== userId && !message.readAtMs).length;
  return {
    id: conversation.id,
    user: publicUser(other, userId),
    lastMessage: last ? messageView(last) : null,
    lastMessageAtMs: last ? last.createdAtMs : conversation.createdAtMs,
    updatedAtMs: conversation.updatedAtMs || conversation.createdAtMs,
    unread,
  };
}

function conversationsFor(userId) {
  return conversations
    .filter((conversation) => conversation.participants.includes(userId))
    .map((conversation) => conversationView(conversation, userId))
    .sort((a, b) => b.lastMessageAtMs - a.lastMessageAtMs);
}

function buildToken(user) {
  return jwt.sign({ sub: user.id, username: user.username }, JWT_SECRET, {
    expiresIn: '60d',
  });
}

function httpError(status, message) {
  const error = new Error(message);
  error.status = status;
  return error;
}

const asyncRoute = (handler) => (req, res, next) =>
  Promise.resolve(handler(req, res, next)).catch(next);

/* ------------------------------------------------------------------ */
/* Realtime state                                                      */
/* ------------------------------------------------------------------ */

/** userId -> number of live sockets */
const connections = new Map();
/** userId -> Set<WebSocket> */
const sockets = new Map();

function sendToUser(userId, payload) {
  const set = sockets.get(userId);
  if (!set) return;
  const data = JSON.stringify(payload);
  for (const socket of set) {
    if (socket.readyState === 1) socket.send(data);
  }
}

function broadcastPresence(userId) {
  const user = findUserById(userId);
  if (!user) return;
  const online = (connections.get(userId) || 0) > 0;
  for (const id of sockets.keys()) {
    sendToUser(id, { type: 'presence', userId, online, lastSeenMs: user.lastSeenMs || 0 });
  }
}

function emitConversationUpdate(conversation) {
  for (const userId of conversation.participants) {
    sendToUser(userId, {
      type: 'conversation',
      conversation: conversationView(conversation, userId),
    });
  }
}

/* ------------------------------------------------------------------ */
/* Express app                                                         */
/* ------------------------------------------------------------------ */

const app = express();
app.disable('x-powered-by');
app.use(cors());
app.use(express.json({ limit: '1mb' }));
app.use('/uploads', express.static(UPLOAD_DIR, { maxAge: '7d', fallthrough: true }));

const storage = multer.diskStorage({
  destination: (_req, _file, callback) => callback(null, UPLOAD_DIR),
  filename: (_req, file, callback) => {
    const ext = (path.extname(file.originalname || '') || '.jpg').toLowerCase();
    const safeExt = ['.jpg', '.jpeg', '.png', '.webp', '.gif', '.heic'].includes(ext) ? ext : '.jpg';
    callback(null, `${Date.now()}-${crypto.randomBytes(8).toString('hex')}${safeExt}`);
  },
});

const upload = multer({
  storage,
  limits: { fileSize: 8 * 1024 * 1024 },
  fileFilter: (_req, file, callback) => {
    if (!/^image\//i.test(file.mimetype || '')) {
      callback(httpError(400, 'Only image files are allowed.'));
      return;
    }
    callback(null, true);
  },
});

function authenticate(req, _res, next) {
  const header = req.headers.authorization || '';
  const token = header.startsWith('Bearer ') ? header.slice(7) : '';
  if (!token) return next(httpError(401, 'Please sign in again.'));
  try {
    const payload = jwt.verify(token, JWT_SECRET);
    const user = findUserById(payload.sub);
    if (!user) return next(httpError(401, 'Account no longer exists.'));
    req.user = user;
    return next();
  } catch (_error) {
    return next(httpError(401, 'Session expired. Please sign in again.'));
  }
}

/* ------------------------------------------------------------------ */
/* Health                                                              */
/* ------------------------------------------------------------------ */

app.get('/api/health', (_req, res) => {
  res.json({ ok: true, name: 'Salamat', time: Date.now() });
});

/* ------------------------------------------------------------------ */
/* Auth                                                                */
/* ------------------------------------------------------------------ */

app.post(
  '/api/auth/register',
  asyncRoute(async (req, res) => {
    const name = String(req.body.name || '').trim();
    const username = String(req.body.username || '').trim();
    const email = String(req.body.email || '').trim();
    const password = String(req.body.password || '');

    if (!name || !username || !email || !password) {
      throw httpError(400, 'Please fill in all fields.');
    }
    if (name.length > 40) throw httpError(400, 'Name is too long.');
    if (!USERNAME_RE.test(username)) {
      throw httpError(400, 'Username must be 3-20 letters, numbers or underscores.');
    }
    if (!EMAIL_RE.test(email)) throw httpError(400, 'Enter a valid email address.');
    if (password.length < 6) throw httpError(400, 'Password needs at least 6 characters.');

    const lowerUsername = username.toLowerCase();
    const lowerEmail = email.toLowerCase();
    if (users.some((user) => user.username.toLowerCase() === lowerUsername)) {
      throw httpError(409, 'That username is already taken.');
    }
    if (users.some((user) => user.email.toLowerCase() === lowerEmail)) {
      throw httpError(409, 'That email is already registered.');
    }

    const user = {
      id: newId(),
      name,
      username,
      email,
      passwordHash: bcrypt.hashSync(password, 10),
      avatar: null,
      createdAtMs: Date.now(),
      lastSeenMs: 0,
    };
    users.push(user);
    saveUsers();

    res.status(201).json({ token: buildToken(user), user: publicUser(user, user.id) });
  })
);

app.post(
  '/api/auth/login',
  asyncRoute(async (req, res) => {
    const identifier = String(req.body.identifier || req.body.username || req.body.email || '').trim();
    const password = String(req.body.password || '');
    if (!identifier || !password) throw httpError(400, 'Please fill in all fields.');

    const user = findUserByIdentifier(identifier);
    if (!user || !bcrypt.compareSync(password, user.passwordHash)) {
      throw httpError(401, 'Incorrect username or password.');
    }
    res.json({ token: buildToken(user), user: publicUser(user, user.id) });
  })
);

/* ------------------------------------------------------------------ */
/* Profile                                                             */
/* ------------------------------------------------------------------ */

app.get('/api/me', authenticate, (req, res) => {
  res.json({ user: publicUser(req.user, req.user.id) });
});

app.patch(
  '/api/me',
  authenticate,
  asyncRoute(async (req, res) => {
    const name = req.body.name === undefined ? null : String(req.body.name).trim();
    if (name !== null) {
      if (!name) throw httpError(400, 'Name cannot be empty.');
      if (name.length > 40) throw httpError(400, 'Name is too long.');
      req.user.name = name;
    }
    saveUsers();
    const payload = publicUser(req.user, req.user.id);
    sendToUser(req.user.id, { type: 'profile', user: payload });
    res.json({ user: payload });
  })
);

app.post(
  '/api/me/avatar',
  authenticate,
  upload.single('file'),
  asyncRoute(async (req, res) => {
    if (!req.file) throw httpError(400, 'No picture received.');
    req.user.avatar = `/uploads/${req.file.filename}`;
    saveUsers();
    const payload = publicUser(req.user, req.user.id);
    sendToUser(req.user.id, { type: 'profile', user: payload });
    res.json({ user: payload });
  })
);

/* ------------------------------------------------------------------ */
/* People                                                              */
/* ------------------------------------------------------------------ */

app.get(
  '/api/users/search',
  authenticate,
  asyncRoute(async (req, res) => {
    const query = String(req.query.q || '').trim().toLowerCase();
    if (!query) return res.json({ users: [] });

    const found = users
      .filter((user) => user.id !== req.user.id)
      .filter((user) => {
        return (
          user.name.toLowerCase().includes(query) ||
          user.username.toLowerCase().includes(query)
        );
      })
      .sort((a, b) => {
        const aUser = a.username.toLowerCase();
        const bUser = b.username.toLowerCase();
        const aScore = aUser === query ? 0 : aUser.startsWith(query) ? 1 : 2;
        const bScore = bUser === query ? 0 : bUser.startsWith(query) ? 1 : 2;
        return aScore - bScore || a.name.localeCompare(b.name);
      })
      .slice(0, 30)
      .map((user) => publicUser(user, req.user.id));

    res.json({ users: found });
  })
);

app.get(
  '/api/users/:id',
  authenticate,
  asyncRoute(async (req, res) => {
    const user = findUserById(req.params.id);
    if (!user) throw httpError(404, 'Person not found.');
    res.json({ user: publicUser(user, req.user.id) });
  })
);

/* ------------------------------------------------------------------ */
/* Conversations                                                       */
/* ------------------------------------------------------------------ */

app.get('/api/conversations', authenticate, (req, res) => {
  res.json({ conversations: conversationsFor(req.user.id) });
});

app.post(
  '/api/conversations',
  authenticate,
  asyncRoute(async (req, res) => {
    const otherId = String(req.body.userId || '').trim();
    if (!otherId) throw httpError(400, 'Choose a person first.');
    if (otherId === req.user.id) throw httpError(400, 'You cannot chat with yourself.');
    const other = findUserById(otherId);
    if (!other) throw httpError(404, 'Person not found.');

    let conversation = conversations.find(
      (item) =>
        item.participants.length === 2 &&
        item.participants.includes(req.user.id) &&
        item.participants.includes(otherId)
    );

    if (!conversation) {
      conversation = {
        id: newId(),
        participants: [req.user.id, otherId],
        createdAtMs: Date.now(),
        updatedAtMs: Date.now(),
      };
      conversations.push(conversation);
      saveConversations();
    }

    res.json({ conversation: conversationView(conversation, req.user.id) });
  })
);

function requireConversation(req) {
  const conversation = conversations.find((item) => item.id === req.params.id);
  if (!conversation) throw httpError(404, 'Conversation not found.');
  if (!conversation.participants.includes(req.user.id)) throw httpError(403, 'Not your conversation.');
  return conversation;
}

app.get(
  '/api/conversations/:id/messages',
  authenticate,
  asyncRoute(async (req, res) => {
    const conversation = requireConversation(req);
    const limit = Math.max(1, Math.min(300, Number(req.query.limit) || 200));
    const list = conversationMessages(conversation.id, req.user.id).slice(-limit);
    res.json({
      conversation: conversationView(conversation, req.user.id),
      messages: list.map(messageView),
    });
  })
);

app.post(
  '/api/conversations/:id/messages',
  authenticate,
  asyncRoute(async (req, res) => {
    const conversation = requireConversation(req);
    const text = String(req.body.text || '').trim().slice(0, 4000);
    const imageRaw = req.body.image ? String(req.body.image).trim() : '';
    const image = imageRaw.startsWith('/uploads/') ? imageRaw : null;

    if (!text && !image) throw httpError(400, 'Write a message or add a picture.');
    if (imageRaw && !image) throw httpError(400, 'Invalid picture.');

    const message = {
      id: newId(),
      conversationId: conversation.id,
      senderId: req.user.id,
      text,
      image,
      createdAt: nowIso(),
      createdAtMs: Date.now(),
      readAtMs: 0,
      editedAtMs: 0,
      deleted: false,
      deletedAtMs: 0,
      hiddenFor: [],
    };
    messages.push(message);
    conversation.updatedAtMs = message.createdAtMs;
    conversation.lastMessageId = message.id;
    saveMessages();
    saveConversations();

    for (const userId of conversation.participants) {
      sendToUser(userId, {
        type: 'message',
        message: messageView(message),
        conversation: conversationView(conversation, userId),
      });
    }

    res.status(201).json({ message: messageView(message) });
  })
);

/* ------------------------------------------------------------------ */
/* Edit / delete a message                                             */
/* ------------------------------------------------------------------ */

// Own message can be edited for a short window after sending.
const EDIT_WINDOW_MS = 15 * 60 * 1000; // 15 minutes

function findMessage(conversation, messageId) {
  return messages.find(
    (message) => message.id === messageId && message.conversationId === conversation.id
  ) || null;
}

function emitMessageEdit(conversation, message) {
  for (const userId of conversation.participants) {
    sendToUser(userId, {
      type: 'message_edit',
      conversationId: conversation.id,
      message: messageView(message),
    });
  }
}

function emitMessageDelete(conversation, message, scope, targetUserId) {
  const payload = {
    type: 'message_delete',
    conversationId: conversation.id,
    messageId: message.id,
    scope,
    message: messageView(message),
  };
  if (scope === 'me') {
    sendToUser(targetUserId, payload);
  } else {
    for (const userId of conversation.participants) sendToUser(userId, payload);
  }
}

app.patch(
  '/api/conversations/:id/messages/:messageId',
  authenticate,
  asyncRoute(async (req, res) => {
    const conversation = requireConversation(req);
    const message = findMessage(conversation, req.params.messageId);
    if (!message) throw httpError(404, 'Message not found.');
    if (message.senderId !== req.user.id) throw httpError(403, 'You can only edit your own messages.');
    if (message.deleted) throw httpError(400, 'This message was deleted.');

    const age = Date.now() - (message.createdAtMs || 0);
    if (age > EDIT_WINDOW_MS) {
      throw httpError(400, `You can only edit a message within ${EDIT_WINDOW_MS / 60000} minutes.`);
    }

    const text = String(req.body.text || '').trim().slice(0, 4000);
    // A picture-only message may keep its image; text must stay non-empty for text messages.
    const hasImage = Boolean(message.image);
    if (!text && !hasImage) throw httpError(400, 'Message cannot be empty.');

    message.text = text;
    message.editedAtMs = Date.now();
    saveMessages();

    emitMessageEdit(conversation, message);
    res.json({ message: messageView(message) });
  })
);

app.delete(
  '/api/conversations/:id/messages/:messageId',
  authenticate,
  asyncRoute(async (req, res) => {
    const conversation = requireConversation(req);
    const message = findMessage(conversation, req.params.messageId);
    if (!message) throw httpError(404, 'Message not found.');

    const scope = req.query.scope === 'everyone' ? 'everyone' : 'me';

    if (scope === 'everyone') {
      if (message.senderId !== req.user.id) {
        throw httpError(403, 'You can only delete your own messages for everyone.');
      }
      message.deleted = true;
      message.deletedAtMs = Date.now();
      message.text = '';
      message.image = null;
      saveMessages();
      emitMessageDelete(conversation, message, 'everyone', req.user.id);
      res.json({ ok: true, scope: 'everyone', message: messageView(message) });
      return;
    }

    // scope === 'me': hide the message only for this user.
    if (!Array.isArray(message.hiddenFor)) message.hiddenFor = [];
    if (!message.hiddenFor.includes(req.user.id)) message.hiddenFor.push(req.user.id);
    saveMessages();
    emitMessageDelete(conversation, message, 'me', req.user.id);
    res.json({ ok: true, scope: 'me' });
  })
);

app.post(
  '/api/conversations/:id/read',
  authenticate,
  asyncRoute(async (req, res) => {
    const conversation = requireConversation(req);
    const readAtMs = Date.now();
    let changed = false;
    for (const message of messages) {
      if (
        message.conversationId === conversation.id &&
        message.senderId !== req.user.id &&
        !message.readAtMs
      ) {
        message.readAtMs = readAtMs;
        changed = true;
      }
    }
    if (changed) saveMessages();

    const otherId = otherParticipant(conversation, req.user.id);
    if (otherId) {
      sendToUser(otherId, {
        type: 'read',
        conversationId: conversation.id,
        readerId: req.user.id,
        readAtMs,
      });
    }

    res.json({ ok: true, readAtMs });
  })
);

/* ------------------------------------------------------------------ */
/* Uploads                                                             */
/* ------------------------------------------------------------------ */

app.post(
  '/api/upload',
  authenticate,
  upload.single('file'),
  asyncRoute(async (req, res) => {
    if (!req.file) throw httpError(400, 'No picture received.');
    res.status(201).json({
      url: `/uploads/${req.file.filename}`,
      name: req.file.originalname || 'picture',
      size: req.file.size,
    });
  })
);

/* ------------------------------------------------------------------ */
/* Errors                                                              */
/* ------------------------------------------------------------------ */

app.use((req, res) => {
  res.status(404).json({ error: `Unknown route: ${req.method} ${req.path}` });
});

app.use((error, _req, res, _next) => {
  const status = error.status || (error.code === 'LIMIT_FILE_SIZE' ? 413 : 500);
  if (status >= 500) console.error('[error]', error);
  const message =
    error.code === 'LIMIT_FILE_SIZE'
      ? 'Picture is too large (max 8 MB).'
      : error.status
        ? error.message
        : 'Something went wrong on the server.';
  res.status(status).json({ error: message });
});

/* ------------------------------------------------------------------ */
/* HTTP + WebSocket                                                    */
/* ------------------------------------------------------------------ */

const server = http.createServer(app);
const wss = new WebSocketServer({ server, path: '/ws' });

wss.on('connection', (socket, request) => {
  let userId = null;

  try {
    const url = new URL(request.url || '/ws', `http://${request.headers.host || 'localhost'}`);
    const token = url.searchParams.get('token') || '';
    const payload = jwt.verify(token, JWT_SECRET);
    const user = findUserById(payload.sub);
    if (!user) throw new Error('unknown user');
    userId = user.id;
  } catch (_error) {
    socket.close(4001, 'Unauthorized');
    return;
  }

  const user = findUserById(userId);
  connections.set(userId, (connections.get(userId) || 0) + 1);
  if (!sockets.has(userId)) sockets.set(userId, new Set());
  sockets.get(userId).add(socket);
  console.log(`[ws] ${user.username} connected (${connections.get(userId)} socket/s)`);

  socket.isAlive = true;
  socket.on('pong', () => {
    socket.isAlive = true;
  });

  sendToUser(userId, {
    type: 'ready',
    user: publicUser(user, userId),
    onlineUserIds: [...connections.keys()],
  });
  broadcastPresence(userId);

  socket.on('message', (raw) => {
    let payload;
    try {
      payload = JSON.parse(String(raw));
    } catch (_error) {
      return;
    }
    if (!payload || typeof payload !== 'object') return;

    if (payload.type === 'typing') {
      const conversation = conversations.find((item) => item.id === payload.conversationId);
      if (!conversation || !conversation.participants.includes(userId)) return;
      const otherId = otherParticipant(conversation, userId);
      if (!otherId) return;
      sendToUser(otherId, {
        type: 'typing',
        conversationId: conversation.id,
        userId,
        typing: Boolean(payload.typing),
      });
      return;
    }

    if (payload.type === 'ping') {
      socket.send(JSON.stringify({ type: 'pong', time: Date.now() }));
    }
  });

  socket.on('close', () => {
    const count = Math.max(0, (connections.get(userId) || 1) - 1);
    if (count === 0) {
      connections.delete(userId);
      user.lastSeenMs = Date.now();
      saveUsers();
    } else {
      connections.set(userId, count);
    }
    const set = sockets.get(userId);
    if (set) {
      set.delete(socket);
      if (!set.size) sockets.delete(userId);
    }
    console.log(`[ws] ${user.username} disconnected`);
    broadcastPresence(userId);
  });

  socket.on('error', () => {
    /* close handler performs cleanup */
  });
});

const heartbeat = setInterval(() => {
  for (const socket of wss.clients) {
    if (socket.isAlive === false) {
      socket.terminate();
      continue;
    }
    socket.isAlive = false;
    try {
      socket.ping();
    } catch (_error) {
      /* ignore */
    }
  }
}, 30000);

wss.on('close', () => clearInterval(heartbeat));

server.listen(PORT, '0.0.0.0', () => {
  const addresses = [];
  const nets = os.networkInterfaces();
  for (const name of Object.keys(nets)) {
    for (const net of nets[name] || []) {
      if (net.family === 'IPv4' && !net.internal) addresses.push(net.address);
    }
  }
  console.log('');
  console.log('  Salamat server is running');
  console.log(`  Local:   http://localhost:${PORT}`);
  for (const address of addresses) {
    console.log(`  Wi-Fi:   http://${address}:${PORT}`);
  }
  console.log(`  Emulator: http://10.0.2.2:${PORT}`);
  console.log(`  Users: ${users.length} · Conversations: ${conversations.length} · Messages: ${messages.length}`);
  console.log('');
});

process.on('SIGINT', () => {
  console.log('\nSaving data...');
  saveUsers();
  saveConversations();
  saveMessages();
  process.exit(0);
});
