/*
 * Salamat server entry point.
 *
 * Wispbyte (and many other Node.js hosts) start the app with
 * `node /home/container/${JS_FILE}` and default JS_FILE to "index.js".
 * The real server lives in server.js; this thin shim just loads it so the
 * app boots no matter which entry file name the host panel is set to
 * ("index.js" or "server.js"). Locally you can run `node index.js`,
 * `node server.js`, or `npm start` — all start the same server.
 *
 * No local Node.js is required on the client; this runs on the host.
 */
'use strict';

require('./server.js');
