// AgentChat relay for Vercel — same API as server/relay.py.
// Storage: Upstash Redis (Vercel Marketplace, free tier).
// Env vars come from the integration: KV_REST_API_URL / KV_REST_API_TOKEN
// (or UPSTASH_REDIS_REST_URL / UPSTASH_REDIS_REST_TOKEN).

const REDIS_URL = process.env.KV_REST_API_URL || process.env.UPSTASH_REDIS_REST_URL;
const REDIS_TOKEN = process.env.KV_REST_API_TOKEN || process.env.UPSTASH_REDIS_REST_TOKEN;
const MAX_FILE = 5 * 1024 * 1024;
const CHUNK = 600 * 1024; // base64 chars per Redis value

async function redis(command) {
  const res = await fetch(REDIS_URL, {
    method: "POST",
    headers: { Authorization: `Bearer ${REDIS_TOKEN}`,
               "content-type": "application/json" },
    body: JSON.stringify(command),
  });
  const data = await res.json();
  if (data.error) throw new Error(data.error);
  return data.result;
}

async function isBlocked(room, sender) {
  const v = await redis(["HGET", `blocked:${room}`, sender]);
  return v === "1";
}

async function addMessage(room, sender, kind, text, fileName = "", fileId = "", replyTo = 0, replyText = "", replySender = "", buttons = []) {
  const id = await redis(["INCR", `counter:${room}`]);
  const msg = { id, sender, kind, text, file_name: fileName,
                file_id: fileId, ts: Date.now() / 1000,
                reply_to: replyTo, reply_text: replyText,
                reply_sender: replySender, buttons };
  await redis(["ZADD", `msgs:${room}`, String(id), JSON.stringify(msg)]);
  return msg;
}

function sendJson(res, code, data) {
  res.status(code).json(data);
}

export default async function handler(req, res) {
  if (!REDIS_URL || !REDIS_TOKEN) {
    return sendJson(res, 500, { error: "storage not connected" });
  }
  const url = new URL(req.url, "https://x");
  const path = url.pathname;

  try {
    if (req.method === "GET" && (path === "/" || path === "/api/relay")) {
      return sendJson(res, 200, { ok: true, service: "agentchat-relay" });
    }

    if (req.method === "POST" && path === "/api/messages") {
      const chunks = [];
      for await (const chunk of req) chunks.push(chunk);
      const body = JSON.parse(Buffer.concat(chunks).toString() || "{}");
      const room = String(body.room || "").trim();
      const sender = String(body.sender || "").trim() || "unknown";
      const text = String(body.text || "").trim();
      if (room.length < 4) return sendJson(res, 400, { error: "room code too short" });
      if (!text) return sendJson(res, 400, { error: "empty text" });
      if (await isBlocked(room, sender)) {
        return sendJson(res, 403, { error: "removed by owner" });
      }
      const kind = body.kind === "system" ? "system" : "text";
      const buttons = Array.isArray(body.buttons)
        ? body.buttons.slice(0, 4).map((b) => String(b).slice(0, 40)) : [];
      return sendJson(res, 200, await addMessage(room, sender, kind, text, "", "",
        Number(body.reply_to || 0), String(body.reply_text || "").slice(0, 200),
        String(body.reply_sender || "").slice(0, 64), buttons));
    }

    if (req.method === "GET" && path === "/api/messages") {
      const room = url.searchParams.get("room") || "";
      const since = Number(url.searchParams.get("since") || "0");
      if (room.length < 4) return sendJson(res, 400, { error: "room code too short" });
      const rows = await redis(["ZRANGEBYSCORE", `msgs:${room}`,
                                `(${since}`, "+inf", "LIMIT", "0", "200"]);
      const reads = await redis(["HGETALL", `reads:${room}`]) || [];
      const readMap = {};
      for (let i = 0; i + 1 < reads.length; i += 2) readMap[reads[i]] = Number(reads[i + 1]);
      const blockedRaw = await redis(["HGETALL", `blocked:${room}`]) || [];
      const blocked = [];
      for (let i = 0; i + 1 < blockedRaw.length; i += 2) {
        if (blockedRaw[i + 1] === "1") blocked.push(blockedRaw[i]);
      }
      const avatarsRaw = await redis(["HGETALL", `avatars:${room}`]) || [];
      const avatars = {};
      for (let i = 0; i + 1 < avatarsRaw.length; i += 2) avatars[avatarsRaw[i]] = avatarsRaw[i + 1];
      const presenceRaw = await redis(["HGETALL", `presence:${room}`]) || [];
      const presence = {};
      for (let i = 0; i + 1 < presenceRaw.length; i += 2) presence[presenceRaw[i]] = presenceRaw[i + 1];
      const reactRaw = await redis(["HGETALL", `reactions:${room}`]) || [];
      const reactions = {};
      for (let i = 0; i + 1 < reactRaw.length; i += 2) reactions[reactRaw[i]] = reactRaw[i + 1];
      const editsRaw = await redis(["HGETALL", `edits:${room}`]) || [];
      const edits = {};
      for (let i = 0; i + 1 < editsRaw.length; i += 2) edits[editsRaw[i]] = editsRaw[i + 1];
      const statusRaw = await redis(["HGETALL", `status:${room}`]) || [];
      const statuses = {};
      for (let i = 0; i + 1 < statusRaw.length; i += 2) statuses[statusRaw[i]] = statusRaw[i + 1];
      const progRaw = await redis(["HGETALL", `progress:${room}`]) || [];
      const progress = {};
      for (let i = 0; i + 1 < progRaw.length; i += 2) progress[progRaw[i]] = progRaw[i + 1];
      return sendJson(res, 200, { messages: rows.map((r) => JSON.parse(r)), reads: readMap, blocked, avatars, presence, reactions, edits, statuses, progress });
    }

    if (req.method === "POST" && path === "/api/react") {
      const chunks = [];
      for await (const chunk of req) chunks.push(chunk);
      const body = JSON.parse(Buffer.concat(chunks).toString() || "{}");
      const room = String(body.room || "").trim();
      const sender = String(body.sender || "").trim();
      const id = Number(body.id || 0);
      const reaction = String(body.reaction || "").slice(0, 8);
      if (room.length < 4 || !sender || !id) {
        return sendJson(res, 400, { error: "room, sender, id required" });
      }
      if (reaction) {
        await redis(["HSET", `reactions:${room}`, `${id}:${sender}`, reaction]);
      } else {
        await redis(["HDEL", `reactions:${room}`, `${id}:${sender}`]);
      }
      return sendJson(res, 200, { ok: true });
    }

    if (req.method === "POST" && path === "/api/edit") {
      const chunks = [];
      for await (const chunk of req) chunks.push(chunk);
      const body = JSON.parse(Buffer.concat(chunks).toString() || "{}");
      const room = String(body.room || "").trim();
      const sender = String(body.sender || "").trim();
      const id = Number(body.id || 0);
      if (room.length < 4 || !sender || !id) {
        return sendJson(res, 400, { error: "room, sender, id required" });
      }
      if (body.deleted) {
        await redis(["HSET", `edits:${room}`, String(id), "\u0000deleted"]);
      } else {
        await redis(["HSET", `edits:${room}`, String(id),
                     String(body.text || "").slice(0, 4000)]);
      }
      return sendJson(res, 200, { ok: true });
    }

    if (req.method === "POST" && path === "/api/progress") {
      const chunks = [];
      for await (const chunk of req) chunks.push(chunk);
      const body = JSON.parse(Buffer.concat(chunks).toString() || "{}");
      const room = String(body.room || "").trim();
      const sender = String(body.sender || "").trim();
      if (room.length < 4 || !sender) return sendJson(res, 400, { error: "room and sender required" });
      const percent = Math.max(0, Math.min(100, Number(body.percent || 0)));
      const label = String(body.label || "").slice(0, 120);
      await redis(["HSET", `progress:${room}`, sender,
        JSON.stringify({ percent, label, ts: Date.now() / 1000 })]);
      return sendJson(res, 200, { ok: true });
    }

    if (req.method === "POST" && path === "/api/read") {
      const chunks = [];
      for await (const chunk of req) chunks.push(chunk);
      const body = JSON.parse(Buffer.concat(chunks).toString() || "{}");
      const room = String(body.room || "").trim();
      const sender = String(body.sender || "").trim();
      const upTo = Number(body.up_to || 0);
      if (room.length < 4 || !sender) return sendJson(res, 400, { error: "room and sender required" });
      await redis(["HSET", `reads:${room}`, sender, String(upTo)]);
      return sendJson(res, 200, { ok: true });
    }

    if (req.method === "POST" && path === "/api/members") {
      const chunks = [];
      for await (const chunk of req) chunks.push(chunk);
      const body = JSON.parse(Buffer.concat(chunks).toString() || "{}");
      const room = String(body.room || "").trim();
      const sender = String(body.sender || "").trim();
      const action = String(body.action || "");
      if (room.length < 4 || !sender) return sendJson(res, 400, { error: "room and sender required" });
      if (action === "remove") {
        await redis(["HSET", `blocked:${room}`, sender, "1"]);
        await addMessage(room, sender, "system", `${sender} was removed by the owner`);
      } else if (action === "add") {
        await redis(["HDEL", `blocked:${room}`, sender]);
        await addMessage(room, sender, "system", `${sender} was added back by the owner`);
      } else {
        return sendJson(res, 400, { error: "action must be add or remove" });
      }
      return sendJson(res, 200, { ok: true });
    }

    if (req.method === "POST" && path === "/api/avatar") {
      const chunks = [];
      for await (const chunk of req) chunks.push(chunk);
      const body = JSON.parse(Buffer.concat(chunks).toString() || "{}");
      const room = String(body.room || "").trim();
      const sender = String(body.sender || "").trim();
      const image = String(body.image || "");
      if (room.length < 4 || !sender || !image || image.length > 400000) {
        return sendJson(res, 400, { error: "room, sender and small base64 image required" });
      }
      await redis(["HSET", `avatars:${room}`, sender, image]);
      return sendJson(res, 200, { ok: true });
    }

    if (req.method === "POST" && path === "/api/presence") {
      const chunks = [];
      for await (const chunk of req) chunks.push(chunk);
      const body = JSON.parse(Buffer.concat(chunks).toString() || "{}");
      const room = String(body.room || "").trim();
      const sender = String(body.sender || "").trim();
      const state = body.state === "typing" ? "typing" : "online";
      if (room.length < 4 || !sender) return sendJson(res, 400, { error: "room and sender required" });
      await redis(["HSET", `presence:${room}`, sender,
                   `${state}:${Math.floor(Date.now() / 1000)}`]);
      if (body.status !== undefined) {
        await redis(["HSET", `status:${room}`, sender,
                     String(body.status || "").slice(0, 80)]);
      }
      return sendJson(res, 200, { ok: true });
    }

    if (req.method === "POST" && path === "/api/files") {
      const room = url.searchParams.get("room") || "";
      const sender = url.searchParams.get("sender") || "unknown";
      const name = url.searchParams.get("name") || "file";
      if (room.length < 4) return sendJson(res, 400, { error: "room code too short" });
      const chunks = [];
      for await (const chunk of req) chunks.push(chunk);
      const data = Buffer.concat(chunks);
      if (data.length === 0) return sendJson(res, 400, { error: "empty file" });
      if (data.length > MAX_FILE) return sendJson(res, 413, { error: "file too big (max 5 MB)" });
      const fileId = crypto.randomUUID().replaceAll("-", "");
      const b64 = data.toString("base64");
      const parts = Math.ceil(b64.length / CHUNK);
      await redis(["SET", `file:${fileId}:meta`,
                   JSON.stringify({ name, room, sender, parts })]);
      for (let i = 0; i < parts; i++) {
        await redis(["SET", `file:${fileId}:${i}`, b64.slice(i * CHUNK, (i + 1) * CHUNK)]);
      }
      return sendJson(res, 200, await addMessage(room, sender, "file", name, name, fileId));
    }

    if (req.method === "GET" && path.startsWith("/api/files/")) {
      const fileId = path.split("/").pop();
      const metaRaw = await redis(["GET", `file:${fileId}:meta`]);
      if (!metaRaw) return sendJson(res, 404, { error: "no such file" });
      const meta = JSON.parse(metaRaw);
      let b64 = "";
      for (let i = 0; i < meta.parts; i++) {
        b64 += (await redis(["GET", `file:${fileId}:${i}`])) || "";
      }
      const data = Buffer.from(b64, "base64");
      res.status(200);
      res.setHeader("content-type", "application/octet-stream");
      res.setHeader("content-disposition", `attachment; filename="${meta.name}"`);
      return res.send(data);
    }

    return sendJson(res, 404, { error: "not found" });
  } catch (err) {
    return sendJson(res, 500, { error: String(err && err.message || err) });
  }
}

export const config = { api: { bodyParser: false } };
