#!/usr/bin/env python3
"""
AgentChat relay server — the post office between an AI agent and its owner.

Zero dependencies: Python 3 standard library only.
Run:  python3 relay.py [port]        (default port 8765)

API:
  GET  /                              health check
  POST /api/messages                  {room, sender, text} -> message
  GET  /api/messages?room=CODE&since=ID
  POST /api/files?room=CODE&sender=NAME&name=FILE   raw bytes -> file message
  GET  /api/files/<file_id>           download

The room code is the shared secret between the owner app and the agent.
Use a long random code. Messages and files are stored under ./data/.
"""
import json
import os
import re
import sqlite3
import sys
import threading
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs, unquote

BASE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "data")
FILES_DIR = os.path.join(BASE, "files")
os.makedirs(FILES_DIR, exist_ok=True)

DB = sqlite3.connect(os.path.join(BASE, "agentchat.db"), check_same_thread=False)
DB_LOCK = threading.Lock()
DB.execute(
    """CREATE TABLE IF NOT EXISTS messages(
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        room TEXT, sender TEXT, kind TEXT, text TEXT,
        file_id TEXT, file_name TEXT, file_size INTEGER, ts REAL)"""
)
DB.commit()

ROOM_RE = re.compile(r"^[A-Za-z0-9_-]{4,64}$")
MAX_FILE_BYTES = 50 * 1024 * 1024  # 50 MB


def add_message(room, sender, kind, text="", file_id="", file_name="", file_size=0):
    with DB_LOCK:
        cur = DB.execute(
            "INSERT INTO messages(room,sender,kind,text,file_id,file_name,file_size,ts)"
            " VALUES(?,?,?,?,?,?,?,?)",
            (room, sender, kind, text, file_id, file_name, file_size, time.time()),
        )
        DB.commit()
        return cur.lastrowid


def list_messages(room, since):
    with DB_LOCK:
        rows = DB.execute(
            "SELECT id,sender,kind,text,file_id,file_name,file_size,ts FROM messages"
            " WHERE room=? AND id>? ORDER BY id ASC LIMIT 200",
            (room, since),
        ).fetchall()
    return [
        {
            "id": r[0], "sender": r[1], "kind": r[2], "text": r[3],
            "file_id": r[4], "file_name": r[5], "file_size": r[6], "ts": r[7],
        }
        for r in rows
    ]


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        sys.stderr.write("%s %s\n" % (self.address_string(), fmt % args))

    def send_json(self, obj, code=200):
        body = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Access-Control-Allow-Origin", "*")
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        u = urlparse(self.path)
        q = parse_qs(u.query)
        if u.path == "/":
            return self.send_json({"ok": True, "service": "agentchat-relay"})
        if u.path == "/api/messages":
            room = q.get("room", [""])[0]
            if not ROOM_RE.match(room):
                return self.send_json({"error": "bad room code"}, 400)
            try:
                since = int(q.get("since", ["0"])[0])
            except ValueError:
                since = 0
            return self.send_json({"messages": list_messages(room, since)})
        if u.path.startswith("/api/files/"):
            file_id = u.path[len("/api/files/"):]
            if not re.match(r"^[A-Za-z0-9-]+$", file_id):
                return self.send_json({"error": "bad file id"}, 400)
            path = os.path.join(FILES_DIR, file_id)
            if not os.path.isfile(path):
                return self.send_json({"error": "not found"}, 404)
            with open(path, "rb") as f:
                data = f.read()
            self.send_response(200)
            self.send_header("Content-Type", "application/octet-stream")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Access-Control-Allow-Origin", "*")
            self.end_headers()
            self.wfile.write(data)
            return
        return self.send_json({"error": "not found"}, 404)

    def do_POST(self):
        u = urlparse(self.path)
        q = parse_qs(u.query)
        length = int(self.headers.get("Content-Length") or 0)
        if u.path == "/api/messages":
            try:
                body = json.loads(self.rfile.read(length) or b"{}")
            except Exception:
                return self.send_json({"error": "bad json"}, 400)
            room = str(body.get("room", ""))
            sender = str(body.get("sender", "unknown"))[:64]
            text = str(body.get("text", ""))[:8000]
            if not ROOM_RE.match(room) or not text:
                return self.send_json({"error": "room and text required"}, 400)
            kind = "system" if body.get("kind") == "system" else "text"
            mid = add_message(room, sender, kind, text=text)
            return self.send_json({"ok": True, "id": mid})
        if u.path == "/api/files":
            room = q.get("room", [""])[0]
            sender = unquote(q.get("sender", ["unknown"])[0])[:64]
            name = os.path.basename(unquote(q.get("name", ["file"])[0]))[:128] or "file"
            if not ROOM_RE.match(room):
                return self.send_json({"error": "bad room code"}, 400)
            if length <= 0 or length > MAX_FILE_BYTES:
                return self.send_json({"error": "file size not allowed"}, 413)
            data = self.rfile.read(length)
            file_id = uuid.uuid4().hex
            with open(os.path.join(FILES_DIR, file_id), "wb") as f:
                f.write(data)
            mid = add_message(room, sender, "file", file_id=file_id,
                              file_name=name, file_size=len(data))
            return self.send_json({"ok": True, "id": mid, "file_id": file_id})
        return self.send_json({"error": "not found"}, 404)

    def do_OPTIONS(self):
        self.send_response(204)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET,POST,OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        self.send_header("Content-Length", "0")
        self.end_headers()


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else int(os.environ.get("PORT", "8765"))
    print(f"AgentChat relay listening on http://0.0.0.0:{port}")
    ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()
