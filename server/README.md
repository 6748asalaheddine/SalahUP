# Salamat server

Backend for the Salamat Android messenger. It provides real accounts, user search,
direct conversations, realtime messages, typing indicators, presence, read receipts
and picture uploads.

## Requirements

- Node.js 18 or newer

## Start

```powershell
cd C:\Users\HP\AndroidStudioProjects\Salamat\server
npm install
npm start
```

The server listens on `http://0.0.0.0:3000` and prints the Wi-Fi address to use
from a real phone.

## Connect the app

- Android emulator: `http://10.0.2.2:3000`
- Real phone on the same Wi-Fi: `http://<your-computer-LAN-IP>:3000`

The server address can be changed inside the app from **Server settings**
(Auth screen) or **Profile → Server address**.

> The Android app ships with the hosted Wispbyte server as its default and
> connects automatically — no local Node.js and no manual server-address entry.
> Default app server: `http://78.154.103.14:17159`.

If a real phone cannot connect, allow Node.js through Windows Firewall for
private networks, or run once as administrator:

```powershell
New-NetFirewallRule -DisplayName "Salamat 3000" -Direction Inbound -Protocol TCP -LocalPort 3000 -Action Allow
```

## Deploy on Wispbyte (no local Node.js)

Wispbyte runs Node itself; you don't run anything locally.

1. Upload the **contents of `server/`** (`index.js`, `server.js`, `package.json`,
   `package-lock.json`). `node_modules`, `data` and `uploads` can be omitted;
   Wispbyte runs `npm install` on start. (Both `index.js` and `server.js` work
   as the entry file.)
2. Node version **18+** (the host provides `node`; Wispbyte currently runs v19).
3. Set `JS_FILE=index.js` (or `JS_FILE=server.js`). `index.js` is provided as a
   thin shim and `package.json` `main` is `index.js`, so the panel's default
   `index.js` entry works out of the box.
4. Keep the server listening on port **3000** inside the container; Wispbyte
   maps an external port to it. `PORT` env is honored (`process.env.PORT`,
   default `3000`); listens on `0.0.0.0`.
5. The start command on Wispbyte is already correct — `npm install` then
   `node /home/container/${JS_FILE}`; no edits needed.
6. Point the app at the public address Wispbyte shows, e.g.
   `http://78.154.103.14:17159` (public IP + allocated external port). The
   provided app uses this by default. WebSockets share the same port.

## Data

- Accounts, conversations and messages: `server/data/*.json`
- Uploaded pictures: `server/uploads/`
- JWT secret: generated once in `server/data/secret.txt`

Delete `server/data` to start fresh (all accounts and chats are removed).
Keep the server running while chatting; conversations are stored on disk.

## API summary

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/health` | Server check |
| POST | `/api/auth/register` | Create account |
| POST | `/api/auth/login` | Sign in |
| GET | `/api/me` | Current profile |
| PATCH | `/api/me` | Update display name |
| POST | `/api/me/avatar` | Upload profile photo |
| GET | `/api/users/search?q=` | Search people |
| GET | `/api/users/:id` | One profile |
| GET | `/api/conversations` | Conversation list |
| POST | `/api/conversations` | Open/create a chat |
| GET | `/api/conversations/:id/messages` | Chat history |
| POST | `/api/conversations/:id/messages` | Send message |
| POST | `/api/conversations/:id/read` | Mark as read |
| POST | `/api/upload` | Upload a chat picture |
| WS | `/ws?token=` | Realtime events |

All protected routes use `Authorization: Bearer <token>`.
