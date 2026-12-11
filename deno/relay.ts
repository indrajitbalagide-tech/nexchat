// AgentChat relay for Deno Deploy — same API as server/relay.py.
// Paste this file into a Deno Deploy playground and press Deploy.
// Storage: Deno KV. File cap here is 5 MB (self-hosted relay.py allows 50 MB).

const kv = await Deno.openKv();
const MAX_FILE = 5 * 1024 * 1024;
const CHUNK = 60 * 1024;

function json(data: unknown, code = 200): Response {
  return new Response(JSON.stringify(data), {
    status: code,
    headers: { "content-type": "application/json" },
  });
}

async function nextId(room: string): Promise<number> {
  const key = ["counter", room];
  while (true) {
    const cur = await kv.get<number>(key);
    const id = (cur.value ?? 0) + 1;
    const res = await kv.atomic().check(cur).set(key, id).commit();
    if (res.ok) return id;
  }
}

async function addMessage(room: string, sender: string, kind: string,
                          text: string, fileName = "", fileId = "") {
  const id = await nextId(room);
  const msg = { id, sender, kind, text, file_name: fileName,
                file_id: fileId, ts: Date.now() / 1000 };
  await kv.set(["msg", room, id], msg);
  return msg;
}

Deno.serve(async (req: Request): Promise<Response> => {
  const url = new URL(req.url);
  const path = url.pathname;

  if (req.method === "GET" && path === "/") {
    return json({ ok: true, service: "agentchat-relay" });
  }

  if (req.method === "POST" && path === "/api/messages") {
    const body = await req.json().catch(() => null);
    if (!body) return json({ error: "bad json" }, 400);
    const room = String(body.room ?? "").trim();
    const sender = String(body.sender ?? "").trim() || "unknown";
    const text = String(body.text ?? "").trim();
    if (room.length < 4) return json({ error: "room code too short" }, 400);
    if (!text) return json({ error: "empty text" }, 400);
    return json(await addMessage(room, sender, "text", text));
  }

  if (req.method === "GET" && path === "/api/messages") {
    const room = url.searchParams.get("room") ?? "";
    const since = Number(url.searchParams.get("since") ?? "0");
    if (room.length < 4) return json({ error: "room code too short" }, 400);
    const messages = [];
    const iter = kv.list({ prefix: ["msg", room],
                           start: ["msg", room, since + 1] });
    for await (const entry of iter) {
      messages.push(entry.value);
      if (messages.length >= 200) break;
    }
    return json({ messages });
  }

  if (req.method === "POST" && path === "/api/files") {
    const room = url.searchParams.get("room") ?? "";
    const sender = url.searchParams.get("sender") ?? "unknown";
    const name = url.searchParams.get("name") ?? "file";
    if (room.length < 4) return json({ error: "room code too short" }, 400);
    const data = new Uint8Array(await req.arrayBuffer());
    if (data.length === 0) return json({ error: "empty file" }, 400);
    if (data.length > MAX_FILE) return json({ error: "file too big (max 5 MB)" }, 413);
    const fileId = crypto.randomUUID().replaceAll("-", "");
    const chunks = Math.ceil(data.length / CHUNK);
    await kv.set(["file", fileId, "meta"], { name, room, sender, chunks, size: data.length });
    for (let i = 0; i < chunks; i++) {
      await kv.set(["file", fileId, i], data.slice(i * CHUNK, (i + 1) * CHUNK));
    }
    const msg = await addMessage(room, sender, "file", name, name, fileId);
    return json(msg);
  }

  if (req.method === "GET" && path.startsWith("/api/files/")) {
    const fileId = path.split("/").pop() ?? "";
    const meta = await kv.get<{ name: string; chunks: number }>(["file", fileId, "meta"]);
    if (!meta.value) return json({ error: "no such file" }, 404);
    const parts: Uint8Array[] = [];
    for (let i = 0; i < meta.value.chunks; i++) {
      const part = await kv.get<Uint8Array>(["file", fileId, i]);
      if (part.value) parts.push(part.value);
    }
    const blob = new Blob(parts as BlobPart[]);
    return new Response(blob, {
      headers: {
        "content-type": "application/octet-stream",
        "content-disposition": `attachment; filename="${meta.value.name}"`,
      },
    });
  }

  return json({ error: "not found" }, 404);
});
