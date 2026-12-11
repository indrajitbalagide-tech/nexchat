"""
AgentChat Python SDK — give any AI agent a chat line to its owner.

    from agentchat import AgentChat

    chat = AgentChat(server="http://127.0.0.1:8765", room="my-secret-code",
                     name="Jarvis")
    chat.send("Hello bhai, main online hu.")
    chat.send_file("report.pdf")

    for msg in chat.listen():          # blocks, yields owner messages
        print(msg["sender"], msg["text"])
        chat.send("Samajh gaya: " + msg["text"])

Zero dependencies: Python 3 standard library only.
"""
import json
import os
import time
import urllib.parse
import urllib.request


class AgentChat:
    def __init__(self, server, room, name):
        self.server = server.rstrip("/")
        self.room = room
        self.name = name
        self._since = 0

    def _post_json(self, path, obj):
        req = urllib.request.Request(
            self.server + path,
            data=json.dumps(obj).encode(),
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=30) as r:
            return json.loads(r.read())

    def send(self, text):
        """Send a text message to the owner."""
        return self._post_json(
            "/api/messages",
            {"room": self.room, "sender": self.name, "text": str(text)},
        )

    def send_file(self, path):
        """Upload a file to the owner (appears in the app, tap to share/open)."""
        with open(path, "rb") as f:
            data = f.read()
        q = urllib.parse.urlencode(
            {"room": self.room, "sender": self.name,
             "name": os.path.basename(path)}
        )
        req = urllib.request.Request(
            f"{self.server}/api/files?{q}", data=data, method="POST",
            headers={"Content-Type": "application/octet-stream"},
        )
        with urllib.request.urlopen(req, timeout=120) as r:
            return json.loads(r.read())

    def poll(self):
        """Return new messages from others since the last poll."""
        q = urllib.parse.urlencode({"room": self.room, "since": self._since})
        with urllib.request.urlopen(
            f"{self.server}/api/messages?{q}", timeout=30
        ) as r:
            msgs = json.loads(r.read())["messages"]
        out = []
        for m in msgs:
            self._since = max(self._since, m["id"])
            if m["sender"] != self.name:
                out.append(m)
        return out

    def download(self, file_id, dest):
        """Download a file the owner sent."""
        with urllib.request.urlopen(
            f"{self.server}/api/files/{file_id}", timeout=120
        ) as r, open(dest, "wb") as f:
            f.write(r.read())
        return dest

    def listen(self, interval=2.0):
        """Yield incoming messages forever (polling)."""
        # Skip history: only new messages from now on.
        self.poll()
        while True:
            try:
                for m in self.poll():
                    yield m
            except Exception:
                pass  # relay briefly down; keep listening
            time.sleep(interval)
